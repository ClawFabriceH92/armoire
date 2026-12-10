#!/usr/bin/env python3
"""Construit la base embarquée dans l'APK Android.

Contenu :
  - les fichiers officiels BDPM (médicaments, codes-barres, composition, prescriptions)
  - les indications et posologies déjà collectées (RCP de l'ANSM)
  - une colonne de mots-clés normalisés par médicament, pour la recherche par symptôme
    sans dépendre de FTS5 (non garanti sur toutes les versions d'Android)

Sortie : android/app/src/main/assets/armoire.db
"""
from __future__ import annotations

import re
import sqlite3
import unicodedata
from pathlib import Path

from extraire_pratique import extraire

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "data" / "armoire.db"
DEST = ROOT / "android" / "app" / "src" / "main" / "assets" / "armoire.db"

# Longueur maximale du texte conservé pour la posologie (les rubriques font parfois 6 000 caractères).
MAX_POSOLOGIE = 2500
MARQUEUR_TRONCATURE = " […]"


def tronquer_proprement(txt: str, maximum: int) -> str:
    """Coupe sur une fin de phrase (sinon un espace) et signale la coupe.

    Une troncature silencieuse au milieu d'un mot pouvait retirer la fin d'une
    mise en garde sans que l'utilisateur puisse le savoir.
    """
    if len(txt) <= maximum:
        return txt
    coupe = txt[:maximum]
    fin = max(coupe.rfind(". "), coupe.rfind(".\n"), coupe.rfind("! "), coupe.rfind("? "))
    if fin >= maximum // 2:
        return coupe[: fin + 1].rstrip() + MARQUEUR_TRONCATURE
    espace = coupe.rfind(" ")
    if espace > 0:
        coupe = coupe[:espace]
    return coupe.rstrip() + MARQUEUR_TRONCATURE


STOPWORDS = {
    "les", "des", "une", "aux", "est", "que", "qui", "pour", "par", "sur", "dans", "avec",
    "sans", "sont", "pas", "plus", "son", "ses", "son", "cet", "cette", "ces", "leur",
    "chez", "lors", "doit", "peut", "être", "etre", "cas", "traitement", "medicament",
    "medicaments", "dose", "doses", "jour", "jours", "patient", "patients", "adulte",
    "adultes", "enfant", "enfants", "voir", "rubrique", "rubriques", "section",
    "administration", "utiliser", "utilise", "prise", "fois", "apres", "avant", "pendant",
}

SCHEMA = """
PRAGMA page_size=4096;
CREATE TABLE medicament (
    cis TEXT PRIMARY KEY,
    denomination TEXT NOT NULL,
    nom_normalise TEXT NOT NULL,
    forme TEXT,
    voie TEXT,
    titulaire TEXT,
    sur_ordonnance INTEGER DEFAULT 1,
    condition_prescription TEXT
);
CREATE INDEX idx_med_nom ON medicament(nom_normalise);
CREATE TABLE presentation (
    cip13 TEXT PRIMARY KEY,
    cip7 TEXT,
    cis TEXT NOT NULL,
    libelle TEXT,
    prix REAL
);
CREATE INDEX idx_pres_cis ON presentation(cis);
CREATE INDEX idx_pres_cip7 ON presentation(cip7);
CREATE TABLE composition (cis TEXT NOT NULL, substance TEXT, dosage TEXT);
CREATE INDEX idx_compo_cis ON composition(cis);
CREATE TABLE fiche (
    cis TEXT PRIMARY KEY,
    indications TEXT,
    posologie TEXT,
    moment_prise TEXT,
    dose_max TEXT,
    classe_pharma TEXT,
    atc TEXT,
    notice_clair TEXT,
    source_url TEXT
);
CREATE TABLE mots_cles (cis TEXT PRIMARY KEY, texte TEXT NOT NULL);
CREATE TABLE meta (cle TEXT PRIMARY KEY, valeur TEXT);
CREATE INDEX idx_mots_cis ON mots_cles(cis);
CREATE TABLE boite (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    cis TEXT, cip13 TEXT, libelle TEXT, peremption TEXT,
    quantite INTEGER DEFAULT 1, note TEXT,
    rappel_heure TEXT,
    rappel_actif INTEGER DEFAULT 0,
    ajoute_le TEXT DEFAULT (datetime('now','localtime'))
);
CREATE TABLE prise (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    boite_id INTEGER NOT NULL,
    cis TEXT,
    pris_le TEXT DEFAULT (datetime('now','localtime'))
);
CREATE INDEX idx_prise_boite ON prise(boite_id);
PRAGMA user_version = 3;
"""


def normaliser(txt: str) -> str:
    txt = "".join(
        c for c in unicodedata.normalize("NFD", (txt or "").lower())
        if unicodedata.category(c) != "Mn"
    )
    return re.sub(r"[^a-z0-9]+", " ", txt).strip()


def mise_en_forme_classe(txt: str) -> str:
    """Libellé de classe pharmacologique présentable : casse harmonisée,
    « anti-h1 » -> « anti-H1 », longueur bornée."""
    t = " ".join((txt or "").split())
    if not t:
        return ""
    lettres = [c for c in t if c.isalpha()]
    if lettres and sum(1 for c in lettres if c.isupper()) / len(lettres) > 0.7:
        t = t.lower()
    t = t[0].upper() + t[1:]
    t = re.sub(r"\banti-h", "anti-H", t, flags=re.I)
    return t[:110]


def mots_cles(indications: str, posologie: str) -> str:
    """Vocabulaire normalisé et dédoublonné, pour la recherche par symptôme."""
    texte = normaliser(f"{indications} {posologie[:800]}")
    vus: list[str] = []
    for mot in texte.split():
        if len(mot) < 4 or mot in STOPWORDS or mot.isdigit():
            continue
        if mot not in vus:
            vus.append(mot)
    return " " + " ".join(vus[:400]) + " "


def main() -> None:
    if DEST.exists():
        DEST.unlink()
    DEST.parent.mkdir(parents=True, exist_ok=True)
    src = sqlite3.connect(SRC)
    src.row_factory = sqlite3.Row
    dst = sqlite3.connect(DEST)
    dst.executescript(SCHEMA)

    meds = src.execute(
        """
        SELECT m.cis, m.denomination, m.forme, m.voie, m.titulaire, m.sur_ordonnance, c.condition
        FROM medicament m LEFT JOIN conditions c ON c.cis = m.cis
        WHERE m.cis IN (SELECT cis FROM presentation)
        """
    ).fetchall()

    # Les substances actives entrent dans le nom normalisé : l'écran annonce
    # une recherche par substance, or « paracétamol » ne trouvait pas DOLIPRANE.
    substances: dict[str, list[str]] = {}
    for row in src.execute("SELECT cis, substance FROM composition"):
        nom = (row["substance"] or "").strip()
        if nom:
            substances.setdefault(row["cis"], []).append(nom)

    dst.executemany(
        "INSERT INTO medicament(cis,denomination,nom_normalise,forme,voie,titulaire,sur_ordonnance,condition_prescription)"
        " VALUES (?,?,?,?,?,?,?,?)",
        [
            (r["cis"], r["denomination"],
             normaliser(" ".join([r["denomination"], *substances.get(r["cis"], [])])),
             r["forme"], r["voie"],
             r["titulaire"], 1 if r["sur_ordonnance"] else 0, r["condition"])
            for r in meds
        ],
    )
    print(f"médicaments   : {len(meds)}")

    pres = src.execute(
        "SELECT cip13,cip7,cis,libelle,prix FROM presentation WHERE cis IN (SELECT cis FROM medicament)"
    ).fetchall()
    dst.executemany(
        "INSERT INTO presentation(cip13,cip7,cis,libelle,prix) VALUES (?,?,?,?,?)",
        [(r["cip13"], r["cip7"], r["cis"], r["libelle"], r["prix"]) for r in pres],
    )
    print(f"présentations : {len(pres)}")

    compo = src.execute("SELECT cis,substance,dosage FROM composition").fetchall()
    dst.executemany("INSERT INTO composition(cis,substance,dosage) VALUES (?,?,?)",
                    [(r["cis"], r["substance"], r["dosage"]) for r in compo])
    print(f"composition   : {len(compo)}")

    fiches = src.execute(
        "SELECT cis,indications,posologie,classe_pharma,atc,notice_clair,source_url FROM fiche"
    ).fetchall()
    lignes = []
    mots = []
    n_moment = n_dose = 0
    for r in fiches:
        ind = (r["indications"] or "").strip()
        pos = tronquer_proprement((r["posologie"] or "").strip(), MAX_POSOLOGIE)
        moment, dose = extraire(pos)
        n_moment += bool(moment)
        n_dose += bool(dose)
        lignes.append((r["cis"], ind, pos, moment, dose,
                       mise_en_forme_classe(r["classe_pharma"]), (r["atc"] or "").strip(),
                       (r["notice_clair"] or "").strip()[:2000], r["source_url"]))
        if ind or pos:
            mots.append((r["cis"], mots_cles(ind, pos)))
    dst.executemany(
        "INSERT INTO fiche(cis,indications,posologie,moment_prise,dose_max,classe_pharma,atc,notice_clair,source_url)"
        " VALUES (?,?,?,?,?,?,?,?,?)",
        lignes,
    )
    dst.executemany("INSERT INTO mots_cles(cis,texte) VALUES (?,?)", mots)
    print(f"fiches        : {len(fiches)} (dont {len(mots)} indexées pour les symptômes)")
    print(f"  moment de prise extrait : {n_moment}")
    print(f"  dose maximale extraite  : {n_dose}")

    # Date de la base de référence : sert à l'app pour comparer avec la
    # version publiée et proposer une mise à jour.
    import datetime
    base_le = datetime.date.fromtimestamp(SRC.stat().st_mtime).isoformat()
    dst.execute("INSERT OR REPLACE INTO meta(cle, valeur) VALUES ('base_le', ?)", (base_le,))
    dst.execute(
        "INSERT OR REPLACE INTO meta(cle, valeur) VALUES ('medicaments', ?)",
        (str(len(meds)),),
    )

    dst.commit()
    dst.execute("VACUUM")
    dst.close()
    src.close()
    taille = DEST.stat().st_size / 1024 / 1024
    print(f"\n{DEST} — {taille:.1f} Mo")


if __name__ == "__main__":
    main()
