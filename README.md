# OTG Toolkit (v2.4.3)

Android telefonunuz üzerinden USB OTG ile bağlı **Android, Samsung ve Apple (iOS)** cihazlarını yönetmek için geliştirilmiş sade koyu arayüzlü mobil teknik servis ve geliştirici aracı. **Temp Root (`su` / `mtk-su`)** tam uyumludur.

## İndirme (İmzalı APK)

- **Son Sürüm (`v2.4.3`):** [OTGToolkit-v2.4.3-release.apk](https://github.com/ParongUs/otg-toolkit/raw/main/releases/OTGToolkit-v2.4.3-release.apk)
- **SHA-256:** `0fd0f7ff2bdd5a4d06f73a624b27afa4b2af703574ef4fcd921958178d0ae9fe`

## v2.4.3 Düzeltmeleri

- **Legacy iOS Kit `Killed` Hatası Giderildi:**
  - `pkill -9 -f usbmuxd` ve `pgrep -f usbmuxd` komutları `bash -c` / Python PTY sarmalayıcısının kendi komut satırıyla eşleşip kendini sonlandırıyordu (`Killed`). Tüm kontroller tam işlem adı eşleşmesine (`killall -9 usbmuxd || pkill -9 -x usbmuxd` ve `pidof usbmuxd || pgrep -x usbmuxd`) çevrildi.
- **`sysfs: Device or resource busy` Mount Kontrolü Düzeltildi:**
  - Android'de `/proc/mounts` `/data/data/...` yolunu kaydederken uygulamanın `/data/user/0/...` yolunu kontrol etmesi nedeniyle oluşan çift mount uyarısı giderildi (`ubuntu-arm64/<alt-dizin> ` eşleşmesi + `mountpoint -q` kontrolü).

## v2.4.2 Yenilikleri

- **Android Dosya Yöneticisi Entegrasyonu (`zenity` Köprüsü + `Dosya Seç` Tuşu):**
  - `Legacy iOS Kit` içinde `Select Target IPSW` / `Select Base IPSW` seçildiğinde doğrudan Android dosya yöneticisi açılır ve seçilen dosya yolu otomatik olarak `restore.sh` içine aktarılır.
  - Terminal alt tuş çubuğunun en başına manuel **`Dosya Seç`** tuşu eklendi; yol isteyen herhangi bir komutta tek dokunuşla dosya seçip gönderebilirsiniz.
  - `/sdcard` altındaki büyük `.ipsw` dosyaları kopyalanmadan doğrudan `/mnt/sdcard/...` yoluyla bağlanır (`aid_media_rw` izin desteğiyle).

## v2.4.1 Düzeltmeleri

- **iOS Cihaz Algılanmama (`No device found!`) Hatası Giderildi:**
  - Ubuntu 24.04 içinde `/var/run` -> `/run` bağlantısı olduğu için önceki sürümlerin oluşturduğu `/run/usbmuxd` klasörü otomatik temizlenir; `usbmuxd` artık `/var/run/usbmuxd` UNIX soketini sorunsuz açar.
  - `sudoers` dosyasına `Defaults env_keep += "LD_LIBRARY_PATH"` eklendi; `/var/lib/lockdown` ve `/dev/bus/usb/*/*` (`aid_usb`, `chmod 666`) izinleri otomatik düzenlenir.
  - Önceki çalışmalardan kalan `tmp*` klasörleri başlatma öncesinde temizlenir ve temiz root `usbmuxd` önceden başlatılıp soket hazır olana kadar beklenir.

## v2.4.0 Yenilikleri

- **iOS Jailbreak Sekmesi (`iOS -> Jailbreak`):**
  - Otomatik çip / CPID uyumluluk tespiti (`A5–A18` cihazlar için uygun yöntemi gösterir).
  - **palera1n v2.4 (Linux ARM64):** Tek dokunuşla Ubuntu chroot içine kurulum, **Rootless (`-l`)**, **Rootful (`-f`)**, **FakeFS Oluştur (`-f -c`)**, **DFU Helper (`-D`)** ve **JB Kaldır (`--force-revert`)**.
  - **Legacy iOS Kit (A5–A7):** Doğrudan `--jailbreak`, `--pwn`, `--dfuhelper`, `--kdfu` ve `--sshrd` başlatıcıları.
  - **IPA Sideload:** Desteklenen açık kaynak jailbreak `.ipa` paketlerini `ideviceinstaller` ile kurma.
- **Android Root Sekmesi (`ADB / Fastboot -> Root`):**
  - Hedef cihaz bağlantı, bootloader kilit, aktif A/B slot, önerilen bölüm (`init_boot` / `boot`) ve kurulu root yöneticisi (`Magisk` / `KernelSU` / `APatch`) tespiti.
  - Resmi **Magisk v31.1** ve **KernelSU v3.3.2** APK indirip ADB ile kurma, yerel APK kurulumu ve recovery `.zip` sideload.
  - **Fastboot İmaj İşlemleri:** Geçici başlatma (`fastboot boot`), `init_boot` / `boot` / `recovery` / `vbmeta` (`--disable-verity --disable-verification` seçenekli) flash ve `Bootloader` / `Fastbootd` / `Recovery` yeniden başlatma.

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
