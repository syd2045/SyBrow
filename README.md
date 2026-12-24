# SyBrow (Clean WebView Build)

Browser Android ringan berbasis system `WebView`:
- Multi-tab; tekan lama tautan untuk buka di tab baru / tab privat
- Mode privat (cookie dan penyimpanan terpisah, lihat catatan)
- AdBlock ringan berbasis host list (`assets/adblock_hosts.txt`)
- Picture-in-Picture, video layar penuh, unggah dan unduh file
- Kunci aplikasi opsional (PIN / biometrik sistem)

Catatan mode privat: isolasi penuh membutuhkan Android System WebView yang
mendukung multi-profile. Jika tidak didukung, cookie diblokir selama tab privat
aktif, tetapi cache masih dipakai bersama. Aplikasi menampilkan peringatannya.

## Build lokal

Kebutuhan: JDK 17, Android SDK (platform 34), internet saat build pertama.

```bash
export ANDROID_HOME=/lokasi/android-sdk
bash build.sh debug      # atau: bash build.sh release
```

Windows: buat `local.properties` berisi `sdk.dir=C\:\\Users\\NAMA\\AppData\\Local\\Android\\Sdk`,
lalu jalankan `gradlew.bat assembleDebug`.

### Termux

```bash
pkg install openjdk-17 aapt2
export ANDROID_HOME=$HOME/android-sdk   # SDK dengan platforms/android-34
bash build.sh debug
```

Jika `aapt2` Termux gagal membaca `android-34/android.jar`, perbarui dengan `pkg upgrade`.

## Tanda tangan release

Tanpa konfigurasi, APK release ditandatangani dengan debug key (bisa dipasang,
tapi bukan untuk distribusi). Untuk key sendiri:

```bash
keytool -genkey -v -keystore release.jks -alias sybrow -keyalg RSA -keysize 2048 -validity 10000
```

Buat `keystore.properties` di root proyek (jangan di-commit):

```properties
storeFile=release.jks
storePassword=...
keyAlias=sybrow
keyPassword=...
```

## GitHub Actions

Workflow **Build Android APK** menghasilkan artefak `SyBrow-APK`. Debug key di
runner berubah setiap kali, sehingga APK baru tidak bisa menimpa yang lama.
