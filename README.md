# OTG Toolkit (v2.0.0)

Android telefonunuz üzerinden USB OTG ile bağlı **Android, Samsung ve Apple (iOS)** cihazlarını yönetmek için geliştirilmiş hepsi-bir-arada mobil teknik servis ve geliştirici aracı. **Temp Root (`su` / `mtk-su`)** tam uyumludur.

## İndirme (İmzalı APK)

- **Son Sürüm (`v2.0.0`):** [OTGToolkit-v2.0.0-release.apk](https://github.com/ParongUs/otg-toolkit/raw/main/releases/OTGToolkit-v2.0.0-release.apk)
- **SHA-256:** `c3612b0a9ee284a8774e729c0dd6c2d05eebf94ec3d64bcf54157f5d54d5051a`

## v2.0.0 Yenilikleri

### 1. Samsung Yönetim & Tanılama + Odin Suite
- **Yazılım & Bölge Okuyucu:** Model, Android / One UI sürümü, Güvenlik yaması, **PDA / AP**, **CP / Modem**, **CSC / Bölge**, Bootloader ve Knox/Verified Boot durumunu tek tıkla okuma ve kopyalama.
- **Pil & Depolama Sağlık Kartları:** Görsel ilerleme çubuklarıyla pil seviyesi, sıcaklık (°C), voltaj (mV), döngü sayısı ve `/data` depolama kullanımı.
- **Hızlı Mod Geçişleri & Tanılama:** Download Mode (`adb reboot download`), Recovery, Normal Reboot, Donanım/Ekran/RAM/Ağ raporu ve ekran görüntüsü alma.
- **Paket & Uygulama Yöneticisi:** Kullanıcı / Sistem / Devre Dışı filtreleri, arama, yetkili ADB ile devre dışı bırakma, etkinleştirme, veri temizleme ve kaldırma.
- **Odin / Heimdall Flasher:** Yerel USB Odin (`ODIN`↔`LOKE` el sıkışma, PIT okuma, tek bölüm flash, reboot) + Chroot Heimdall ile BL/AP/CP/CSC `.tar`/`.tar.md5`/`.lz4` flash.

### 2. iOS Pro Araç Kutusu (3u Benzeri) + Legacy iOS Kit
- **Cihaz Doğrulama & Kimlik Raporu:** Model adı eşleştirme (iPhone 4S–16 Pro Max), iOS sürümü/yapı no, Seri No, UDID, ECID (hex), Bölge, Aktivasyon durumu, Wi-Fi/BT MAC adresleri.
- **Gerçek Pil Sağlığı & Şarj Döngüsü:** `AppleSmartBattery` üzerinden pil döngüsü (`CycleCount`), tasarım/mevcut mAh kapasitesi, tahmini pil sağlığı yüzdesi ve depolama analizi.
- **Güven, Güç & Recovery Kontrolleri:** Eşleştirme (`idevicepair`), Restart, Kapat, Recovery Moduna Gir/Çık, DFU/Recovery sorgulama (`irecovery -q`).
- **Uygulamalar, Yedekleme & Tanılama:** Kurulu uygulamaları listeleme, `.ipa` kurma, kaldırma (`ideviceinstaller`), tam yedek alma (`idevicebackup2`), ekran görüntüsü (`idevicescreenshot`), crash log çekme (`idevicecrashreport`) ve canlı sistem günlüğü (`idevicesyslog`).
- **Legacy iOS Kit:** Dahili Ubuntu 24.04 ARM64 chroot, `restore.sh` ve tüm ARM64 araçları.

### 3. Legacy iOS Kit Terminal Yazı Gönderme Düzeltmesi
- **Python 3 PTY Köprüsü:** `script` yerine sıfır tamponlamalı (unbuffered) Python 3 PTY köprüsü ile klavye ve sanal tuş girişleri anında iletilir.
- **`--old-menu` Varsayılan Aktif:** `restore.sh` içindeki imleç konumu bekleyen ok-tuşlu menü yerine doğrudan numaralı seçim (`1`, `2`, `3`) ve `y/n` girişi kullanılır.
- **Geliştirilmiş Klavye & DSR Desteği:** Tüm Android klavyelerde Enter/Send tuşu yakalanır, ANSI `ESC[6n` sorgularına otomatik yanıt verilir ve `↑`/`↓`/`Enter`/`1-6`/`y`/`n`/`Ctrl+C` sanal tuşları eklenmiştir.

### 4. Yenilenen Modern Koyu Arayüz (Material 3)
- Obsidian Slate koyu tema, platform renk kodlu kartlar (Android Yeşil, Samsung Mavi, iOS Mor, Terminal Cyan), hızlı erişim 2x2 başlatıcı ve bağlı USB cihaz kartlarında doğrudan araç kısayolları.

## Derleme

```bash
gradle testReleaseUnitTest assembleRelease --no-daemon
```
