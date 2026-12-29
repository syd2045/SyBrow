# SyBrow

Browser Android ringan berbasis `WebView` sistem. Proyek ini tidak memakai
library pihak ketiga: antarmuka dan logikanya ditulis dengan framework Android
dan Kotlin, sehingga ukuran APK tetap kecil.

Tampilannya mengikuti pola Chrome Android — omnibox membulat di atas dan bilah
navigasi di bawah — dengan beranda ala tab baru yang menampilkan foto online
berganti otomatis, situs sering dikunjungi, bookmark, dan riwayat.

## Tampilan

| Beranda | Menu cepat | Pengaturan |
| :---: | :---: | :---: |
| <img src="image/beranda.jpg" alt="Beranda SyBrow" width="200"> | <img src="image/menu.jpg" alt="Menu cepat" width="200"> | <img src="image/pengaturan.jpg" alt="Pengaturan" width="200"> |
| <img src="image/tab.jpg" alt="Daftar tab" width="200"> | <img src="image/beranda-slideshow.jpg" alt="Foto beranda berganti otomatis" width="200"> | |

## Fitur

- Multi-tab dalam tampilan kartu; jendela privat berjalan di proses terpisah
- Omnibox dengan pelengkapan otomatis saat mengetik dan saran dari riwayat, bookmark, domain populer, serta DuckDuckGo
- Pull-to-refresh, cari di halaman, mode desktop, unggah dan unduh file, serta Picture-in-Picture otomatis
- Blokir iklan berbasis daftar host yang tertanam di kode, dengan pengecualian otomatis untuk halaman login/captcha dan opsi aktif/nonaktif per situs melalui Info situs
- Menu cepat bergrid dan pengaturan bertab dengan sakelar langsung (mesin pencari, ukuran teks, blokir iklan, dan privasi)
- Tema aplikasi dan tema situs diatur terpisah: Sesuai sistem, Terang, atau Gelap; mengikuti perubahan tema sistem secara langsung
- Kunci aplikasi opsional (PIN / biometrik), tombol panik, dan layar samar
- Pengecekan pembaruan otomatis saat aplikasi dibuka, ditampilkan lewat banner dengan catatan rilis lengkap dan pemasangan langsung dari GitHub Releases

Fitur pemindaian QR dan beberapa utilitas yang jarang dipakai sengaja tidak
disertakan agar aplikasi tetap ringan.

### Catatan mode privat

Isolasi penuh bergantung pada dukungan multi-profil di Android System WebView.
Pada perangkat yang tidak mendukungnya, cookie diblokir selama tab privat aktif,
tetapi cache masih dipakai bersama. Aplikasi menampilkan pemberitahuan untuk
kondisi ini.

## Build

Membutuhkan JDK 17 dan Android SDK dengan platform 34.

```bash
export ANDROID_HOME=/lokasi/android-sdk
bash build.sh release
```

Untuk build debug, jalankan `bash build.sh debug`. Di Windows, isi
`local.properties` dengan `sdk.dir=...` lalu jalankan `gradlew.bat assembleRelease`.

### Termux

```bash
pkg install openjdk-17 aapt2
export ANDROID_HOME=$HOME/android-sdk
bash build.sh debug
```

Jika `aapt2` Termux gagal membaca `android-34/android.jar`, perbarui paketnya
dengan `pkg upgrade`.

### Tanda tangan release

Tanpa `keystore.properties`, APK release ditandatangani dengan kunci debug.
Untuk distribusi, buat `release.jks` lalu buat `keystore.properties` di root
proyek:

```properties
storeFile=release.jks
storePassword=...
keyAlias=sybrow
keyPassword=...
```

Kedua file tersebut tidak boleh di-commit.

## GitHub Actions

Workflow **Build Android APK** berjalan pada push ke `main` dan pada tag `v*`.
Bila dipicu dari tag, workflow memeriksa kecocokan tag dengan `versionName`
lalu menerbitkan APK ke GitHub Release. Rilis resmi memakai keystore dari secret
`KEYSTORE_BASE64` dan `KEYSTORE_PROPERTIES` agar pembaruan in-app tetap dapat
menimpa pemasangan sebelumnya.

## Lisensi

Kode ini boleh dimodifikasi dan didistribusikan ulang dengan syarat mencantumkan
tautan ke repositori asal: https://github.com/syd2045/SyBrow . Ketentuan lengkap
terdapat di berkas [LICENSE](LICENSE).
