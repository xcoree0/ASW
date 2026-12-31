@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package io.github.asw

import android.app.*
import android.content.*
import android.content.pm.*
import android.graphics.drawable.Icon
import android.os.*
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.io.File
import kotlin.concurrent.thread

private val Navy = Color(0xFF101B2D)
private val Slate = Color(0xFF1B2A44)
private val Teal = Color(0xFF7FD1C7)

class Keep : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("asw", "ASW", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "asw").setContentTitle("ASW çalışıyor").setSmallIcon(R.drawable.ic).build())
        return START_NOT_STICKY
    }
}

class Main : ComponentActivity() {
    private lateinit var asw: Asw
    private var tick by mutableIntStateOf(0)
    // Ekran yeniden oluşsa da süren kurulum görünsün; ikinci kez başlatılmasın
    private companion object { var status by mutableStateOf<String?>(null) }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        asw = Asw(applicationContext)
        setContent {
            MaterialTheme(darkColorScheme(primary = Teal, background = Navy, surface = Navy, onPrimary = Navy)) {
                Surface(Modifier.fillMaxSize()) { Box(Modifier.systemBarsPadding().padding(16.dp)) { if (tick >= 0 && asw.ready) Home() else Setup() } }
            }
        }
        if (s == null) fromShortcut(intent)
    }
    override fun onResume() { super.onResume(); tick++ }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); fromShortcut(intent) }

    private fun toast(m: String) = runOnUiThread { Toast.makeText(this, m, Toast.LENGTH_LONG).show() }

    private fun fromShortcut(i: Intent) {
        val f = File(i.getStringExtra("path") ?: return)
        if (asw.ready && f.exists() && f.canonicalPath.startsWith(asw.drive.canonicalPath + "/")) launch(asw.guestPath(f))
    }

    private fun launch(target: String) {
        startForegroundService(Intent(this, Keep::class.java))
        thread {
            runCatching { asw.display(); runOnUiThread { startActivity(Intent(this, Screen::class.java)) }; asw.run(target) }
                .onFailure { toast("Açılamadı: ${it.message}") }
        }
    }

    private fun pin(f: File) {
        val info = ShortcutInfo.Builder(this, f.path).setShortLabel(f.nameWithoutExtension)
            .setIcon(Icon.createWithResource(this, R.drawable.ic))
            .setIntent(Intent(this, Main::class.java).setAction(Intent.ACTION_VIEW).putExtra("path", f.path)).build()
        getSystemService(ShortcutManager::class.java).requestPinShortcut(info, null)
    }

    private fun import(uri: android.net.Uri) = thread {
        runCatching {
            val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!
                .use { it.moveToFirst(); it.getString(0) }.replace('/', '_')
            val f = File(asw.drive, "ASW/$name").apply { parentFile!!.mkdirs() }
            contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            if (f.extension.equals("exe", true)) asw.keep(f, true)
            runOnUiThread { tick++; launch(asw.guestPath(f)) }
        }.onFailure { toast("Dosya alınamadı: ${it.message}") }
    }

    @Composable
    private fun Setup() = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.Center) {
        Text("ASW", style = MaterialTheme.typography.displayLarge, color = Teal)
        Text("Windows uygulamaları için Wine 11 kurulacak. İndirme büyük, Wi-Fi kullanın.\nGPU: ${asw.gpu}")
        Spacer(Modifier.height(24.dp))
        status?.let { Text(it) }
        if (status?.startsWith("Hata") == false) LinearProgressIndicator(Modifier.fillMaxWidth())
        else Button({
            status = "Başlıyor"
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            startForegroundService(Intent(this@Main, Keep::class.java))
            thread {
                runCatching { asw.install { status = it } }
                    .onSuccess { status = null; runOnUiThread { tick++ } }
                    .onFailure { status = "Hata: ${it.message}" }
            }
        }) { Text("Kurulumu başlat") }
    }

    @Composable
    private fun Home() {
        val apps = remember(tick) { asw.programs() }
        var dir by remember { mutableStateOf<File?>(null) }
        var chosen by remember { mutableStateOf<File?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::import) }

        LazyVerticalGrid(GridCells.Adaptive(96.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("ASW", style = MaterialTheme.typography.headlineLarge)
                    Column(Modifier.fillMaxWidth().background(Slate, RoundedCornerShape(20.dp)).clickable { launch("desktop") }) {
                        Column(Modifier.padding(20.dp).height(96.dp)) {
                            Text("Masaüstü modu", style = MaterialTheme.typography.titleLarge)
                            Text(asw.gpu, color = Teal)
                        }
                        Box(Modifier.fillMaxWidth().height(20.dp).background(Teal))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ picker.launch(arrayOf("*/*")) }) { Text("Kur veya aç") }
                        OutlinedButton({ dir = asw.drive }) { Text("C: içinden seç") }
                    }
                    if (apps.isEmpty()) Text("Henüz program yok. Bir kurulum dosyası açın ya da C: sürücüsünden .exe seçin.")
                }
            }
            items(apps) { f ->
                Column(Modifier.combinedClickable(onLongClick = { chosen = f }) { launch(asw.guestPath(f)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(72.dp).background(Slate, RoundedCornerShape(16.dp)), Alignment.Center) {
                        Text(f.name.take(1).uppercase(), style = MaterialTheme.typography.headlineMedium, color = Teal)
                    }
                    Text(f.nameWithoutExtension, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        chosen?.let { f ->
            AlertDialog({ chosen = null }, title = { Text(f.nameWithoutExtension) },
                confirmButton = { TextButton({ pin(f); chosen = null }) { Text("Ana ekrana ekle") } },
                dismissButton = { TextButton({ asw.keep(f, false); tick++; chosen = null }) { Text("Listeden kaldır") } })
        }
        dir?.let { d ->
            val list = d.listFiles().orEmpty().filter { it.isDirectory || it.extension.lowercase() in setOf("exe", "msi", "bat", "lnk") }
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            AlertDialog({ dir = null }, title = { Text(if (d == asw.drive) "C:" else d.name) },
                confirmButton = { TextButton({ dir = null }) { Text("Kapat") } },
                dismissButton = { if (d != asw.drive) TextButton({ dir = d.parentFile }) { Text("Üst klasör") } },
                text = {
                    LazyColumn(Modifier.height(360.dp)) {
                        items(list) { f ->
                            Text(if (f.isDirectory) "📁 ${f.name}" else f.name, Modifier.fillMaxWidth()
                                .clickable { if (f.isDirectory) dir = f else { asw.keep(f, true); tick++; dir = null } }.padding(12.dp))
                        }
                    }
                })
        }
    }
}
