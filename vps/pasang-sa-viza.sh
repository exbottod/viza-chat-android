#!/usr/bin/env bash
# Pasang service account project viza-chat untuk server dompet.
# Pakai: sudo bash pasang-sa-viza.sh /path/ke/kunci-baru.json
set -uo pipefail
DIR=/opt/viza-api
BARU="${1:-}"
[ "$(id -u)" = 0 ] || { echo "Jalankan sebagai root (sudo)"; exit 1; }
[ -n "$BARU" ] && [ -f "$BARU" ] || { echo "Pakai: sudo bash pasang-sa-viza.sh /path/ke/kunci-baru.json"; exit 1; }

PROJ=$(node -e 'try{console.log(require(process.argv[1]).project_id||"")}catch(e){console.log("")}' "$BARU")
echo "project_id berkas baru: ${PROJ:--}"
[ "$PROJ" = "viza-chat" ] || { echo "BERHENTI: project_id bukan viza-chat, jangan dipasang"; exit 1; }

if [ -f "$DIR/firebase-sa.json" ]; then
  cp "$DIR/firebase-sa.json" "$DIR/firebase-sa.json.bak-$(date +%Y%m%d-%H%M%S)"
  echo "cadangan dibuat"
fi
install -m 600 "$BARU" "$DIR/firebase-sa.json"
echo "service account viza-chat terpasang"

for s in viza-api viza-dompet; do
  if systemctl list-units --full -all | grep -q "$s.service"; then
    systemctl restart "$s" && echo "layanan $s dijalankan ulang"
  fi
done
sleep 2
curl -s --max-time 10 http://127.0.0.1:8080/health | head -c 200; echo
