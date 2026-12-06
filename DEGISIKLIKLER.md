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
