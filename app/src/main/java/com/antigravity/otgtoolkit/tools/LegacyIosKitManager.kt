package com.antigravity.otgtoolkit.tools

import android.content.Context
import com.antigravity.otgtoolkit.core.AppPrefs
import com.antigravity.otgtoolkit.core.CommandResult
import com.antigravity.otgtoolkit.core.RootExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class ChrootState(
    val rootfsExtracted: Boolean,
    val likExtracted: Boolean,
    val fullResourcesPresent: Boolean,
    val depsInstalled: Boolean,
    val isMounted: Boolean,
    val usbmuxdRunning: Boolean
)

class LegacyIosKitManager(
    private val context: Context,
    private val rootExecutor: RootExecutor,
    private val prefs: AppPrefs
) {
    val rootfsDir: File
        get() = File(context.filesDir, "ubuntu-arm64")

    val rootfsPath: String
        get() = rootfsDir.absolutePath

    private val likInsideChroot = "/opt/Legacy-iOS-Kit"
    private val likBinPath = "/opt/Legacy-iOS-Kit/bin/linux/arm64"
    private val likLibPath = "/opt/Legacy-iOS-Kit/bin/linux/arm64/lib"

    suspend fun inspectState(): ChrootState = withContext(Dispatchers.IO) {
        val r = RootExecutor.shellQuote(rootfsPath)
        val checkScript = """
            echo "ROOTFS=$( [ -x $r/usr/bin/bash ] && echo 1 || echo 0 )"
            echo "LIK=$( [ -f $r$likInsideChroot/restore.sh ] && echo 1 || echo 0 )"
            echo "RES=$( [ -d $r$likInsideChroot/resources ] && [ ! -f $r$likInsideChroot/resources/new ] && echo 1 || echo 0 )"
            echo "DEPS=$( [ -f $r/etc/otgtoolkit_deps_ok ] && echo 1 || echo 0 )"
            echo "MOUNT=$( grep -q "ubuntu-arm64/proc " /proc/mounts 2>/dev/null && echo 1 || echo 0 )"
            echo "USBMUX=$( [ -S $r/run/usbmuxd ] && (pidof usbmuxd >/dev/null 2>&1 || pgrep -x usbmuxd >/dev/null 2>&1) && echo 1 || echo 0 )"
        """.trimIndent()
        val res = rootExecutor.runScript(checkScript, asRoot = true)
        val map = res.output.lines()
            .filter { it.contains("=") }
            .associate {
                val idx = it.indexOf('=')
                it.substring(0, idx).trim() to (it.substring(idx + 1).trim() == "1")
            }
        ChrootState(
            rootfsExtracted = map["ROOTFS"] == true,
            likExtracted = map["LIK"] == true,
            fullResourcesPresent = map["RES"] == true,
            depsInstalled = map["DEPS"] == true,
            isMounted = map["MOUNT"] == true,
            usbmuxdRunning = map["USBMUX"] == true
        )
    }

    suspend fun installEnvironment(onLine: (String) -> Unit): CommandResult = withContext(Dispatchers.IO) {
        onLine("[1/5] APK içindeki Ubuntu 24.04 ARM64 & Legacy iOS Kit arşivleri hazırlanıyor...")
        val ubuntuAsset = copyAssetToCache("ubuntu-base-arm64.tgz.bin")
        val likAsset = copyAssetToCache("legacy-ios-kit-arm64.tgz.bin")

        val r = RootExecutor.shellQuote(rootfsPath)
        val uTar = RootExecutor.shellQuote(ubuntuAsset.absolutePath)
        val lTar = RootExecutor.shellQuote(likAsset.absolutePath)

        onLine("[2/5] Ubuntu 24.04 ARM64 rootfs açılıyor (temp root ile)...")
        val extractScript = """
            set -e
            mkdir -p $r
            if [ ! -x $r/usr/bin/bash ]; then
                tar -xzf $uTar -C $r
            else
                echo "Ubuntu rootfs zaten mevcut, atlanıyor."
            fi

            echo "[3/5] Legacy iOS Kit ARM64 araçları çıkarılıyor..."
            mkdir -p $r$likInsideChroot
            tar -xzf $lTar -C $r$likInsideChroot
            chmod +x $r$likInsideChroot/restore.sh $r$likBinPath/* 2>/dev/null || true

            echo "[4/5] Android çekirdeği için DNS, aid_inet/aid_usb grupları ve kullanıcı ayarlanıyor..."
            mkdir -p $r/dev $r/dev/pts $r/dev/shm $r/dev/bus/usb $r/proc $r/sys $r/tmp $r/tmp/otg_picker $r/mnt/sdcard $r/run $r/var/lib/lockdown
            # CRITICAL: In Ubuntu 24.04 /var/run -> /run; /run/usbmuxd MUST be a UNIX socket, NEVER a directory!
            if [ -d $r/run/usbmuxd ]; then rm -rf $r/run/usbmuxd 2>/dev/null || true; fi
            chmod 1777 $r/tmp $r/dev/shm
            chmod 0777 $r/tmp/otg_picker $r/var/lib/lockdown

            printf "nameserver 8.8.8.8\nnameserver 1.1.1.1\n" > $r/etc/resolv.conf
            printf "127.0.0.1 localhost\n::1 localhost\n" > $r/etc/hosts

            # Android CONFIG_ANDROID_PARANOID_NETWORK, USB & storage access groups
            grep -q "^aid_inet:" $r/etc/group || echo "aid_inet:x:3003:root,_apt,lik" >> $r/etc/group
            grep -q "^aid_net_raw:" $r/etc/group || echo "aid_net_raw:x:3004:root,_apt,lik" >> $r/etc/group
            grep -q "^aid_sdcard_rw:" $r/etc/group || echo "aid_sdcard_rw:x:1015:root,lik" >> $r/etc/group
            grep -q "^aid_usb:" $r/etc/group || echo "aid_usb:x:1018:root,lik" >> $r/etc/group
            grep -q "^aid_media_rw:" $r/etc/group || echo "aid_media_rw:x:1023:root,lik" >> $r/etc/group

            mkdir -p $r/etc/apt/apt.conf.d
            printf 'APT::Sandbox::User "root";\nAcquire::ForceIPv4 "true";\n' > $r/etc/apt/apt.conf.d/99otgtoolkit

            # Passwordless sudo preserving LD_LIBRARY_PATH so bundled libssl/libcrypto work under sudo
            mkdir -p $r/etc/sudoers.d
            printf 'Defaults env_keep += "LD_LIBRARY_PATH"\nlik ALL=(ALL:ALL) NOPASSWD: ALL\nroot ALL=(ALL:ALL) NOPASSWD: ALL\n' > $r/etc/sudoers.d/lik
            chmod 0440 $r/etc/sudoers.d/lik
        """.trimIndent()

        val extractResult = rootExecutor.runScript(extractScript, asRoot = true, onLine = onLine)
        ubuntuAsset.delete()
        likAsset.delete()
        if (extractResult.exitCode != 0) {
            onLine("❌ Rootfs çıkarma hatası (exit=${extractResult.exitCode})")
            return@withContext extractResult
        }

        val mountRes = mountChroot(onLine)
        if (mountRes.exitCode != 0) {
            return@withContext mountRes
        }

        onLine("[5/5] Ubuntu paket bağımlılıkları kuruluyor (curl, python3, usbmuxd, libusb, git, sudo...)...")
        val chrootSetup = """
            set -e
            export DEBIAN_FRONTEND=noninteractive
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

            # Ensure lik user exists and belongs to Android network groups
            if ! id -u lik >/dev/null 2>&1; then
                useradd -m -s /bin/bash lik || true
            fi
            usermod -aG aid_inet,aid_net_raw,aid_sdcard_rw lik 2>/dev/null || true
            usermod -aG aid_inet,aid_net_raw _apt 2>/dev/null || true
            usermod -aG aid_inet,aid_net_raw root 2>/dev/null || true

            apt-get update -y
            apt-get install -y --no-install-recommends \
                ca-certificates curl git libssl3 libzstd1 libusb-1.0-0 libcurl4 \
                libreadline8 openssh-client patch python3 unzip usbmuxd usbutils \
                xxd zip zlib1g sudo procps psmisc aria2 iproute2 iputils-ping heimdall-flash lz4 \
                libimobiledevice-utils

            if command -v ping >/dev/null 2>&1; then
                chmod u+s "$(command -v ping)" 2>/dev/null || true
            fi
            usermod -aG sudo,plugdev,aid_inet,aid_net_raw lik 2>/dev/null || true
            chmod 0440 /etc/sudoers.d/lik
            chown -R lik:lik /opt/Legacy-iOS-Kit 2>/dev/null || true
            chmod +x /opt/Legacy-iOS-Kit/restore.sh /opt/Legacy-iOS-Kit/bin/linux/arm64/* 2>/dev/null || true

            touch /etc/otgtoolkit_deps_ok
            echo "✅ Ubuntu ARM64 Chroot & Legacy iOS Kit kurulumu tamamlandı!"
        """.trimIndent()

        runInsideChroot(chrootSetup, asUser = "root", onLine = onLine)
    }

    suspend fun syncFullLegacyIosKit(onLine: (String) -> Unit): CommandResult {
        val mountRes = mountChroot(onLine)
        if (mountRes.exitCode != 0) return mountRes

        onLine("GitHub üzerinden tam Legacy iOS Kit indiriliyor (HTTP/1.1 + canlı ilerleme)...")
        val cmd = """
            set -e
            set -o pipefail
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
            export GIT_TERMINAL_PROMPT=0
            export GIT_HTTP_LOW_SPEED_LIMIT=1024
            export GIT_HTTP_LOW_SPEED_TIME=30

            git config --global --add safe.directory /opt/Legacy-iOS-Kit 2>/dev/null || true
            git config --global http.version HTTP/1.1 2>/dev/null || true
            git config --global http.lowSpeedLimit 1024 2>/dev/null || true
            git config --global http.lowSpeedTime 30 2>/dev/null || true
            git config --global pack.threads 2 2>/dev/null || true

            if [ -d /opt/Legacy-iOS-Kit/.git ] && [ ! -e /opt/Legacy-iOS-Kit/.git/shallow ]; then
                echo "[1/2] Mevcut git deposu güncelleniyor..."
                cd /opt/Legacy-iOS-Kit
                git fetch --progress origin main 2>&1 | tr '\r' '\n' | grep -vE '^\s*$'
                git reset --hard origin/main
            else
                echo "[1/2] Temiz ve hızlı git klonlaması başlıyor (blobless, shallow yok)..."
                rm -rf /opt/Legacy-iOS-Kit-new
                git clone --progress --filter=blob:none \
                    -c http.version=HTTP/1.1 \
                    -c http.lowSpeedLimit=1024 \
                    -c http.lowSpeedTime=30 \
                    -c pack.threads=2 \
                    https://github.com/LukeZGD/Legacy-iOS-Kit.git /opt/Legacy-iOS-Kit-new \
                    2>&1 | tr '\r' '\n' | grep -vE '^\s*$'
                echo "[2/2] Dosyalar yerleştiriliyor..."
                rm -rf /opt/Legacy-iOS-Kit
                mv /opt/Legacy-iOS-Kit-new /opt/Legacy-iOS-Kit
            fi

            mkdir -p /opt/Legacy-iOS-Kit/saved
            OS_VER=$(grep -m1 '^PRETTY_NAME=' /etc/os-release 2>/dev/null | cut -d'"' -f2)
            echo "${'$'}{OS_VER:-Ubuntu 24.04 LTS}" > /opt/Legacy-iOS-Kit/saved/firstrun

            chown -R lik:lik /opt/Legacy-iOS-Kit 2>/dev/null || true
            chmod +x /opt/Legacy-iOS-Kit/restore.sh /opt/Legacy-iOS-Kit/bin/linux/arm64/* 2>/dev/null || true
            echo "✅ Tam Legacy iOS Kit senkronizasyonu tamamlandı!"
        """.trimIndent()
        return runInsideChroot(cmd, asUser = "root", onLine = onLine)
    }

    suspend fun mountChroot(onLine: ((String) -> Unit)? = null): CommandResult {
        val r = RootExecutor.shellQuote(rootfsPath)
        val script = """
            set -e
            mkdir -p $r/proc $r/sys $r/dev $r/dev/pts $r/dev/shm $r/dev/bus/usb $r/mnt/sdcard $r/run $r/var/lib/lockdown
            # Remove accidental /run/usbmuxd directory from older app versions so usbmuxd can bind the UNIX socket
            if [ -d $r/run/usbmuxd ]; then rm -rf $r/run/usbmuxd 2>/dev/null || true; fi
            if [ -d $r/var/run/usbmuxd ]; then rm -rf $r/var/run/usbmuxd 2>/dev/null || true; fi
            chmod 0777 $r/var/lib/lockdown 2>/dev/null || true

            is_mounted() {
                grep -q "ubuntu-arm64/${'$'}1 " /proc/mounts 2>/dev/null || mountpoint -q "$rootfsPath/${'$'}1" 2>/dev/null
            }

            if ! is_mounted "proc"; then
                mount -t proc proc $r/proc 2>/dev/null || true
            fi
            if ! is_mounted "sys"; then
                mount -t sysfs sysfs $r/sys 2>/dev/null || true
            fi
            if ! is_mounted "dev"; then
                mount --bind /dev $r/dev 2>/dev/null || true
            fi
            if ! is_mounted "dev/pts"; then
                mount --bind /dev/pts $r/dev/pts 2>/dev/null || mount -t devpts devpts $r/dev/pts 2>/dev/null || true
            fi
            if [ -d /dev/bus/usb ]; then
                if ! is_mounted "dev/bus/usb"; then
                    mount --bind /dev/bus/usb $r/dev/bus/usb 2>/dev/null || true
                fi
                chmod 755 /dev/bus/usb /dev/bus/usb/* 2>/dev/null || true
                chmod 666 /dev/bus/usb/*/* 2>/dev/null || true
            fi
            if ! is_mounted "dev/shm"; then
                mount -t tmpfs -o mode=1777 tmpfs $r/dev/shm 2>/dev/null || true
            fi
            if [ -d /sdcard ] && ! is_mounted "mnt/sdcard"; then
                mount --bind /sdcard $r/mnt/sdcard 2>/dev/null || true
            fi
            echo "Chroot bağlandı (/proc, /sys, /dev, /dev/bus/usb, /mnt/sdcard)."
        """.trimIndent()
        return rootExecutor.runScript(script, asRoot = true, onLine = onLine)
    }

    suspend fun unmountChroot(onLine: ((String) -> Unit)? = null): CommandResult {
        val script = """
            killall -9 usbmuxd 2>/dev/null || pkill -9 -x usbmuxd 2>/dev/null || true
            for sub in "mnt/sdcard" "dev/shm" "dev/bus/usb" "dev/pts" "dev" "sys" "proc"; do
                if grep -q "ubuntu-arm64/${'$'}sub " /proc/mounts 2>/dev/null; then
                    umount "$rootfsPath/${'$'}sub" 2>/dev/null || umount -l "$rootfsPath/${'$'}sub" 2>/dev/null || true
                fi
            done
            echo "Chroot bağlantısı kesildi."
        """.trimIndent()
        return rootExecutor.runScript(script, asRoot = true, onLine = onLine)
    }

    suspend fun startUsbmuxd(onLine: ((String) -> Unit)? = null): CommandResult {
        val mountRes = mountChroot(onLine)
        if (mountRes.exitCode != 0) return mountRes

        val cmd = """
            killall -9 usbmuxd 2>/dev/null || pkill -9 -x usbmuxd 2>/dev/null || true
            # Ensure /run/usbmuxd & /var/run/usbmuxd are completely removed (even if created as a directory!)
            rm -rf /var/run/usbmuxd /run/usbmuxd /var/run/usbmuxd.pid /run/usbmuxd.pid 2>/dev/null || true
            mkdir -p /run /var/lib/lockdown
            chmod 0755 /run
            chmod 0777 /var/lib/lockdown
            chmod 755 /dev/bus/usb /dev/bus/usb/* 2>/dev/null || true
            chmod 666 /dev/bus/usb/*/* 2>/dev/null || true
            export LD_LIBRARY_PATH=$likLibPath:${'$'}LD_LIBRARY_PATH
            if [ -x $likBinPath/usbmuxd ]; then
                nohup $likBinPath/usbmuxd -p -f -v >/tmp/usbmuxd.log 2>&1 &
            else
                nohup /usr/sbin/usbmuxd -p -f -v >/tmp/usbmuxd.log 2>&1 &
            fi
            for i in 1 2 3 4 5 6; do
                if [ -S /var/run/usbmuxd ]; then break; fi
                sleep 0.5
            done
            sleep 1
            if [ -S /var/run/usbmuxd ] && (pidof usbmuxd >/dev/null 2>&1 || pgrep -x usbmuxd >/dev/null 2>&1); then
                echo "✅ usbmuxd soketi hazır (/var/run/usbmuxd, PID: $(pidof usbmuxd 2>/dev/null || pgrep -x usbmuxd | tr '\n' ' '))"
                tail -n 10 /tmp/usbmuxd.log 2>/dev/null || true
            else
                echo "❌ usbmuxd başlatılamadı veya soket açılamadı. Log:"
                cat /tmp/usbmuxd.log 2>/dev/null || true
                exit 1
            fi
        """.trimIndent()
        return runInsideChroot(cmd, asUser = "root", onLine = onLine)
    }

    suspend fun stopUsbmuxd(onLine: ((String) -> Unit)? = null): CommandResult {
        return rootExecutor.runScript(
            "killall -9 usbmuxd 2>/dev/null || pkill -9 -x usbmuxd 2>/dev/null || true; echo 'usbmuxd durduruldu.'",
            asRoot = true,
            onLine = onLine
        )
    }

    suspend fun runLikTool(
        toolCommand: String,
        ensureUsbmuxd: Boolean = false,
        onLine: ((String) -> Unit)? = null
    ): CommandResult {
        val mountRes = mountChroot(null)
        if (mountRes.exitCode != 0) {
            onLine?.invoke("Chroot bağlanamadı: ${mountRes.output}")
            return mountRes
        }
        if (ensureUsbmuxd) {
            val check = rootExecutor.runScript(
                "[ -S ${RootExecutor.shellQuote("$rootfsPath/run/usbmuxd")} ] && (pidof usbmuxd >/dev/null 2>&1 || pgrep -x usbmuxd >/dev/null 2>&1) && echo YES || echo NO",
                asRoot = true
            )
            if (!check.output.contains("YES")) {
                startUsbmuxd(onLine)
            }
        }
        val wrapped = """
            chmod 666 /dev/bus/usb/*/* 2>/dev/null || true
            export PATH=$likBinPath:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
            export LD_LIBRARY_PATH=$likLibPath:${'$'}LD_LIBRARY_PATH
            export HOME=/root
            cd $likInsideChroot 2>/dev/null || cd /root
            $toolCommand
        """.trimIndent()
        return runInsideChroot(wrapped, asUser = "root", onLine = onLine)
    }

    suspend fun runInsideChroot(
        command: String,
        asUser: String = "root",
        onLine: ((String) -> Unit)? = null
    ): CommandResult {
        val chrootBin = rootExecutor.detectedChrootCmd.ifBlank { "chroot" }
        val r = RootExecutor.shellQuote(rootfsPath)
        val inner = if (asUser == "root") {
            command
        } else {
            "su -s /bin/bash $asUser -c ${RootExecutor.shellQuote(command)}"
        }
        val script = """
            $chrootBin $r /usr/bin/env -i \
                HOME=/root \
                TERM=xterm-256color \
                PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
                /bin/bash -c ${RootExecutor.shellQuote(inner)}
        """.trimIndent()
        return rootExecutor.runScript(script, asRoot = true, onLine = onLine)
    }

    /**
     * Builds a shell command to start an interactive Ubuntu ARM64 chroot session
     * through an unbuffered Python 3 PTY bridge (fallback: util-linux `script`)
     * so `isatty(0)` is true and keyboard input is delivered immediately without buffering.
     */
    fun buildInteractiveRestoreCommand(additionalFlags: List<String> = emptyList()): String {
        val flagList = mutableListOf<String>()
        if (prefs.useLikOldMenu) flagList.add("--old-menu")
        if (prefs.disableLikUsbmuxd) flagList.add("--disable-usbmuxd")
        flagList.addAll(additionalFlags)
        val extraFlags = flagList.joinToString(" ")
        val preflight =
            "export GIT_TERMINAL_PROMPT=0 GIT_HTTP_LOW_SPEED_LIMIT=1024 GIT_HTTP_LOW_SPEED_TIME=30; " +
            "git config --system http.version HTTP/1.1 2>/dev/null || true; " +
            "git config --system http.lowSpeedLimit 1024 2>/dev/null || true; " +
            "git config --system http.lowSpeedTime 30 2>/dev/null || true; " +
            "git config --system pack.threads 2 2>/dev/null || true; " +
            "git config --system --add safe.directory $likInsideChroot 2>/dev/null || true; " +
            // Fix older sudoers missing env_keep for LD_LIBRARY_PATH
            "if [ -f /etc/sudoers.d/lik ] && ! grep -q 'LD_LIBRARY_PATH' /etc/sudoers.d/lik 2>/dev/null; then " +
                "printf 'Defaults env_keep += \"LD_LIBRARY_PATH\"\\nlik ALL=(ALL:ALL) NOPASSWD: ALL\\nroot ALL=(ALL:ALL) NOPASSWD: ALL\\n' > /etc/sudoers.d/lik; " +
                "chmod 0440 /etc/sudoers.d/lik; " +
            "fi; " +
            // Clean stale tmp folders that stop restore.sh from initializing usbmuxd
            "rm -rf $likInsideChroot/tmp[0-9]* 2>/dev/null || true; " +
            // Ensure /run/usbmuxd is NOT a directory (Ubuntu 24.04 /var/run -> /run symlink bug)
            "mkdir -p /run /var/lib/lockdown /tmp/otg_picker; chmod 0755 /run; chmod 0777 /var/lib/lockdown /tmp/otg_picker; " +
            "rm -f /tmp/otg_picker/result /tmp/otg_picker/done 2>/dev/null || true; " +
            "if [ -d /run/usbmuxd ]; then rm -rf /run/usbmuxd 2>/dev/null || true; fi; " +
            "if [ -d /var/run/usbmuxd ]; then rm -rf /var/run/usbmuxd 2>/dev/null || true; fi; " +
            // Open USB & storage groups for both root and lik
            "grep -q '^aid_usb:' /etc/group || echo 'aid_usb:x:1018:root,lik' >> /etc/group; " +
            "grep -q '^aid_media_rw:' /etc/group || echo 'aid_media_rw:x:1023:root,lik' >> /etc/group; " +
            "usermod -aG aid_inet,aid_net_raw,aid_usb,aid_sdcard_rw,aid_media_rw lik 2>/dev/null || true; " +
            // Install native Android file-picker shim at /usr/local/bin/zenity so restore.sh opens the Android file manager
            "echo '$ZENITY_SHIM_B64' | base64 -d > /usr/local/bin/zenity && chmod 755 /usr/local/bin/zenity; " +
            "chmod 755 /dev/bus/usb /dev/bus/usb/* 2>/dev/null || true; " +
            "chmod 666 /dev/bus/usb/*/* 2>/dev/null || true; " +
            // Brief USB diagnostic banner
            "APPLE_USB=\$(grep -l '05ac' /sys/bus/usb/devices/*/idVendor 2>/dev/null | wc -l | tr -d ' '); " +
            "USB_NODES=\$(ls /dev/bus/usb/*/* 2>/dev/null | wc -l | tr -d ' '); " +
            "echo \"[OTG Toolkit] USB dugum: \$USB_NODES | Apple (05ac): \$APPLE_USB\"; " +
            "if [ -f /etc/otgtoolkit_deps_ok ] && [ ! -s $likInsideChroot/saved/firstrun ]; then " +
                "mkdir -p $likInsideChroot/saved && " +
                "grep -m1 '^PRETTY_NAME=' /etc/os-release 2>/dev/null | cut -d'\"' -f2 > $likInsideChroot/saved/firstrun && " +
                "chown -R lik:lik $likInsideChroot/saved 2>/dev/null || true; " +
            "fi; " +
            "if [ ! -f $likInsideChroot/resources/ssh_config ]; then " +
                "mkdir -p $likInsideChroot/resources && " +
                "printf 'Host *\\n    AddKeysToAgent yes\\n    IdentitiesOnly yes\\n    StrictHostKeyChecking no\\n    UserKnownHostsFile /dev/null\\n    HostKeyAlgorithms +ssh-rsa\\n    LogLevel ERROR\\n' > $likInsideChroot/resources/ssh_config && " +
                "chown lik:lik $likInsideChroot/resources/ssh_config 2>/dev/null || true; " +
            "fi; " +
            "if ! command -v ping >/dev/null 2>&1; then " +
                "echo '[OTG Toolkit] iputils-ping kuruluyor...'; " +
                "DEBIAN_FRONTEND=noninteractive apt-get update -y && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends iputils-ping; " +
            "fi; " +
            "if command -v ping >/dev/null 2>&1; then chmod u+s \"$(command -v ping)\" 2>/dev/null || true; fi; " +
            "EXTRA='$extraFlags'; " +
            // Pre-start clean root usbmuxd and wait for UNIX socket + USB enumeration (avoids restore.sh race condition)
            "killall -9 usbmuxd 2>/dev/null || pkill -9 -x usbmuxd 2>/dev/null || true; " +
            "rm -rf /var/run/usbmuxd /run/usbmuxd /var/run/usbmuxd.pid /run/usbmuxd.pid 2>/dev/null || true; " +
            "if [ -x $likBinPath/usbmuxd ]; then nohup $likBinPath/usbmuxd -p -f -v >/tmp/usbmuxd.log 2>&1 & " +
            "else nohup /usr/sbin/usbmuxd -p -f -v >/tmp/usbmuxd.log 2>&1 & fi; " +
            "for i in 1 2 3 4 5 6; do if [ -S /var/run/usbmuxd ]; then break; fi; sleep 0.5; done; " +
            "sleep 1.2; " +
            "if [ -S /var/run/usbmuxd ]; then " +
                "echo '[OTG Toolkit] usbmuxd soketi aktif (/var/run/usbmuxd).'; " +
                "case \" \$EXTRA \" in *' --disable-usbmuxd '*) ;; *) EXTRA=\"\$EXTRA --disable-usbmuxd\" ;; esac; " +
            "else " +
                "echo '[OTG Toolkit] UYARI: usbmuxd soketi acilamadi:'; tail -n 6 /tmp/usbmuxd.log 2>/dev/null || true; " +
            "fi; " +
            "if ! su -s /bin/bash lik -c 'ping -c1 -w2 208.67.222.222 >/dev/null 2>&1'; then " +
                "echo '[OTG Toolkit] ICMP ping engelli gorunuyor; --no-internet-check ile baslatiliyor.'; " +
                "EXTRA=\"\$EXTRA --no-internet-check\"; " +
            "fi; " +
            "if id -u lik >/dev/null 2>&1; then " +
                "su -s /bin/bash lik -c \"export LD_LIBRARY_PATH=$likLibPath GIT_TERMINAL_PROMPT=0 GIT_HTTP_LOW_SPEED_LIMIT=1024 GIT_HTTP_LOW_SPEED_TIME=30; cd $likInsideChroot && ./restore.sh \$EXTRA\"; " +
            "else " +
                "cd $likInsideChroot && ./restore.sh --run-as-root \$EXTRA; " +
            "fi"

        return buildInteractiveChrootWrapper(preflight)
    }

    fun buildInteractiveChrootShellCommand(): String {
        val shellCmd = "cd $likInsideChroot 2>/dev/null || cd /root; exec /bin/bash -l"
        return buildInteractiveChrootWrapper(shellCmd)
    }

    fun buildInteractiveToolCommand(toolCommand: String, ensureUsbmuxd: Boolean = false): String {
        val muxPrefix = if (ensureUsbmuxd) {
            "chmod 755 /dev/bus/usb /dev/bus/usb/* 2>/dev/null || true; " +
            "chmod 666 /dev/bus/usb/*/* 2>/dev/null || true; " +
            "mkdir -p /run /var/lib/lockdown; chmod 0777 /var/lib/lockdown; " +
            "if [ -d /run/usbmuxd ] || [ -d /var/run/usbmuxd ]; then rm -rf /run/usbmuxd /var/run/usbmuxd 2>/dev/null || true; fi; " +
            "if [ ! -S /var/run/usbmuxd ] || (! pidof usbmuxd >/dev/null 2>&1 && ! pgrep -x usbmuxd >/dev/null 2>&1); then " +
                "killall -9 usbmuxd 2>/dev/null || pkill -9 -x usbmuxd 2>/dev/null || true; " +
                "rm -rf /var/run/usbmuxd /run/usbmuxd /var/run/usbmuxd.pid /run/usbmuxd.pid 2>/dev/null || true; " +
                "if [ -x $likBinPath/usbmuxd ]; then nohup $likBinPath/usbmuxd -p -f -v >/tmp/usbmuxd.log 2>&1 & " +
                "else nohup /usr/sbin/usbmuxd -p -f -v >/tmp/usbmuxd.log 2>&1 & fi; " +
                "for i in 1 2 3 4 5 6; do if [ -S /var/run/usbmuxd ]; then break; fi; sleep 0.5; done; " +
                "sleep 1; " +
            "fi; "
        } else {
            "chmod 666 /dev/bus/usb/*/* 2>/dev/null || true; "
        }
        return buildInteractiveChrootWrapper("$muxPrefix$toolCommand")
    }

    private fun buildInteractiveChrootWrapper(innerCmd: String): String {
        val chrootBin = rootExecutor.detectedChrootCmd.ifBlank { "chroot" }
        val r = RootExecutor.shellQuote(rootfsPath)
        // Base64-encoded unbuffered Python 3 PTY bridge (zero newlines / zero nested quote hazards in mksh/su)
        val pyRunnerB64 =
            "aW1wb3J0IGVycm5vLGZjbnRsLG9zLHB0eSxzZWxlY3Qsc3RydWN0LHN5cyx0ZXJtaW9zCmNtZD1zeXMuYXJndlsxXQptLHM9cHR5Lm9wZW5wdHkoKQp0cnk6IGZjbnRsLmlvY3RsKHMsdGVybWlvcy5USU9DU1dJTlNaLHN0cnVjdC5wYWNrKCdISEhIJywzMiw5MCwwLDApKQpleGNlcHQgRXhjZXB0aW9uOiBwYXNzCnBpZD1vcy5mb3JrKCkKaWYgcGlkPT0wOgogb3Muc2V0c2lkKCkKIHRyeTogZmNudGwuaW9jdGwocyx0ZXJtaW9zLlRJT0NTQ1RUWSwwKQogZXhjZXB0IEV4Y2VwdGlvbjogcGFzcwogb3MuZHVwMihzLDApOyBvcy5kdXAyKHMsMSk7IG9zLmR1cDIocywyKTsgb3MuY2xvc2UobSkKIGlmIHM+Mjogb3MuY2xvc2UocykKIG9zLmV4ZWN2KCcvYmluL2Jhc2gnLFsnL2Jpbi9iYXNoJywnLWMnLGNtZF0pCm9zLmNsb3NlKHMpOyBvcGVuX2luPVRydWUKd2hpbGUgVHJ1ZToKIHJsaXN0PVttXSsoWzBdIGlmIG9wZW5faW4gZWxzZSBbXSkKIHRyeTogcmZkcyxfLF89c2VsZWN0LnNlbGVjdChybGlzdCxbXSxbXSwwLjIpCiBleGNlcHQgSW50ZXJydXB0ZWRFcnJvcjogY29udGludWUKIGlmIDAgaW4gcmZkczoKICB0cnk6CiAgIGQ9b3MucmVhZCgwLDEwMjQpCiAgIGlmIG5vdCBkOiBvcGVuX2luPUZhbHNlCiAgIGVsc2U6IG9zLndyaXRlKG0sZCkKICBleGNlcHQgT1NFcnJvcjogb3Blbl9pbj1GYWxzZQogaWYgbSBpbiByZmRzOgogIHRyeToKICAgbz1vcy5yZWFkKG0sNDA5NikKICAgaWYgbm90IG86IGJyZWFrCiAgIG9zLndyaXRlKDEsbykKICBleGNlcHQgT1NFcnJvcjogYnJlYWsKIHdwLHN0PW9zLndhaXRwaWQocGlkLG9zLldOT0hBTkcpCiBpZiB3cD09cGlkOgogIHdoaWxlIFRydWU6CiAgIHJmLF8sXz1zZWxlY3Quc2VsZWN0KFttXSxbXSxbXSwwLjA1KQogICBpZiBtIG5vdCBpbiByZjogYnJlYWsKICAgdHJ5OgogICAgbz1vcy5yZWFkKG0sNDA5NikKICAgIGlmIG5vdCBvOiBicmVhawogICAgb3Mud3JpdGUoMSxvKQogICBleGNlcHQgT1NFcnJvcjogYnJlYWsKICBzeXMuZXhpdChvcy53YWl0c3RhdHVzX3RvX2V4aXRjb2RlKHN0KSBpZiBoYXNhdHRyKG9zLCd3YWl0c3RhdHVzX3RvX2V4aXRjb2RlJykgZWxzZSAoc3Q+PjgpKQo="
        val pyOneLiner = "import base64;exec(base64.b64decode('$pyRunnerB64'))"

        val launcher =
            "if command -v python3 >/dev/null 2>&1; then " +
                "python3 -u -c ${RootExecutor.shellQuote(pyOneLiner)} ${RootExecutor.shellQuote(innerCmd)}; " +
            "else " +
                "/usr/bin/script -qefc ${RootExecutor.shellQuote(innerCmd)} /dev/null; " +
            "fi"

        return buildMountInlinePrefix() +
            "$chrootBin $r /usr/bin/env -i " +
            "HOME=/root USER=root TERM=xterm-256color " +
            "PATH=$likBinPath:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin " +
            "LD_LIBRARY_PATH=$likLibPath " +
            "/bin/bash -c ${RootExecutor.shellQuote(launcher)}"
    }

    private fun buildMountInlinePrefix(): String {
        val r = RootExecutor.shellQuote(rootfsPath)
        return "mkdir -p $r/proc $r/sys $r/dev $r/dev/pts $r/dev/bus/usb $r/mnt/sdcard $r/run $r/var/lib/lockdown; " +
            "if [ -d $r/run/usbmuxd ]; then rm -rf $r/run/usbmuxd 2>/dev/null || true; fi; " +
            "if [ -d $r/var/run/usbmuxd ]; then rm -rf $r/var/run/usbmuxd 2>/dev/null || true; fi; " +
            "grep -q 'ubuntu-arm64/proc ' /proc/mounts 2>/dev/null || mount -t proc proc $r/proc 2>/dev/null || true; " +
            "grep -q 'ubuntu-arm64/sys ' /proc/mounts 2>/dev/null || mount -t sysfs sysfs $r/sys 2>/dev/null || true; " +
            "grep -q 'ubuntu-arm64/dev ' /proc/mounts 2>/dev/null || mount --bind /dev $r/dev 2>/dev/null || true; " +
            "grep -q 'ubuntu-arm64/dev/pts ' /proc/mounts 2>/dev/null || (mount --bind /dev/pts $r/dev/pts 2>/dev/null || mount -t devpts devpts $r/dev/pts 2>/dev/null || true); " +
            "if [ -d /dev/bus/usb ]; then " +
                "(grep -q 'ubuntu-arm64/dev/bus/usb ' /proc/mounts 2>/dev/null || mount --bind /dev/bus/usb $r/dev/bus/usb 2>/dev/null || true); " +
                "chmod 755 /dev/bus/usb /dev/bus/usb/* 2>/dev/null || true; " +
                "chmod 666 /dev/bus/usb/*/* 2>/dev/null || true; " +
            "fi; " +
            "if [ -d /sdcard ]; then grep -q 'ubuntu-arm64/mnt/sdcard ' /proc/mounts 2>/dev/null || mount --bind /sdcard $r/mnt/sdcard 2>/dev/null || true; fi; "
    }

    private fun copyAssetToCache(assetName: String): File {
        val outFile = File(context.cacheDir, assetName)
        context.assets.open(assetName).use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output, bufferSize = 65536)
            }
        }
        return outFile
    }

    /**
     * Resolves a picked Android document URI to a path readable inside the Ubuntu chroot.
     * For files under primary external storage (/sdcard), returns `/mnt/sdcard/...` immediately
     * (zero-copy, even for multi-GB IPSW files). Otherwise streams to `<rootfs>/tmp/otg_picked/`.
     */
    suspend fun resolveOrStageUriForChroot(
        uri: android.net.Uri,
        onStatus: ((String) -> Unit)? = null
    ): String = withContext(Dispatchers.IO) {
        // 1. Try instant zero-copy mapping via DocumentsContract -> /mnt/sdcard/...
        val mapped = tryMapUriToChrootPath(uri)
        if (mapped != null) {
            val hostPath = mapped.replaceFirst("/mnt/sdcard/", "/sdcard/")
            val existsRes = rootExecutor.runScript(
                "[ -s ${RootExecutor.shellQuote(hostPath)} ] && echo OK || echo NO",
                asRoot = true
            )
            if (existsRes.output.contains("OK")) {
                onStatus?.invoke("Doğrudan yol bulundu: $mapped")
                return@withContext mapped
            }
        }

        // 2. Fallback: stream file into chroot /tmp/otg_picked/<filename>
        val displayName = queryDisplayName(uri) ?: "selected.ipsw"
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val pickedDir = File(rootfsDir, "tmp/otg_picked")
        if (!pickedDir.exists()) pickedDir.mkdirs()
        val dest = File(pickedDir, safeName)

        val totalSize = queryFileSize(uri)
        onStatus?.invoke("Chroot içine kopyalanıyor: $safeName ...")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                val buf = ByteArray(65536)
                var copied = 0L
                var lastPct = -1
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    output.write(buf, 0, read)
                    copied += read
                    if (totalSize > 0) {
                        val pct = ((copied * 100) / totalSize).toInt()
                        if (pct >= lastPct + 20) {
                            lastPct = pct
                            onStatus?.invoke("Kopyalama: %$pct")
                        }
                    }
                }
            }
        } ?: throw IllegalStateException("Dosya okunamadı.")

        val chrootPath = "/tmp/otg_picked/$safeName"
        rootExecutor.runScript(
            "chmod 777 ${RootExecutor.shellQuote(pickedDir.absolutePath)} && chmod 644 ${RootExecutor.shellQuote(dest.absolutePath)}",
            asRoot = true
        )
        chrootPath
    }

    suspend fun writeZenityPickResult(chrootPath: String?) = withContext(Dispatchers.IO) {
        val pickerDir = File(rootfsDir, "tmp/otg_picker").apply { mkdirs() }
        val resultFile = File(pickerDir, "result")
        val doneFile = File(pickerDir, "done")
        val script = if (!chrootPath.isNullOrBlank()) {
            "mkdir -p ${RootExecutor.shellQuote(pickerDir.absolutePath)} && " +
                "chmod 0777 ${RootExecutor.shellQuote(pickerDir.absolutePath)} && " +
                "printf '%s\\n' ${RootExecutor.shellQuote(chrootPath)} > ${RootExecutor.shellQuote(resultFile.absolutePath)} && " +
                "chmod 0666 ${RootExecutor.shellQuote(resultFile.absolutePath)} && " +
                "touch ${RootExecutor.shellQuote(doneFile.absolutePath)} && " +
                "chmod 0666 ${RootExecutor.shellQuote(doneFile.absolutePath)}"
        } else {
            "mkdir -p ${RootExecutor.shellQuote(pickerDir.absolutePath)} && " +
                "chmod 0777 ${RootExecutor.shellQuote(pickerDir.absolutePath)} && " +
                "rm -f ${RootExecutor.shellQuote(resultFile.absolutePath)} && " +
                "touch ${RootExecutor.shellQuote(doneFile.absolutePath)} && " +
                "chmod 0666 ${RootExecutor.shellQuote(doneFile.absolutePath)}"
        }
        rootExecutor.runScript(script, asRoot = true)
    }

    private fun tryMapUriToChrootPath(uri: android.net.Uri): String? {
        return try {
            if (uri.scheme == "file") {
                val p = uri.path ?: return null
                return mapHostPathToChroot(p)
            }
            if (android.provider.DocumentsContract.isDocumentUri(context, uri)) {
                val docId = android.provider.DocumentsContract.getDocumentId(uri)
                resolveChrootPathFromDocId(uri.authority.orEmpty(), docId)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryDisplayName(uri: android.net.Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryFileSize(uri: android.net.Uri): Long {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.SIZE),
                null, null, null
            )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    companion object {
        const val PICK_FILE_MARKER = "__OTG_PICK_FILE__:"

        private const val ZENITY_SHIM_B64 =
            "IyEvYmluL2Jhc2gKVElUTEU9J0Rvc3lhIFNlYycKSVNfUElDSz0wCmZvciBhcmcgaW4gIiRAIjsgZG8KICBjYXNlICIkYXJnIiBpbgogICAgLS1maWxlLXNlbGVjdGlvbikgSVNfUElDSz0xIDs7CiAgICAtLXRpdGxlPSopIFRJVExFPSIke2FyZyMtLXRpdGxlPX0iIDs7CiAgZXNhYwpkb25lCmlmIFsgIiRJU19QSUNLIiAhPSAiMSIgXTsgdGhlbiBleGl0IDE7IGZpCm1rZGlyIC1wIC90bXAvb3RnX3BpY2tlciAmJiBjaG1vZCAwNzc3IC90bXAvb3RnX3BpY2tlcgpybSAtZiAvdG1wL290Z19waWNrZXIvcmVzdWx0IC90bXAvb3RnX3BpY2tlci9kb25lCnByaW50ZiAnXG5fX09UR19QSUNLX0ZJTEVfXzolc1xuJyAiJFRJVExFIiA+IC9kZXYvdHR5IDI+L2Rldi9udWxsIHx8IHByaW50ZiAnXG5fX09UR19QSUNLX0ZJTEVfXzolc1xuJyAiJFRJVExFIiA+JjIKZm9yIGkgaW4gJChzZXEgMSA2MDApOyBkbwogIGlmIFsgLWYgL3RtcC9vdGdfcGlja2VyL2RvbmUgXTsgdGhlbiBicmVhazsgZmkKICBzbGVlcCAwLjI1CmRvbmUKaWYgWyAtcyAvdG1wL290Z19waWNrZXIvcmVzdWx0IF07IHRoZW4KICBjYXQgL3RtcC9vdGdfcGlja2VyL3Jlc3VsdAogIHJtIC1mIC90bXAvb3RnX3BpY2tlci9yZXN1bHQgL3RtcC9vdGdfcGlja2VyL2RvbmUKICBleGl0IDAKZmkKcm0gLWYgL3RtcC9vdGdfcGlja2VyL3Jlc3VsdCAvdG1wL290Z19waWNrZXIvZG9uZQpleGl0IDEK"

        fun resolveChrootPathFromDocId(authority: String, docId: String): String? {
            if (authority == "com.android.externalstorage.documents") {
                val parts = docId.split(":", limit = 2)
                if (parts.size == 2 && parts[0].equals("primary", ignoreCase = true)) {
                    val rel = parts[1].trimStart('/')
                    return if (rel.isNotEmpty()) "/mnt/sdcard/$rel" else "/mnt/sdcard"
                }
            }
            if (authority == "com.android.providers.downloads.documents" && docId.startsWith("raw:")) {
                return mapHostPathToChroot(docId.removePrefix("raw:"))
            }
            return null
        }

        fun mapHostPathToChroot(hostPath: String): String? {
            val prefixes = listOf("/storage/emulated/0/", "/sdcard/")
            for (prefix in prefixes) {
                if (hostPath.startsWith(prefix)) {
                    return "/mnt/sdcard/" + hostPath.removePrefix(prefix)
                }
            }
            return null
        }
    }
}
