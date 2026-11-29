# Viza White-Label (APK kedua, untuk dijual)

Repo ini terpisah dari repo aplikasi Viza. Isinya sumber Android untuk membangun
APK milik pembeli: nama aplikasi, ikon, nama paket dan Firebase mereka sendiri.

## Alur satu penjualan
1. Pembeli membuat project Firebase sendiri, ikuti firebase/CARA-SETUP-FIREBASE.md.
2. Pembeli mengirim google-services.json, nama aplikasi, dan nama paket.
3. Jalankan:
   tools/build-whitelabel.sh google-services.json "Nama Aplikasi" com.namabrand.app
4. Hasil APK di app/build/outputs/apk/release/ (arm64, armv7, universal).

Skrip menolak paket com.vizachat.app dan otomatis mengganti namespace,
applicationId, package_name di google-services.json, serta sisa sebutan paket Viza
di app/src/main.

## Alamat server yang masih milik Viza
Sebelum APK ini dijual, alamat di bawah masih menunjuk infrastruktur Viza dan harus
diganti ke server pembeli. Kalau tidak diganti, saldo dan data pembeli masuk ke
server Viza.

- app/src/main/java/com/vizachat/app/SupaRepo.kt: viza-wallet.bangexx01.workers.dev, viza-wallet.pages.dev
- app/src/main/java/com/vizachat/app/HiveGames.kt: viza-wallet.bangexx01.workers.dev, viza-wallet.pages.dev
- app/src/main/java/com/vizachat/app/BackupRepo.kt: rezo-agora-token.bangexx01.workers.dev
- app/src/main/java/com/vizachat/app/RoomImages.kt, RoomMusicShare.kt, SupaRepo.kt: Supabase (placeholder GANTI-PROJECT-ANDA)
- app/src/main/java/com/vizachat/app/WaveGames.kt: APP_KEY Wave (placeholder GANTI_APPKEY_WAVE)

## Yang belum termasuk
Voice room butuh server token Agora, dompet butuh server dompet sendiri, dan
game Wave butuh appKey dari akun Wave pembeli.

## Contoh build yang sudah jadi: Viza 1.0.0

Merek Viza, paket `com.vizachatvoice.app`, Firebase project `my-app-e7f8c`.
Hasilnya ada di halaman rilis:
https://github.com/exbottod/rezo-whitelabel/releases/tag/viza-1.0.0

Perintah yang dipakai (jalankan dari folder induk repo, sesuaikan nama berkas):

```bash
./tools/build-whitelabel.sh ~/google-services.json "Viza Chat" com.vizachatvoice.app "Viza Chat"
```

Skrip menolak jalan kalau paket sama dengan paket Viza, dan berhenti sendiri
kalau masih ada satu saja jejak nama Viza di sumber. Hasil build ada di
`build-wl/<slug>/app/build/outputs/apk/release/`.
