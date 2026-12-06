# Değişiklikler

* Logo: uygulama simgesi, TV afişi ve uygulama içi logo eklendi.
* Açılışta logolu video intro (res/raw/intro_video.mp4).
* Kumanda desteği: kanal geçişi, rakamla kanal seçimi, film/dizide ileri-geri sarma.
* Sarma tuşları yalnızca film/dizide, kanal geçişi yalnızca canlı yayında çalışır (karışma yok).
* Kanal değişiminde büyük kanal adı bandı.
* Donma önlemleri: debounce, kısa zaman aşımı, otomatik yeniden bağlanma, takılma denetimi, format yedeği.
* Yayın izlerken ekran uyku moduna geçmez (FLAG_KEEP_SCREEN_ON + WAKE_LOCK).
* Tam ekran (sistem çubukları gizli) oynatıcı; uygulamaya dönünce yayın kaldığı yerden devam eder.
* .gitignore eklendi.
* Yön desteği: uygulama artık dikey ve yatay çalışır (sistem döndürme ayarını izler). Dikeyde kategoriler
  üstte yatay şerit, kanallar 2+ sütun (layout-port). Sütun sayısı ekran genişliğine göre otomatik.
* Ekran döndürülünce kanal listesi yeniden indirilmez (ChannelCache), seçili kategori korunur.
* M3U8 ekle penceresi küçük ekranlarda kaydırılabilir.
* Manifest: dikey/yatay ekran zorunluluğu kaldırıldı (screen.portrait / screen.landscape required=false).
