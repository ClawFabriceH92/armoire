#!/bin/bash
# Attend la fin du pull Qwen4 sur ia162 (.162) avant de recrawler la BDPM,
# pour ne pas se partager la bande passante avec le telechargement du modele.
set -u
LOG=/root/projects/armoire/data/crawl_refresh.log
echo "[$(date +%H:%M)] attente fin du pull qwen4..." > "$LOG"
for i in $(seq 1 240); do
  if ! ssh -o ConnectTimeout=8 -o BatchMode=yes root@192.168.0.162 "pgrep -f '^ollama pull' >/dev/null" 2>/dev/null; then
    echo "[$(date +%H:%M)] pull termine, demarrage du crawl" >> "$LOG"
    break
  fi
  sleep 60
done
cd /root/projects/armoire/server || exit 1
nohup /root/projects/armoire/venv/bin/python crawl_indications.py --refresh --workers 6 >> "$LOG" 2>&1 &
echo "[$(date +%H:%M)] crawl lance pid $!" >> "$LOG"
