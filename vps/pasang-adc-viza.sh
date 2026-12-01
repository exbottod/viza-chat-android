#!/usr/bin/env bash
# Pasang kredensial gcloud (ADC) untuk server dompet Viza.
#
# Dipakai kalau pembuatan kunci service account diblokir kebijakan organisasi
# (iam.disableServiceAccountKeyCreation) sehingga "Generate new private key"
# tidak bisa diklik. Dengan ADC, server memakai refresh token akun Google
# pemilik project, bukan berkas kunci service account.
#
# Pakai: sudo bash pasang-adc-viza.sh
set -uo pipefail
DIR=/opt/viza-api
[ "$(id -u)" = 0 ] || { echo "Jalankan sebagai root (sudo)"; exit 1; }

echo "== 1/5 Pasang gcloud =="
if command -v gcloud >/dev/null 2>&1; then
  echo "  gcloud sudah ada: $(gcloud --version 2>/dev/null | head -1)"
else
  if command -v snap >/dev/null 2>&1; then
    snap install google-cloud-cli --classic || true
  fi
  if ! command -v gcloud >/dev/null 2>&1; then
    echo "  snap gagal/tidak ada, pakai apt"
    apt-get update -qq || true
    apt-get install -y -qq apt-transport-https ca-certificates gnupg curl || true
    curl -fsSL https://packages.cloud.google.com/apt/doc/apt-key.gpg \
      | gpg --dearmor -o /usr/share/keyrings/cloud.google.gpg || true
    echo "deb [signed-by=/usr/share/keyrings/cloud.google.gpg] https://packages.cloud.google.com/apt cloud-sdk main" \
      > /etc/apt/sources.list.d/google-cloud-sdk.list
    apt-get update -qq || true
    apt-get install -y -qq google-cloud-cli || true
  fi
fi
command -v gcloud >/dev/null 2>&1 || { echo "BERHENTI: gcloud tidak terpasang"; exit 1; }

echo "== 2/5 Login akun Google pemilik project =="
echo "  Ikuti tautan yang muncul, setujui, lalu tempel kodenya di sini."
echo "  Akun harus punya akses Editor/Owner di project viza-chat."
gcloud auth application-default login --no-launch-browser || {
  echo "BERHENTI: login gagal"; exit 1; }

ADC=""
for c in /root/.config/gcloud/application_default_credentials.json \
         /home/*/.config/gcloud/application_default_credentials.json; do
  [ -f "$c" ] && ADC="$c" && break
done
[ -n "$ADC" ] || { echo "BERHENTI: berkas ADC tidak ditemukan"; exit 1; }

echo "== 3/5 Pasang kredensial untuk server =="
TIPE=$(node -e 'try{console.log(require(process.argv[1]).type||"")}catch(e){console.log("")}' "$ADC")
echo "  jenis kredensial: ${TIPE:--}"
[ "$TIPE" = "authorized_user" ] || { echo "BERHENTI: jenis kredensial bukan authorized_user"; exit 1; }
install -m 600 "$ADC" "$DIR/adc.json" && echo "  tersimpan di $DIR/adc.json"

echo "== 4/5 Singkirkan kunci service account lama =="
if [ -f "$DIR/firebase-sa.json" ]; then
  mv "$DIR/firebase-sa.json" "$DIR/firebase-sa.json.lama-$(date +%Y%m%d-%H%M%S)"
  echo "  firebase-sa.json lama dipindahkan (server sekarang memakai ADC)"
else
  echo "  tidak ada firebase-sa.json"
fi

echo "== 5/5 Jalankan ulang layanan =="
for s in viza-api viza-dompet; do
  if systemctl list-units --full -all 2>/dev/null | grep -q "$s.service"; then
    systemctl restart "$s" && echo "  $s dijalankan ulang"
  fi
done
sleep 3
echo "== Hasil /health =="
curl -s --max-time 10 http://127.0.0.1:8080/health | head -c 400; echo
