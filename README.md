# Serkan Hocam TV

Android TV Box ve Android Smart TV uyumlu IPTV / VOD uygulaması.

## Kumanda kullanımı

### Canlı TV
- **CH+ / CH-**: Önceki / sonraki kanal
- **D-pad Yukarı / Aşağı**: Önceki / sonraki kanal
- **OK / Enter**: Oynat / duraklat
- **Geri / Escape**: Oynatıcıdan çık

### Film ve diziler
- **D-pad Sol**: 10 saniye geri sar
- **D-pad Sağ**: 10 saniye ileri sar
- **OK / Enter**: Oynat / duraklat
- **Geri / Escape**: Oynatıcıdan çık

Film/dizi modunda D-pad yön tuşları kanal değiştirmez. Canlı TV modunda yatay yön tuşları sarma yapmaz; kanal geçişi yalnızca CH+/CH- veya D-pad Yukarı/Aşağı ile yapılır. Böylece iki kumanda işlevi birbirine karışmaz.

## Derleme

Android Studio ile projeyi açıp Gradle senkronizasyonunu tamamlayın. JDK 17 ve Gradle 8.7 kullanılır. GitHub Actions, `main` veya `master` dalına gönderimde `assembleDebug` çalıştırır ve APK dosyasını artifact olarak yükler.


## Son oynatıcı düzenlemesi
- Oynatıcı ekranındaki sabit üst başlık/geri butonu katmanı kaldırıldı.
- Video artık ekranın tamamını kaplar; oynatıcı kontrolleri yalnızca kullanıcı etkileşimiyle görünür.
- Geri çıkış kumandanın BACK tuşuyla yapılır.
- Yayın açılışındaki kapanmanın kesin kök nedenini doğrulamak için gerçek cihazdan Android Studio Logcat kaydı gerekir.
