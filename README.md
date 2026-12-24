# OTG Toolkit (v2.1.0)

Android telefonunuz üzerinden USB OTG ile bağlı **Android, Samsung ve Apple (iOS)** cihazlarını yönetmek için geliştirilmiş **Miuix / HyperOS 4** tasarımlı hepsi-bir-arada mobil teknik servis ve geliştirici aracı. **Temp Root (`su` / `mtk-su`)** tam uyumludur.

## İndirme (İmzalı APK)

- **Son Sürüm (`v2.1.0`):** [OTGToolkit-v2.1.0-release.apk](https://github.com/ParongUs/otg-toolkit/raw/main/releases/OTGToolkit-v2.1.0-release.apk)
- **SHA-256:** `df8abf2cad8114fcd5800c3fc0ef19c1fb59f688018660d24107daf6a9f0e755`

## v2.1.0 Yenilikleri

- **Miuix / HyperOS 4 Arayüzü:** Saf OLED siyah (`#000000`) arka plan, kenarsız 24dp mat koyu kartlar, büyük yeşil onaylı üst durum kartı, üstte ortalanmış başlık + dairesel cam hızlı kontrol butonu, altta yüzen sıvı-cam hap navigasyon çubuğu (canlı mavi USB cihaz sayacı rozetiyle) ve hap şeklinde sekme anahtarları. Klavye açıldığında alt yüzen menü otomatik gizlenir.
- **Legacy iOS Kit Güncelleme Takılma Düzeltmesi:**
  - `git clone --depth 1` yerine `--filter=blob:none` (shallow olmayan) kısmi klonlama + HTTP/1.1 + 30sn düşük hız zaman aşımı + `tr '\r' '\n'` ile canlı yüzde çıktısı eklendi.
  - `saved/firstrun` ön-oluşturma ile `restore.sh`'nin `apt install zenity` / `add-apt-repository` adımında kilitlenmesi engellendi.

## v2.0.0 Özellikleri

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
