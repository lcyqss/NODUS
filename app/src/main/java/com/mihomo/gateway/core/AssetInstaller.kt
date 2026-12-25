package com.mihomo.gateway.core

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest

interface CoreInstaller {
    /** 首次或版本变化时把 assets 中的内核/脚本/模板解压到 /data/adb/mihomo。 */
    suspend fun ensure(force: Boolean = false): Result<String>

    suspend fun currentVersion(): String

    suspend fun previousVersion(): String

    suspend fun rollbackToPrevious(): Result<String>

    suspend fun installBinary(source: File): Result<String>
}

class AssetInstaller(
    private val context: Context,
    private val shell: ShellExecutor,
    private val base: String = AppConfig.BASE_DIR
) : CoreInstaller {

    private val installMutex = Mutex()

    override suspend fun ensure(force: Boolean): Result<String> = installMutex.withLock {
        ensureLocked(force)
    }

    private suspend fun ensureLocked(force: Boolean): Result<String> {
        val pkg = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val version = pkg?.versionName ?: "0"
        val versionCode = when {
            pkg == null -> 0L
            android.os.Build.VERSION.SDK_INT >= 28 -> pkg.longVersionCode
            else -> pkg.versionCode.toLong()
        }
        // 脚本/资源标记包含 versionCode 与脚本内容指纹：同版本重打包或测试构建也会同步更新脚本，
        // 避免改了脚本但安装新 APK 后设备仍在跑旧脚本。
        val assetKey = "$version-$versionCode-${assetFingerprint()}"

        val probe = shell.run(
            "cat $base/.app_version 2>/dev/null; echo '@@'; " +
                "test -x $base/mihomo && echo ok 2>/dev/null; echo '@@'; " +
                "cat $base/.geo_version 2>/dev/null; echo '@@'; " +
                "test -s $base/GeoIP.dat && test -s $base/GeoSite.dat && echo geo 2>/dev/null",
            10_000
        ).stdout
        val probeParts = probe.split("@@")
        val marker = probeParts.getOrNull(0)?.trim().orEmpty()
        val binaryOk = probeParts.getOrNull(1)?.trim() == "ok"
        val geoOk = probeParts.getOrNull(3)?.trim() == "geo"
        if (!force && marker == assetKey && geoOk && binaryOk) {
            return Result.success("核心已是 $version")
        }

        val cache = File(context.cacheDir, "install")
        cache.deleteRecursively()
        cache.mkdirs()

        runCatching {
            copyAsset("mihomo", File(cache, "mihomo"))
            copyAssetDir("scripts", File(cache, "scripts"))
            copyAsset("ipv6/v6ra", File(cache, "v6ra"))
            copyAsset("ipv6/v6dhcp", File(cache, "v6dhcp"))
            copyAsset("ipv6/v6dns", File(cache, "v6dns"))
            copyAsset("config.template.yaml", File(cache, "config.template.yaml"))
            copyAsset("gateway.conf", File(cache, "gateway.conf"))
            copyAsset("GeoSite.dat", File(cache, "GeoSite.dat"))
            copyAsset("GeoIP.dat", File(cache, "GeoIP.dat"))
        }.onFailure {
            cache.deleteRecursively()
            return Result.failure(it)
        }

        val c = cache.absolutePath
        val forceCore = if (force) "1" else "0"
        val command = """
            mkdir -p $base
            cp -f $c/mihomo $base/mihomo.new
            chmod 755 $base/mihomo.new
            NEW_VER=$($base/mihomo.new -v 2>/dev/null | head -n1 | cut -d' ' -f3)
            [ -n "${'$'}NEW_VER" ] || { rm -f $base/mihomo.new; echo "bad core"; exit 1; }
            if [ -f $base/config.yaml ]; then
              $base/mihomo.new -t -d $base -f $base/config.yaml >/dev/null 2>&1 || {
                rm -f $base/mihomo.new
                echo "bad config"
                exit 1
              }
            fi
            SKIP_CORE=0
            if [ "$forceCore" != "1" ] && [ -x $base/mihomo ]; then
              CUR_VER=$($base/mihomo -v 2>/dev/null | head -n1 | cut -d' ' -f3)
              [ -n "${'$'}CUR_VER" ] && SKIP_CORE=1
            fi
            if [ "${'$'}SKIP_CORE" = "0" ] && [ -x $base/mihomo ]; then
              CUR_VER=$($base/mihomo -v 2>/dev/null | head -n1 | cut -d' ' -f3)
              if [ -n "${'$'}CUR_VER" ] && [ "${'$'}CUR_VER" != "${'$'}NEW_VER" ]; then
                cp -f $base/mihomo $base/mihomo.prev
                echo "${'$'}CUR_VER" > $base/.core_prev_version
              fi
              cp -f $base/mihomo $base/mihomo.bak
            fi
            if [ "${'$'}SKIP_CORE" = "1" ]; then
              rm -f $base/mihomo.new
            else
              mv -f $base/mihomo.new $base/mihomo
            fi
            cp -f $c/scripts/*.sh $base/
            cp -f $c/v6ra $base/v6ra.new
            chmod 755 $base/v6ra.new
            mv -f $base/v6ra.new $base/v6ra
            cp -f $c/v6dhcp $base/v6dhcp.new
            chmod 755 $base/v6dhcp.new
            mv -f $base/v6dhcp.new $base/v6dhcp
            cp -f $c/v6dns $base/v6dns.new
            chmod 755 $base/v6dns.new
            mv -f $base/v6dns.new $base/v6dns
            chmod 755 $base/mihomo $base/*.sh $base/v6ra $base/v6dhcp $base/v6dns
            [ -f $base/config.yaml ] || cp -f $c/config.template.yaml $base/config.yaml
            [ -f $base/gateway.conf ] || cp -f $c/gateway.conf $base/gateway.conf
            [ -s $c/GeoIP.dat ] || { echo "bad geoip"; exit 1; }
            [ -s $c/GeoSite.dat ] || { echo "bad geosite"; exit 1; }
            KEEP_GEO=0
            if [ "$forceCore" != "1" ] && [ -s $base/GeoIP.dat ] && [ -s $base/GeoSite.dat ]; then
              KEEP_GEO=1
            fi
            if [ "${'$'}KEEP_GEO" = "0" ]; then
              [ -f $base/GeoIP.dat ] && cp -f $base/GeoIP.dat $base/GeoIP.dat.bak
              [ -f $base/GeoSite.dat ] && cp -f $base/GeoSite.dat $base/GeoSite.dat.bak
              cp -f $c/GeoIP.dat $base/GeoIP.dat.new && mv -f $base/GeoIP.dat.new $base/GeoIP.dat
              cp -f $c/GeoSite.dat $base/GeoSite.dat.new && mv -f $base/GeoSite.dat.new $base/GeoSite.dat
              chmod 644 $base/GeoIP.dat $base/GeoSite.dat
              echo "$version" > $base/.geo_version
            else
              case "$(cat $base/.geo_version 2>/dev/null)" in
                manual*) ;;
                *) echo "$version" > $base/.geo_version ;;
              esac
            fi
            if [ "${'$'}SKIP_CORE" = "1" ]; then
              $base/mihomo -v 2>/dev/null | head -n1 | cut -d' ' -f3 > $base/.core_version
            else
              echo "${'$'}NEW_VER" > $base/.core_version
            fi
            echo "$assetKey" > $base/.app_version
            echo installed
        """.trimIndent()

        val result = shell.run(command, 120_000)
        cache.deleteRecursively()

        return if (result.code == 0) Result.success(result.stdout.trim())
        else Result.failure(IllegalStateException(result.stdout.take(300)))
    }

    private fun assetFingerprint(): String {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            val names = context.assets.list("scripts").orEmpty().sorted()
            names.forEach { name ->
                digest.update(name.toByteArray(Charsets.UTF_8))
                context.assets.open("scripts/$name").use { input ->
                    val buffer = ByteArray(4096)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                    }
                }
            }
            digest.digest().take(4).joinToString("") { "%02x".format(it) }
        }.getOrDefault("noscript")
    }

    override suspend fun currentVersion(): String = readVersion("$base/mihomo")

    override suspend fun previousVersion(): String {
        val marked = shell.run("cat $base/.core_prev_version 2>/dev/null").stdout.trim()
        if (marked.isNotBlank()) return marked
        val exists = shell.run("test -x $base/mihomo.prev && echo ok 2>/dev/null").stdout.trim()
        if (exists != "ok") return ""
        return readVersion("$base/mihomo.prev")
    }

    override suspend fun rollbackToPrevious(): Result<String> = installMutex.withLock {
        val exists = shell.run("test -x $base/mihomo.prev && echo ok 2>/dev/null").stdout.trim()
        if (exists != "ok") {
            return@withLock Result.failure(IllegalStateException("没有可回退的内核"))
        }
        val command = """
            PREV_VER=$($base/mihomo.prev -v 2>/dev/null | head -n1 | cut -d' ' -f3)
            [ -n "${'$'}PREV_VER" ] || { echo "bad previous core"; exit 1; }
            if [ -f $base/config.yaml ]; then
              $base/mihomo.prev -t -d $base -f $base/config.yaml >/dev/null 2>&1 || {
                echo "bad config"
                exit 1
              }
            fi
            [ -x $base/mihomo ] && cp -f $base/mihomo $base/mihomo.failed
            cp -f $base/mihomo.prev $base/mihomo.new
            chmod 755 $base/mihomo.new
            mv -f $base/mihomo.new $base/mihomo
            echo "${'$'}PREV_VER" > $base/.core_version
            rm -f $base/.core_prev_version
            rm -f $base/mihomo.prev
            echo "${'$'}PREV_VER"
        """.trimIndent()
        val result = shell.run(command, 120_000)
        if (result.code == 0) Result.success(result.stdout.trim())
        else Result.failure(IllegalStateException(result.stdout.take(300)))
    }

    override suspend fun installBinary(source: File): Result<String> = installMutex.withLock {
        val command = """
            cp -f ${source.absolutePath} $base/mihomo.new
            chmod 755 $base/mihomo.new
            NEW_VER=$($base/mihomo.new -v 2>/dev/null | head -n1 | cut -d' ' -f3)
            [ -n "${'$'}NEW_VER" ] || { rm -f $base/mihomo.new; echo "bad core"; exit 1; }
            if [ -f $base/config.yaml ]; then
              $base/mihomo.new -t -d $base -f $base/config.yaml >/dev/null 2>&1 || {
                rm -f $base/mihomo.new
                echo "bad config"
                exit 1
              }
            fi
            if [ -x $base/mihomo ]; then
              CUR_VER=$($base/mihomo -v 2>/dev/null | head -n1 | cut -d' ' -f3)
              if [ -n "${'$'}CUR_VER" ] && [ "${'$'}CUR_VER" != "${'$'}NEW_VER" ]; then
                cp -f $base/mihomo $base/mihomo.prev
                echo "${'$'}CUR_VER" > $base/.core_prev_version
              fi
              cp -f $base/mihomo $base/mihomo.bak
            fi
            mv -f $base/mihomo.new $base/mihomo
            echo "${'$'}NEW_VER" > $base/.core_version
            echo "${'$'}NEW_VER"
        """.trimIndent()
        val result = shell.run(command, 120_000)
        if (result.code == 0) Result.success(result.stdout.trim())
        else Result.failure(IllegalStateException(result.stdout.take(300)))
    }

    private suspend fun readVersion(binary: String): String =
        shell.run("$binary -v 2>/dev/null | head -n1 | cut -d' ' -f3", 10_000)
            .stdout.trim()

    private fun copyAsset(name: String, out: File) {
        out.parentFile?.mkdirs()
        context.assets.open(name).use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
    }

    private fun copyAssetDir(path: String, outDir: File) {
        outDir.mkdirs()
        val children = context.assets.list(path) ?: emptyArray()
        for (child in children) {
            val childPath = "$path/$child"
            val childOut = File(outDir, child)
            val nested = context.assets.list(childPath) ?: emptyArray()
            if (nested.isNotEmpty()) {
                copyAssetDir(childPath, childOut)
            } else {
                copyAsset(childPath, childOut)
            }
        }
    }
}
