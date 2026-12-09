#!/usr/bin/env python3
"""Publie la base embarquée comme release « db-latest » (prérelease).

Pourquoi une prérelease : l'app cherche sa mise à jour applicative dans
`releases/latest`. Une release de base marquée « latest » casserait ce
mécanisme, donc celle-ci reste en prérelease et l'app la lit par URL fixe.

Sortie : armoire-db.zip (base compressée) + db.json (date, empreinte, taille).
"""
from __future__ import annotations

import hashlib
import json
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSET = ROOT / "android" / "app" / "src" / "main" / "assets" / "armoire.db"
TAG = "db-latest"
REPO = "ClawFabriceH92/armoire"
URL = f"https://github.com/{REPO}/releases/download/{TAG}/armoire-db.zip"


def lire_meta(db: Path) -> dict[str, str]:
    with sqlite3.connect(db) as con:
        try:
            lignes = con.execute("SELECT cle, valeur FROM meta").fetchall()
        except sqlite3.OperationalError:
            return {}
    return {cle: valeur for cle, valeur in lignes}


def main() -> int:
    if not ASSET.exists():
        print(f"Base absente : {ASSET}", file=sys.stderr)
        return 1

    meta = lire_meta(ASSET)
    base_le = meta.get("base_le")
    if not base_le:
        print("meta.base_le absent : relancer tools/build_android_db.py", file=sys.stderr)
        return 1

    tmp = Path(tempfile.mkdtemp(prefix="armoire-db-"))
    archive = tmp / "armoire-db.zip"
    # ZIP_DEFLATED : 59 Mo de SQLite tombent autour de 20 Mo.
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        z.write(ASSET, arcname="armoire.db")

    empreinte = hashlib.sha256(archive.read_bytes()).hexdigest()
    manifeste = {
        "base_le": base_le,
        "medicaments": int(meta.get("medicaments", "0")),
        "sha256": empreinte,
        "taille": archive.stat().st_size,
        "url": URL,
    }
    (tmp / "db.json").write_text(json.dumps(manifeste, ensure_ascii=False, indent=2))
    print(json.dumps(manifeste, ensure_ascii=False))

    existe = subprocess.run(
        ["gh", "release", "view", TAG, "--repo", REPO],
        capture_output=True,
    ).returncode == 0
    if not existe:
        subprocess.run(
            [
                "gh", "release", "create", TAG,
                "--repo", REPO,
                "--title", "Base médicaments (mise à jour dans l'app)",
                "--notes", "Release technique : base BDPM à jour, consommée par "
                           "le bouton « Mettre à jour la base » de l'application.",
                "--prerelease",
            ],
            check=True,
        )
    # Le manifeste vit aussi dans les notes de la release : l'app le lit par
    # l'API (jamais mise en cache longue), alors que l'asset db.json passait
    # par un CDN qui pouvait servir l'ancienne version.
    subprocess.run(
        ["gh", "release", "edit", TAG, "--repo", REPO,
         "--notes", "```json\n" + json.dumps(manifeste, ensure_ascii=False) + "\n```"],
        check=True,
    )
    for fichier in (archive, tmp / "db.json"):
        subprocess.run(
            ["gh", "release", "upload", TAG, str(fichier), "--repo", REPO, "--clobber"],
            check=True,
        )

    shutil.rmtree(tmp, ignore_errors=True)
    print(f"Publié : {URL}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
