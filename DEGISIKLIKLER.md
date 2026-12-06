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
* Donma önlemleri (ek): görüntü ilerlemesi her 2 sn denetlenir, 6 sn ilerlemezse yayın yeniden bağlanır;
  tampon takılması 12 sn; ağ kopmasında 5 deneme; internet geri gelince otomatik devam;
  yayın bağlantısında kısa zaman aşımı ve 6 yükleme denemesi.
* Ekran uyumasın: FLAG_KEEP_SCREEN_ON + ekran WakeLock'u (oynatıcı açıkken), ekrandan çıkınca bırakılır.
* M3U8 Ekle penceresine "Sıfırla" düğmesi: sadece eklenenleri sil / hepsini sil (otomatik + eklenen) /
  varsayılana dön. Hepsini sil seçilirse otomatik yayınlar kapanır, sadece eklediğiniz listeler görünür.
* Oynatıcıda üstteki Geri/başlık çubuğu yayın başlayınca kaybolur; ekrana dokununca, kumandada OK/sarma/kanal geçişinde 4 sn görünüp tekrar gizlenir.

## 6 Aralık 2026 – Player üst çubuğu ve giriş animasyonu
- Player açılışında üstteki GERİ/kanal başlığı çubuğu artık gizli başlar; ekranda sabit kalmaz.
- Fare/air-mouse player üzerine geldiğinde çubuk görünür, imleç ayrıldığında gizlenir. Dokunma ve kumanda etkileşimlerinde kısa süreli görünür ve otomatik kaybolur.
- Giriş videosuna yumuşak yakınlaşma ve görünürlük animasyonu eklendi.
- Mevcut giriş videosunun sesi korunarak ayrıca kısa sinematik whoosh/çan efekt sesi eklendi.
