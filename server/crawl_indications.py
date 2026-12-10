#!/usr/bin/env python3
"""Récupère indications + posologie depuis la BDPM et alimente l'index de recherche.

Usage :
    python3 crawl_indications.py --limit 5 --dry-run     # test
    python3 crawl_indications.py                          # 14 620 CIS commercialisés
    python3 crawl_indications.py --workers 4

Conçu pour être relancé : les CIS déjà présents dans `fiche` sont ignorés.
"""
from __future__ import annotations

import argparse
import html
import re
import sqlite3
import threading
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DB = ROOT / "data" / "armoire.db"
URL = "https://base-donnees-publique.medicaments.gouv.fr/medicament/{cis}/extrait"

UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36 ArmoirePerso/1.0"
_lock = threading.Lock()
_stats = {"ok": 0, "vide": 0, "erreur": 0}


def fetch(cis: str) -> str:
    req = urllib.request.Request(URL.format(cis=cis), headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=45) as r:
        return r.read().decode("utf-8", errors="replace")


TAG_RE = re.compile(r"<[^>]+>")


def to_text(fragment: str) -> str:
    fragment = re.sub(r"(?is)<(script|style)[^>]*>.*?</\1>", " ", fragment)
    fragment = re.sub(r"(?i)<br\s*/?>|</p>|</div>|</li>|</h[1-6]>", "\n", fragment)
    txt = html.unescape(TAG_RE.sub(" ", fragment))
    txt = txt.replace("\xa0", " ")
    txt = re.sub(r"[ \t]+", " ", txt)
    txt = re.sub(r"\n\s*\n+", "\n", txt)
    return txt.strip()


HEAD_RE = re.compile(r"(?is)<h([1-4])[^>]*>(.*?)</h\1>")


def sections(raw: str) -> list[tuple[int, int, str]]:
    """Liste (position, niveau, titre) des titres de la page."""
    out = []
    for m in HEAD_RE.finditer(raw):
        titre = to_text(m.group(2))
        if titre:
            out.append((m.start(), int(m.group(1)), titre))
    return out


def between(raw: str, heads: list[tuple[int, int, str]], start_idx: int) -> str:
    start = heads[start_idx][0]
    end = heads[start_idx + 1][0] if start_idx + 1 < len(heads) else len(raw)
    return to_text(raw[start:end])


def extract(raw: str) -> tuple[str, str]:
    """Retourne (indications, posologie).

    La page BDPM reprend le RCP de l'ANSM, découpé par ancres nommées :
    ``RcpIndicTherap`` (4.1), ``RcpPosoAdmin`` (4.2), ``RcpContreindications`` (4.3).
    Beaucoup plus fiable que de chercher les titres, qui apparaissent aussi
    dans le sommaire de navigation.
    """
    def block(start_anchor: str, end_anchors: tuple[str, ...]) -> str:
        i = raw.find(f'name="{start_anchor}"')
        if i < 0:
            return ""
        i = raw.find(">", i) + 1  # on saute la balise d'ancre elle-même
        ends = [raw.find(f'name="{a}"', i + 1) for a in end_anchors]
        ends = [e for e in ends if e > i]
        j = min(ends) if ends else len(raw)
        return to_text(raw[i:j])

    ind = block("RcpIndicTherap", ("RcpPosoAdmin",))
    pos = block("RcpPosoAdmin", ("RcpContreindications", "RcpContreIndic", "RcpMisesEnGarde"))

    if not ind or not pos:
        # Repli : recherche par titre, en prenant la DERNIÈRE occurrence
        # (le sommaire contient les mêmes libellés avant le corps).
        heads = sections(raw)
        for i, (_, _, t) in enumerate(heads):
            tt = t.lower()
            if not ind and ("indications thérapeutiques" in tt or re.match(r"^4\.1\b", t)):
                ind = between(raw, heads, i)
            if not pos and ("posologie et mode d'administration" in tt or re.match(r"^4\.2\b", t)):
                pos = between(raw, heads, i)

    for junk in (
        "Redirection vers le haut de page",
        "Lien de redirection",
        "Indications thérapeutiques",
        "Posologie et mode d'administration",
    ):
        ind = ind.replace(junk, " ")
        pos = pos.replace(junk, " ")
    ind = re.sub(r"^\s*4\.1\.?\s*", "", " ".join(ind.split()))
    pos = re.sub(r"^\s*4\.2\.?\.?\s*", "", " ".join(pos.split()))
    ind = nettoyer_indications(ind)
    return couper_proprement(ind.strip()), couper_proprement(pos.strip())


def couper_proprement(txt: str, maximum: int = 6000) -> str:
    """Coupe sur une fin de phrase ou un espace, jamais au milieu d'un mot."""
    if len(txt) <= maximum:
        return txt
    coupe = txt[:maximum]
    fin = max(coupe.rfind(". "), coupe.rfind(".\n"))
    if fin >= maximum // 2:
        return coupe[: fin + 1].rstrip()
    espace = coupe.rfind(" ")
    return coupe[:espace].rstrip() if espace > 0 else coupe


# ---------------------------------------------------------------- nettoyage

RENVOI_RE = re.compile(
    r"\s*\(?\s*(?:voir|cf\.?|se reporter à)?\s*(?:la\s+)?rubriques?\s*\d+(?:\.\d+)*\s*\)?",
    re.I,
)
RESIDU_RE = re.compile(r"<[a-zA-Z/][^>]{0,80}$|name=\"[^\"]*\"[^ ]{0,20}|<[a-z]+")


def nettoyer_indications(txt: str) -> str:
    """Texte de la rubrique 4.1 lisible : sans renvois internes au RCP,
    sans résidus HTML, puces réelles au lieu des « · » à plat."""
    if not txt:
        return ""
    t = txt.replace("\u2022", " · ")
    t = RESIDU_RE.sub(" ", t)
    t = RENVOI_RE.sub(" ", t)
    t = re.sub(r"\s+([;,.])", r"\1", t)
    t = re.sub(r"\s{2,}", " ", t).strip()
    # « ... de : · la rhinite ; · l'urticaire. » -> puces en début de ligne
    t = re.sub(r"\s*·\s*", "\n• ", t)
    if t.startswith("• "):
        t = "\n" + t
    t = re.sub(r"\n{2,}", "\n", t).strip()
    return t


CLASSE_RE = re.compile(r"Classe pharmacoth[ée]rapeutique\s*:?\s*(.{0,220})", re.I | re.S)
ATC_RE = re.compile(r"\b([A-Z]\d{2}[A-Z]{2}\d{2})\b")


def extract_classe(raw: str) -> tuple[str, str]:
    """(libellé de classe pharmacothérapeutique, code ATC) depuis la rubrique 5.1.

    Exemple : « antihistaminiques anti-H1 » / « R06AX27 ».
    """
    plain = to_text(raw)
    m = CLASSE_RE.search(plain)
    if not m:
        return "", ""
    morceau = m.group(1)
    morceau = re.split(r"(?:Qu.est-ce que|Comment agit|Pourquoi|M[ée]canisme)", morceau)[0]
    morceau = " ".join(morceau.split())
    atc = ATC_RE.search(morceau)
    code = atc.group(1) if atc else ""
    libelle = re.split(r"code\s*ATC", morceau, flags=re.I)[0]
    libelle = libelle.strip(" .,;:-")
    # les exposants HTML deviennent « H 1 », « anti-H 1 » : on recolle
    libelle = re.sub(r"\b([A-Za-z]{2,4}-?[A-Z])\s+(\d{1,2})\b", r"\1\2", libelle)
    libelle = re.sub(r"\s{2,}", " ", libelle).strip(" .,;:-")
    libelle = libelle[:120]
    return libelle, code


NOTICE_HEADS = (
    ("quest", ("qu'est-ce que", "qu’est-ce que")),
    ("agit", ("comment agit",)),
    ("quand", ("doit-il être utilisé", "doit-elle être utilisée", "doit être utilisé")),
)

PARA_RE = re.compile(
    r"<p[^>]*class=(?:\"|')?(AmmCorpsTexteGras|AmmCorpsTexte)(?:\"|')?[^>]*>(.*?)</p>",
    re.S | re.I,
)


def extract_notice(raw: str) -> str:
    """Sections en langage courant de la notice patient, quand l'ANSM la publie.

    Les titres de la notice sont des ``<p class=AmmCorpsTexteGras>``, pas des
    ``<h*>`` : un extracteur qui cherche des titres ne trouve rien.
    Peu de médicaments en disposent (notice harmonisée récente) : renvoie ""
    la plupart du temps, et c'est assumé — on n'invente pas de traduction.
    """
    paras = [(m.group(1), to_text(m.group(2))) for m in PARA_RE.finditer(raw)]
    debut = None
    for i, (genre, txt) in enumerate(paras):
        if genre == "AmmCorpsTexteGras" and any(
            m in txt.lower() for m in NOTICE_HEADS[0][1]
        ):
            debut = i
            break
    if debut is None:
        return ""
    parts: list[str] = []
    courant = None
    for genre, txt in paras[debut:]:
        bas = txt.lower()
        if genre == "AmmCorpsTexteGras":
            if bas.startswith(("que contient", "comment conserver", "contenu de l",
                               "effets indésirables", "avertissements", "autres médicaments")):
                break
            courant = next((cle for cle, motifs in NOTICE_HEADS if any(m in bas for m in motifs)), None)
            if courant is None:
                courant = "autre"
            continue
        if courant in ("quest", "agit", "quand") and len(txt) > 20:
            texte = RENVOI_RE.sub(" ", txt)
            texte = re.sub(r"\s{2,}", " ", texte).strip()
            if texte and texte not in " ".join(parts):
                parts.append(texte[:900])
    return "\n".join(parts)[:2000]




def save(conn: sqlite3.Connection, cis: str, ind: str, pos: str,
         classe: str = "", atc: str = "", notice: str = "") -> None:
    conn.execute(
        "INSERT INTO fiche(cis,indications,posologie,classe_pharma,atc,notice_clair,source_url,fetched_at)"
        " VALUES (?,?,?,?,?,?,?,datetime('now'))"
        " ON CONFLICT(cis) DO UPDATE SET indications=excluded.indications,"
        " posologie=excluded.posologie, classe_pharma=excluded.classe_pharma,"
        " atc=excluded.atc, notice_clair=excluded.notice_clair,"
        " source_url=excluded.source_url, fetched_at=excluded.fetched_at",
        (cis, ind, pos, classe, atc, notice, URL.format(cis=cis)),
    )
    conn.execute("DELETE FROM recherche WHERE cis=?", (cis,))
    nom = conn.execute("SELECT denomination FROM medicament WHERE cis=?", (cis,)).fetchone()
    substances = " ".join(
        f"{s or ''} {d or ''}"
        for s, d in conn.execute("SELECT substance,dosage FROM composition WHERE cis=?", (cis,))
    )
    ind_short = " ".join((ind or "").split())[:1200]
    pos_short = " ".join((pos or "").split())[:1200]
    conn.execute(
        "INSERT INTO recherche(cis,nom,substances,indications) VALUES (?,?,?,?)",
        (cis, nom[0] if nom else cis, substances, f"{ind_short} {pos_short}"),
    )


def worker(cis: str) -> tuple[str, str, str, str, str, str]:
    try:
        raw = fetch(cis)
        ind, pos = extract(raw)
        classe, atc = extract_classe(raw)
        notice = extract_notice(raw)
        return cis, ind, pos, classe, atc, notice
    except Exception as exc:  # réseau, 404...
        return cis, "", f"__ERR__ {exc}", "", "", ""


def main() -> None:
    p = argparse.ArgumentParser()
    p.add_argument("--workers", type=int, default=4)
    p.add_argument("--limit", type=int, default=0)
    p.add_argument("--dry-run", action="store_true")
    p.add_argument("--refresh", action="store_true",
                   help="re-visite aussi les CIS déjà en base (classe pharma + notice)")
    a = p.parse_args()

    conn = sqlite3.connect(DB, timeout=30)
    conn.execute("PRAGMA journal_mode=WAL")
    for col in ("classe_pharma", "atc", "notice_clair"):
        cols = {r[1] for r in conn.execute("PRAGMA table_info(fiche)")}
        if col not in cols:
            conn.execute(f"ALTER TABLE fiche ADD COLUMN {col} TEXT")
            print(f"colonne ajoutée : {col}", flush=True)
    conn.commit()
    where = "" if a.refresh else " WHERE f.cis IS NULL"
    todo = [
        r[0]
        for r in conn.execute(
            "SELECT DISTINCT p.cis FROM presentation p LEFT JOIN fiche f ON f.cis=p.cis" + where
            + " ORDER BY p.cis"
        )
    ]
    if a.limit:
        todo = todo[: a.limit]
    total = len(todo)
    print(f"{total} CIS à traiter ({a.workers} workers)", flush=True)

    if a.dry_run:
        for cis in todo[:3]:
            raw = fetch(cis)
            ind, pos = extract(raw)
            classe, atc = extract_classe(raw)
            notice = extract_notice(raw)
            print(f"\n=== {cis}\nCLASSE: {classe} | ATC: {atc}")
            print(f"INDICATIONS: {ind[:400]}")
            print(f"NOTICE: {notice[:400]}")
        return

    t0 = time.time()
    with ThreadPoolExecutor(max_workers=a.workers) as pool:
        futures = {pool.submit(worker, cis): cis for cis in todo}
        for n, fut in enumerate(as_completed(futures), 1):
            cis, ind, pos, classe, atc, notice = fut.result()
            with _lock:
                if pos.startswith("__ERR__"):
                    _stats["erreur"] += 1
                elif not ind and not pos:
                    _stats["vide"] += 1
                    save(conn, cis, "", "", classe, atc, notice)
                else:
                    _stats["ok"] += 1
                    save(conn, cis, ind, pos, classe, atc, notice)
                if n % 50 == 0:
                    conn.commit()
                    vitesse = n / max(time.time() - t0, 1)
                    reste = (total - n) / vitesse if vitesse else 0
                    print(
                        f"{n}/{total} · ok={_stats['ok']} vide={_stats['vide']} err={_stats['erreur']}"
                        f" · {vitesse:.1f}/s · reste {reste/60:.0f} min",
                        flush=True,
                    )
    conn.commit()
    print(f"Terminé en {(time.time()-t0)/60:.1f} min : {_stats}", flush=True)



if __name__ == "__main__":
    main()
