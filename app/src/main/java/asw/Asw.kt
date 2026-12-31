package io.github.asw

import android.content.Context
import android.system.Os
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.XZInputStream
import java.io.*
import java.net.URL
import java.security.*
import java.util.zip.GZIPInputStream

private const val PROOT = "https://raw.githubusercontent.com/green-green-avk/build-proot-android/master/packages/proot-android-aarch64.tar.gz"
private const val DEBIAN = "https://github.com/termux/proot-distro/releases/download/v4.26.0/debian-trixie-aarch64-pd-v4.26.0.tar.xz"
private const val DEBIAN_SHA = "cda75346f2c9e09e8a802665745b5a7e2bd6d8584dbf1c86c8c57ef54c4e2d3c"
private const val LAUNCH = """
if [ -e /dev/kgsl-3d0 ]; then export MESA_LOADER_DRIVER_OVERRIDE=zink TU_DEBUG=noconform MESA_VK_WSI_DEBUG=sw
elif [ -S /tmp/.virgl_test ]; then export GALLIUM_DRIVER=virpipe VTEST_SOCKET_NAME=/tmp/.virgl_test; fi
case "$1" in
 desktop) wine explorer /desktop=ASW,1280x720;;
 *.[mM][sS][iI]) wine explorer /desktop=ASW,1280x720 msiexec /i "$(winepath -w "$1")";;
 *) wine explorer /desktop=ASW,1280x720 start /wait /unix "$1";;
esac
"""

class Asw(private val c: Context) {
    private companion object { var x: Process? = null; var virgl: Process? = null }
    val fs = File(c.filesDir, "rootfs")
    val drive = File(fs, "root/.wine/drive_c")
    val ready get() = File(fs, "root/.asw-ready").exists() && File(fs, "usr/bin/Xtigervnc").exists()
    val gpu = if (File("/dev/kgsl-3d0").exists()) "Adreno (Turnip)" else "Mali / diğer (VirGL)"
    private val log = File(c.filesDir, "asw.log")
    private val prefs = c.getSharedPreferences("asw", 0)

    private fun ProcessBuilder.logged() = redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log))

    private fun guest(vararg args: String): Process {
        val cmd = listOf("${c.filesDir}/root/bin/proot", "-0", "--link2symlink", "-r", fs.path,
            "-b", "/dev", "-b", "/proc", "-b", "/sys", "-b", "$fs/tmp:/dev/shm", "-w", "/root",
            "/usr/bin/env", "-i", "HOME=/root", "LANG=C.UTF-8", "DISPLAY=:0",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin") + args
        return ProcessBuilder(cmd).apply {
            environment()["PROOT_LOADER"] = "${c.filesDir}/root/libexec/proot/loader"
            environment()["PROOT_TMP_DIR"] = c.cacheDir.path
        }.logged().start()
    }

    private fun fetch(url: String, sha: String? = null): File {
        val f = File(c.cacheDir, url.substringAfterLast('/'))
        val md = MessageDigest.getInstance("SHA-256")
        DigestInputStream(URL(url).openStream(), md).use { i -> f.outputStream().use { i.copyTo(it) } }
        if (sha != null) check(md.digest().joinToString("") { "%02x".format(it) } == sha) { "Bozuk indirme: ${f.name}" }
        return f
    }

    private fun untar(input: InputStream, dest: File, strip: Int) = TarArchiveInputStream(input).use { tar ->
        fun path(n: String) = n.removePrefix("./").split('/').filter { it.isNotEmpty() }.drop(strip)
        generateSequence { tar.nextEntry }.forEach { e ->
            val p = path(e.name)
            if (p.isEmpty() || ".." in p) return@forEach
            val f = File(dest, p.joinToString("/"))
            if (e.isDirectory) { f.mkdirs(); return@forEach }
            f.parentFile?.mkdirs(); f.delete()
            when {
                e.isSymbolicLink -> Os.symlink(e.linkName, f.path)
                e.isLink -> { File(dest, path(e.linkName).joinToString("/")).copyTo(f, true); Os.chmod(f.path, 493) }
                e.isFile -> { f.outputStream().use { tar.copyTo(it) }; Os.chmod(f.path, (e.mode and 511) or 384) }
            }
        }
    }

    /** Yarım kalmış kurulumdan kalan süreçler dpkg kilidini tutar. */
    private fun killLeftovers() = File("/proc").list().orEmpty().mapNotNull { it.toIntOrNull() }
        .filter { it != android.os.Process.myPid() && runCatching { Os.stat("/proc/$it").st_uid }.getOrNull() == android.os.Process.myUid() }
        .forEach { android.os.Process.killProcess(it) }

    fun install(step: (String) -> Unit) {
        killLeftovers()
        step("proot hazırlanıyor")
        untar(GZIPInputStream(fetch(PROOT).inputStream()), c.filesDir, 0)
        if (!File(fs, ".extracted").exists()) {
            step("Debian indiriliyor ve açılıyor")
            val tar = fetch(DEBIAN, DEBIAN_SHA)
            untar(XZInputStream(tar.inputStream().buffered()), fs, 1)
            File(fs, ".extracted").createNewFile(); tar.delete()
        }
        File(fs, "tmp").mkdirs()
        File(fs, "etc/resolv.conf").apply { delete(); writeText("nameserver 1.1.1.1\n") }
        c.assets.open("setup.sh").use { i -> File(fs, "root/setup.sh").outputStream().use { i.copyTo(it) } }
        step("Wine 11 ve GPU sürücüsü kuruluyor (uzun sürebilir)")
        check(guest("/bin/bash", "/root/setup.sh").waitFor() == 0) { log.readText().takeLast(600) }
    }

    fun display() {
        if (x?.isAlive != true) {
            val sock = File(fs, "tmp/.asw-vnc")
            listOf(sock, File(fs, "tmp/.X0-lock"), File(fs, "tmp/.X11-unix/X0")).forEach { it.delete() }
            x = guest("/usr/bin/Xtigervnc", ":0", "-geometry", "1280x720", "-depth", "24", "-SecurityTypes", "None",
                "-rfbport", "-1", "-rfbunixpath", "/tmp/.asw-vnc", "-nolisten", "tcp", "-nolisten", "local", "-AlwaysShared")
            repeat(100) { if (!sock.exists()) Thread.sleep(100) }
            check(sock.exists()) { "Ekran sunucusu başlamadı" }
        }
        if (!File("/dev/kgsl-3d0").exists() && virgl?.isAlive != true) { startVirgl(); Thread.sleep(1000) }
    }

    private fun startVirgl() {
        val all = File(fs, "opt/virgl").walk().toList()
        val server = all.firstOrNull { f -> f.name.startsWith("virgl_test_server") && f.isFile &&
            f.inputStream().use { it.read() == 127 && it.read() == 'E'.code } } ?: return
        File(fs, "tmp/.virgl_test").delete()
        virgl = ProcessBuilder(server.path, "--socket-path=$fs/tmp/.virgl_test").apply {
            environment()["LD_LIBRARY_PATH"] = all.filter { ".so" in it.name }.mapNotNull { it.parent }.distinct().joinToString(":")
            environment()["TMPDIR"] = "$fs/tmp"
        }.logged().start()
    }

    fun run(target: String) { guest("/bin/bash", "-c", LAUNCH, "asw", target).waitFor() }
    fun guestPath(f: File) = "/" + f.relativeTo(fs).path

    fun programs(): List<File> {
        val menus = listOf("ProgramData", "users/root/AppData/Roaming").flatMap { d ->
            File(drive, "$d/Microsoft/Windows/Start Menu").walk().filter { it.extension.equals("lnk", true) }.toList()
        }
        return (menus + prefs.getStringSet("added", emptySet())!!.map(::File).filter { it.exists() }).distinct()
    }
    fun keep(f: File, add: Boolean) {
        val s = prefs.getStringSet("added", emptySet())!!
        prefs.edit().putStringSet("added", if (add) s + f.path else s - f.path).apply()
    }
}
