#!/usr/bin/env python3
"""Extrait deux informations pratiques du RCP : le moment de prise et la dose maximale.

Principe de sécurité : on ne calcule RIEN. On recopie la phrase du RCP, mot pour mot.
Aucun chiffre n'est déduit, aucune conversion n'est faite.
"""
from __future__ import annotations

import re
import sqlite3
from pathlib import Path

DB = Path(__file__).resolve().parent.parent / "data" / "armoire.db"

MOMENTS = [
    r"au cours des repas",
    r"au moment des repas",
    r"pendant les repas",
    r"avec les repas",
    r"avant les repas",
    r"après les repas",
    r"en dehors des repas",
    r"à jeun",
    r"le matin",
    r"le soir",
    r"au coucher",
    r"avant le coucher",
]

DOSES = [
    r"dose maximale",
    r"ne pas dépasser",
    r"sans dépasser",
    r"maximum de",
    r"dose journalière maximale",
]

RE_PHRASE = re.compile(r"(?<=[.;!?])\s+")


def phrases(texte: str) -> list[str]:
    return [p.strip() for p in RE_PHRASE.split(texte or "") if p.strip()]


ENTETES = re.compile(
    r"^(mode d['’]administration|posologie|administration|voie d['’]administration)\s*[:\-–]?\s*",
    re.I,
)


def nettoyer(frag: str) -> str:
    frag = frag.strip()
    for _ in range(2):
        frag = ENTETES.sub("", frag)
    return frag


def extraire(texte: str) -> tuple[str | None, str | None]:
    moment = dose = None
    for p in phrases(texte):
        bas = p.lower()
        pk = bool(
            re.search(
                r"\b(absorb|biodisponibilit|pharmacocin|concentration plasmatique|"
                r"pic sérique|demi-vie|métabolis)\w*",
                bas,
            )
        )
        instructif = not pk and (
            bool(
                re.search(
                    r"\b(doi(t|vent) être (pris|avalé|administré)|à prendre|prendre|avaler|"
                    r"administrer|laisser fondre|de préférence)\b",
                    bas,
                )
            )
            or bool(re.match(r"^(le matin|le soir|à jeun|au coucher|au moment)", bas))
            or bool(re.search(r"\d", bas))
        )

        if moment is None and instructif:
            for motif in MOMENTS:
                if re.search(motif, bas):
                    frag = nettoyer(p)
                    moment = frag[:160].rsplit(" ", 1)[0] if len(frag) > 160 else frag
                    break

        if dose is None and re.search(r"\d", bas):
            # Une vraie limite comporte une quantité ET une unité. Sans ça, on tombe sur
            # « sans dépasser la dose maximale indiquée dans le tableau ci-dessous », qui
            # renvoie à un tableau absent du texte et n'informe de rien.
            quantifie = bool(
                re.search(
                    r"\d+\s*(mg|g\b|mcg|µg|ui\b|comprim|gélul|gelul|ml\b|goutte|sachet|"
                    r"ampoul|cp\b|bouffée|bouffee|application)",
                    bas,
                )
            )
            if quantifie:
                for motif in DOSES:
                    if re.search(motif, bas):
                        frag = nettoyer(p)
                        dose = frag[:220].rsplit(" ", 1)[0] if len(frag) > 220 else frag
                        break

        if moment and dose:
            break
    return moment, dose


def main() -> None:
    conn = sqlite3.connect(DB)
    conn.row_factory = sqlite3.Row
    conn.execute("ALTER TABLE fiche ADD COLUMN moment_prise TEXT" if False else "SELECT 1")
    lignes = conn.execute(
        "SELECT cis, posologie FROM fiche WHERE posologie != ''"
    ).fetchall()
    n_moment = n_dose = 0
    exemples = []
    for r in lignes:
        m, d = extraire(r["posologie"])
        n_moment += bool(m)
        n_dose += bool(d)
        if len(exemples) < 6 and d:
            exemples.append((r["cis"], m, d))
    total = len(lignes)
    print(f"fiches analysées : {total}")
    print(f"moment de prise   : {n_moment} ({n_moment/total*100:.0f} %)")
    print(f"dose maximale     : {n_dose} ({n_dose/total*100:.0f} %)")
    print("\nexemples :")
    for cis, m, d in exemples:
        print(f"  {cis} | quand : {m}\n         max  : {d}")


if __name__ == "__main__":
    main()
