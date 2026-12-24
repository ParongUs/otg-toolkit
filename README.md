# OTG Toolkit (ADB · Fastboot · Odin · Legacy iOS Kit)

Android telefonunuza USB OTG ile bağladığınız Android, Samsung ve Apple iOS cihazlarını doğrudan telefondan yönetebilmek için geliştirilmiş (temp root uyumlu) hepsi bir arada USB araç kutusu.

## Özellikler

- **Cihazlar & Temp Root Yönetimi**
  - `su`, `/sbin/su`, `/system/bin/su`, `/data/local/tmp/su`, `/data/local/tmp/mtk-su` (`-c` ve `stdin` modları) otomatik algılama + özel root komutu tanımlama.
  - SELinux durumu ve tek tuşla `setenforce 0` (Permissive).
  - Android `UsbManager` + Root `/sys/bus/usb/devices` çift katmanlı USB OTG tarama: **Android ADB / Fastboot**, **Samsung Download Mode (Odin)**, **Apple Normal / Recovery / DFU**, **Qualcomm EDL 9008**, **MediaTek BROM**.
- **ADB & Fastboot Tools (v37.0.0 — APK içine statik gömülü)**
  - `arm64-v8a` ve `armeabi-v7a` statik `adb` / `fastboot` ikilileri dahili gelir, çevrimdışı çalışır.
  - APK kur (`install`), Sideload ZIP, Dosya gönder (`push`), Wi-Fi ADB, Reboot menüsü, A/B slot geçişi, `.img` flash/boot, Bootloader Unlock ve etkileşimli `adb shell`.
- **Samsung Odin / Heimdall**
  - **Yerel Android USB Odin (Loke) Motoru:** Sıfır kurulumla Samsung Download Mode (`04e8:685d`, `6601`, `68c3`) üzerinde `ODIN`↔`LOKE` handshake, PIT okuma ve ayrıştırma, tek bölüm ham imaj flashlama ve yeniden başlatma.
  - **Heimdall ARM64 (Ubuntu Chroot):** BL / AP / CP / CSC (`.tar`, `.tar.md5`, `.lz4`) paketlerini otomatik açıp cihazın PIT tablosuyla eşleştirerek temp root `/dev/bus/usb` üzerinden flashlama + özel `heimdall` komut satırı.
- **Legacy iOS Kit (Ubuntu 24.04.5 ARM64 Chroot — APK içine gömülü)**
  - Gömülü Ubuntu 24.04.5 LTS ARM64 base + `Legacy-iOS-Kit` ARM64 araçları (`usbmuxd`, `ideviceinfo`, `idevicerestore`, `irecovery`, `gaster`, `futurerestore`, `tsschecker`, `ipsw`, `pwnedDFU` vb.).
  - Android çekirdeği için `aid_inet` / `aid_net_raw` ağ düzeltmesi, `/dev/bus/usb` + `/sdcard` bind-mount, tek tuşla iOS araçları ve gerçek PTY (`script -qefc`) üzerinden etkileşimli `./restore.sh`.
- **Etkileşimli Terminal**
  - Root Shell, Ubuntu Chroot, Legacy iOS Kit (`./restore.sh`) ve ADB Shell hazır oturumları, ANSI renk desteği ve dokunmatik sanal tuş çubuğu (`Ctrl+C`, `Enter`, `ESC`, `Tab`, `y/n`, `1-5`).

## İndirme

Hazır imzalı APK dosyasını doğrudan telefonunuza indirebilirsiniz:
- **Direct APK (v1.1.1, 89 MB):** [OTGToolkit-v1.1.1-release.apk](https://github.com/ParongUs/otg-toolkit/raw/main/releases/OTGToolkit-v1.1.1-release.apk)
- **Releases Sayfası:** https://github.com/ParongUs/otg-toolkit/releases/tag/v1.1.1

## Kaynaktan Derleme

```bash
chmod +x scripts/fetch-toolchains.sh
./scripts/fetch-toolchains.sh
gradle testReleaseUnitTest assembleRelease
```

## Gereksinimler

- Android 8.0+ (API 26+) ve USB OTG desteği
- Tam `/dev/bus/usb` erişimi, Ubuntu ARM64 chroot, Legacy iOS Kit ve Heimdall için **Root / Temp Root** (`arm64-v8a` önerilir)
