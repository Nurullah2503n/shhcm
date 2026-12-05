# SERKAN HOCAM TV — Android & Android TV / TV Box IPTV Uygulaması

**SERKAN HOCAM TV**, Android telefonlar, tabletler, Android TV ve TV Box cihazları (uzaktan kumanda D-Pad uyumlu) için geliştirilmiş modern canlı TV, film ve dizi oynatıcısıdır.

## Özellikler
- **5 Saniyelik Özel Açılış İntrosu:** Açılışta *SERKAN HOCAM TV* intro videosu ve logosu ile başlar.
- **Tamamen İzole İki Ana Kaynak + Özel Linkler:**
  - **Canlı Yayınlar:** Otomatik olarak `https://tiviyo.lxi.be` adresinden çekilir.
  - **Film & Dizi:** Otomatik olarak `https://raw.githubusercontent.com/GitLatte/patr0n/refs/heads/site/lists/power-sinema.m3u` adresinden çekilir. İki kaynak birbirine kesinlikle karışmaz.
  - **Özel Linkler (+ M3U8 / URL Ekle):** Kullanıcılar kendi M3U, M3U8 veya tekil Stream URL bağlantılarını ekleyebilir.
- **Sol Tarafta Dinamik Kategoriler:** Yayınlar yüklendiğinde kategoriler otomatik olarak sol menüde listelenir.
- **Gelişmiş Media3 / ExoPlayer Motoru:** M3U8, M3U, HLS, DASH, TS, MP4 formatlarını destekler ve web sitesinden gelen yayın linklerini otomatik olarak EXO formatına dönüştürerek açar.
- **GitHub Actions Otomatik APK Derleme:** Dosyaları GitHub deponuza yüklediğiniz anda `.github/workflows/build_apk.yml` üzerinden otomatik olarak imzasız Debug APK oluşturulur.
