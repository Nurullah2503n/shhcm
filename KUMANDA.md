# Kumanda Kullanımı (Android TV Box / Smart TV)

## Ana ekran
| Tuş | İşlev |
|---|---|
| Yön tuşları | Kategori / kanal listesinde gezinme |
| OK | Kanalı aç / kategoriyi seç |
| MENU | M3U8 ekle penceresini aç |

## Canlı yayın izlerken
| Tuş | İşlev |
|---|---|
| Yukarı veya CH+ / Sayfa Yukarı / ⏭ | Sonraki kanal |
| Aşağı veya CH- / Sayfa Aşağı / ⏮ | Önceki kanal |
| 0-9 rakamları | Kanal numarasına git (1,5 sn sonra açılır) |
| Sol / Sağ | Kanal bilgisini gösterir (sarma yok) |
| OK / Oynat-Duraklat | Durdur / devam |
| Geri | Çıkış |

## Film / dizi izlerken
| Tuş | İşlev |
|---|---|
| Sağ veya ⏩ | 10 sn ileri (basılı tutunca 30 sn, sonra 60 sn) |
| Sol veya ⏪ | 10 sn geri (basılı tutunca hızlanır) |
| Yukarı / Aşağı | Sadece oynatma çubuğunu gösterir, kanal DEĞİŞMEZ |
| CH+ / CH- / ⏭ / ⏮ | Sonraki / önceki içerik |
| OK / Oynat-Duraklat | Durdur / devam |
| Geri | Çıkış |

Sarma ile kanal geçişi birbirine karışmaz: sarma tuşları (Sol/Sağ, ⏪ ⏩) yalnızca film/dizide çalışır,
Yukarı/Aşağı ile kanal geçişi yalnızca canlı yayında çalışır.

## Kanal adı bandı
Kanal değiştirirken (Yukarı/Aşağı, CH+/CH-, rakam tuşları) ekranın sol altında büyük puntolu
kanal numarası, adı ve kategorisi 3,5 saniye görünür. Sol/Sağ tuşu da canlı yayında bandı tekrar gösterir.

## Donma / kopma önlemleri
* Hızlı kanal geçişinde (tuşa üst üste basınca) yayın her kanalda ayrı açılmaz; tuş bırakıldıktan
  0,4 sn sonra yalnızca son kanal açılır. Bant ve kanal adı ise anında güncellenir.
* Yayın adresi kontrolü kısa zaman aşımlıdır (en fazla 10 sn) ve kanal değişince iptal edilir.
* Ağ koparsa yayın otomatik 3 kez yeniden bağlanır.
* 20 sn boyunca tamponda takılan yayın kendiliğinden yeniden bağlanır (2 deneme).
* Uzantısız adreslerde format tanınmazsa önce HLS, sonra DASH olarak otomatik denenir.

## Ekranın uyumaması
Oynatıcı açıkken ekran ve ekran koruyucu (daydream) devre dışıdır; ayrıca ağ/CPU uyku kilidi tutulur.
