#!/bin/bash
# Mise à jour quotidienne de la base Armoire depuis la BDPM.
# 1) réimporte les fichiers officiels  2) récupère les fiches manquantes
set -uo pipefail
cd /root/projects/armoire || exit 1
LOG="data/maj-$(date +%Y%m%d).log"
{
  echo "=== $(date '+%Y-%m-%d %H:%M:%S') mise à jour BDPM"
  ./venv/bin/python server/build_db.py --force-download
  ./venv/bin/python server/crawl_indications.py --workers 6
  # Base embarquée + publication pour le bouton « Mettre à jour la base »
  ./venv/bin/python tools/build_android_db.py
  ./venv/bin/python tools/publish_db.py
  echo "=== terminé $(date '+%H:%M:%S')"
} >> "$LOG" 2>&1
# Ne garde que 30 jours de journaux
find data -name 'maj-*.log' -mtime +30 -delete 2>/dev/null
