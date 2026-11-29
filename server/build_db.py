#!/usr/bin/env python3
"""Construit la base locale à partir des fichiers officiels de la BDPM.

Sources (URLs stables, vérifiées le 29/11/2026) :
  https://base-donnees-publique.medicaments.gouv.fr/download/file/CIS_bdpm.txt
  https://base-donnees-publique.medicaments.gouv.fr/download/file/CIS_CIP_bdpm.txt
  https://base-donnees-publique.medicaments.gouv.fr/download/file/CIS_COMPO_bdpm.txt
  https://base-donnees-publique.medicaments.gouv.fr/download/file/CIS_CPD_bdpm.txt

Encodage : latin-1, séparateur tabulation.
"""
from __future__ import annotations

import argparse
import sqlite3
import sys
import urllib.request
from pathlib import Path

BASE_URL = "https://base-donnees-publique.medicaments.gouv.fr/download/file"
FILES = ["CIS_bdpm.txt", "CIS_CIP_bdpm.txt", "CIS_COMPO_bdpm.txt", "CIS_CPD_bdpm.txt"]

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "data"
RAW = DATA / "raw"
DB = DATA / "armoire.db"

SCHEMA = """
PRAGMA journal_mode=WAL;

CREATE TABLE IF NOT EXISTS medicament (
    cis TEXT PRIMARY KEY,
    denomination TEXT NOT NULL,
    forme TEXT,
    voie TEXT,
    etat_commercialisation TEXT,
    titulaire TEXT,
    surveillance TEXT,
    sur_ordonnance INTEGER DEFAULT 1,
    remboursable INTEGER DEFAULT 0
);

CREATE TABLE IF NOT EXISTS presentation (
    cip13 TEXT PRIMARY KEY,
    cip7 TEXT,
    cis TEXT NOT NULL,
    libelle TEXT,
    prix REAL,
    FOREIGN KEY (cis) REFERENCES medicament(cis)
);
CREATE INDEX IF NOT EXISTS idx_presentation_cis ON presentation(cis);

CREATE TABLE IF NOT EXISTS composition (
    cis TEXT NOT NULL,
    substance TEXT,
    dosage TEXT,
    nature TEXT
);
CREATE INDEX IF NOT EXISTS idx_composition_cis ON composition(cis);

CREATE TABLE IF NOT EXISTS conditions (
    cis TEXT PRIMARY KEY,
    condition TEXT
);

CREATE TABLE IF NOT EXISTS fiche (
    cis TEXT PRIMARY KEY,
    indications TEXT,
    posologie TEXT,
    notice_texte TEXT,
    source_url TEXT,
    fetched_at TEXT
);

CREATE TABLE IF NOT EXISTS boite (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    utilisateur TEXT NOT NULL DEFAULT 'fabrice',
    cis TEXT,
    cip13 TEXT,
    libelle TEXT,
    peremption TEXT,          -- AAAA-MM
    quantite INTEGER DEFAULT 1,
    ajoute_le TEXT DEFAULT (datetime('now')),
    note TEXT
);
CREATE INDEX IF NOT EXISTS idx_boite_cis ON boite(cis);
CREATE INDEX IF NOT EXISTS idx_boite_peremption ON boite(peremption);
"""

# Index plein texte : nom + substances + indications, reconstruit par le crawler.
FTS_SCHEMA = """
CREATE VIRTUAL TABLE IF NOT EXISTS recherche USING fts5(
    cis UNINDEXED,
    nom,
    substances,
    indications,
    tokenize = "unicode61 remove_diacritics 2"
);
"""


def download(force: bool = False) -> None:
    RAW.mkdir(parents=True, exist_ok=True)
    for name in FILES:
        dest = RAW / name
        if dest.exists() and not force and dest.stat().st_size > 1000:
            print(f"  {name} déjà présent ({dest.stat().st_size} octets)")
            continue
        url = f"{BASE_URL}/{name}"
        print(f"  téléchargement {name}…", end=" ", flush=True)
        with urllib.request.urlopen(url, timeout=120) as r, open(dest, "wb") as f:
            f.write(r.read())
        print(f"{dest.stat().st_size} octets")


def rows(path: Path):
    with open(path, encoding="latin-1", errors="replace") as f:
        for line in f:
            line = line.rstrip("\n").rstrip("\r")
            if line:
                yield line.split("\t")


def field(r, i, default=""):
    return (r[i] if len(r) > i else default).strip()


def build(force_download: bool = False) -> None:
    DATA.mkdir(parents=True, exist_ok=True)
    print("1. Téléchargement des fichiers officiels")
    download(force_download)

    print("2. Construction du schéma")
    conn = sqlite3.connect(DB)
    conn.executescript(SCHEMA)
    conn.executescript(FTS_SCHEMA)
    conn.commit()

    print("3. Conditions de prescription (détermine le sans ordonnance)")
    conn.execute("DELETE FROM conditions")
    conditions = {}
    for r in rows(RAW / "CIS_CPD_bdpm.txt"):
        conditions[field(r, 0)] = field(r, 1)
    conn.executemany(
        "INSERT OR REPLACE INTO conditions(cis, condition) VALUES (?,?)",
        conditions.items(),
    )
    print(f"   {len(conditions)} médicaments avec condition de prescription")

    print("4. Médicaments")
    conn.execute("DELETE FROM medicament")
    meds = []
    for r in rows(RAW / "CIS_bdpm.txt"):
        cis = field(r, 0)
        if not cis:
            continue
        etat = field(r, 6)
        meds.append(
            (
                cis,
                field(r, 1),
                field(r, 2),
                field(r, 3),
                etat,
                field(r, 10),
                field(r, 11),
            )
        )
    conn.executemany(
        "INSERT OR REPLACE INTO medicament(cis,denomination,forme,voie,etat_commercialisation,titulaire,surveillance)"
        " VALUES (?,?,?,?,?,?,?)",
        meds,
    )
    print(f"   {len(meds)} médicaments")

    print("5. Présentations (code-barres CIP13)")
    conn.execute("DELETE FROM presentation")
    pres = []
    for r in rows(RAW / "CIS_CIP_bdpm.txt"):
        cip13 = field(r, 6)
        cis = field(r, 0)
        if not cip13 or not cis:
            continue
        try:
            prix = float(field(r, 9).replace(",", "."))
        except ValueError:
            prix = None
        pres.append((cip13, field(r, 1), cis, field(r, 2), prix))
    conn.executemany(
        "INSERT OR REPLACE INTO presentation(cip13,cip7,cis,libelle,prix) VALUES (?,?,?,?,?)",
        pres,
    )
    print(f"   {len(pres)} présentations")

    print("6. Composition")
    conn.execute("DELETE FROM composition")
    compo = []
    for r in rows(RAW / "CIS_COMPO_bdpm.txt"):
        cis = field(r, 0)
        if cis:
            compo.append((cis, field(r, 3), field(r, 4), field(r, 6)))
    conn.executemany("INSERT INTO composition(cis,substance,dosage,nature) VALUES (?,?,?,?)", compo)
    conn.execute(
        "INSERT OR REPLACE INTO medicament(cis,denomination) "
        "SELECT cis, cis FROM presentation WHERE cis NOT IN (SELECT cis FROM medicament)"
    )
    print(f"   {len(compo)} lignes de composition")

    print("7. Drapeaux dérivés")
    # Sans ordonnance = commercialisé ET aucune condition de prescription déclarée.
    conn.execute(
        """
        UPDATE medicament SET
          sur_ordonnance = CASE WHEN cis IN (SELECT cis FROM conditions) THEN 1 ELSE 0 END,
          remboursable = CASE WHEN cis IN (SELECT cis FROM presentation WHERE prix IS NOT NULL) THEN 1 ELSE 0 END
        """
    )
    conn.commit()

    stats = {
        "medicaments": conn.execute("SELECT COUNT(*) FROM medicament").fetchone()[0],
        "presentations": conn.execute("SELECT COUNT(*) FROM presentation").fetchone()[0],
        "sans_ordonnance": conn.execute(
            "SELECT COUNT(*) FROM medicament WHERE sur_ordonnance=0 AND cis IN (SELECT cis FROM presentation)"
        ).fetchone()[0],
        "fiches": conn.execute("SELECT COUNT(*) FROM fiche").fetchone()[0],
    }
    conn.close()
    print("\nBase prête :", DB)
    for k, v in stats.items():
        print(f"  {k:>16} : {v}")


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--force-download", action="store_true")
    a = p.parse_args()
    build(a.force_download)
