package com.mantej.yoink

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot

val Bg = Color(0xFF0B0809)
val Card = Color(0xFF151011)
val Lipstick = Color(0xFFC9304A)
val Wine = Color(0xFF7A1F2E)
val Champ = Color(0xFFEBD9BC)
val Muted = Color(0xFF8D7E80)
val Line = Color(0xFF2E2224)

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        handle(intent)
        setContent { YoinkApp(incoming) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    @Suppress("DEPRECATION")
    private fun handle(i: Intent?) {
        when (i?.action) {
            Intent.ACTION_SEND -> incoming =
                if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else i.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> incoming = i.data
        }
    }
}

data class Src(val name: String, val cache: File, val pages: Int)

@Composable
fun YoinkApp(incoming: Uri?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var src by remember { mutableStateOf<Src?>(null) }
    var range by remember { mutableStateOf("") }
    var fmt by remember { mutableStateOf("PDF") }
    var outDir by remember { mutableStateOf<File?>(null) }
    var custom by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun load(uri: Uri) {
        scope.launch {
            busy = true
            try {
                src = withContext(Dispatchers.IO) { openSrc(ctx, uri) }
                range = ""; status = ""
                if (!custom) outDir = sourceDir(ctx, uri) ?: fallbackDir()
            } catch (e: Throwable) {
                status = "couldn't open that one. ${e.message ?: ""}"
            } finally { busy = false }
        }
    }

    LaunchedEffect(incoming) { incoming?.let { load(it) } }

    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) load(u) }
    val pickDir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        if (u != null) runCatching { docIdToFile(DocumentsContract.getTreeDocumentId(u)) }.getOrNull()?.let { outDir = it; custom = true }
    }

    fun say(m: String) { status = m; Toast.makeText(ctx, m, Toast.LENGTH_LONG).show() }

    fun export() {
        val s = src ?: return
        if (!Environment.isExternalStorageManager()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            say("allow all-files access, come back, hit it again.")
            return
        }
        val pages = try { parseRanges(range, s.pages) } catch (e: IllegalArgumentException) {
            say(e.message ?: "that range is off."); return
        }
        scope.launch {
            busy = true; status = "working..."
            val msg = try {
                withContext(Dispatchers.IO) { doExport(ctx, s, pages, fmt, outDir ?: fallbackDir()) }
            } catch (t: Throwable) { "failed: ${t::class.simpleName}: ${t.message}" }
            say(msg); busy = false
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Lipstick, background = Bg, surface = Card, onSurface = Champ)) {
        Box(Modifier.fillMaxSize().background(Bg)) {
            Halftone(Modifier.align(Alignment.TopEnd).size(280.dp))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 28.dp)) {
                Spacer(Modifier.height(40.dp))
                Text(
                    buildAnnotatedString {
                        append("yoink")
                        withStyle(SpanStyle(color = Lipstick)) { append(".") }
                    },
                    color = Champ, fontSize = 58.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic
                )
                Text("pull pages out of any pdf.\noffline. no uploads. no drama.", color = Muted, fontSize = 13.sp, letterSpacing = 0.6.sp, lineHeight = 20.sp)
                Spacer(Modifier.height(44.dp))

                val s = src
                if (s == null) {
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).border(1.dp, Line, RoundedCornerShape(24.dp))
                            .background(Card).clickable { pickPdf.launch(arrayOf("application/pdf")) }.padding(vertical = 44.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("pick a pdf", color = Champ, fontSize = 24.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic)
                            Spacer(Modifier.height(6.dp))
                            Text("or share one to yoink from anywhere", color = Muted, fontSize = 12.sp)
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, color = Champ, fontSize = 20.sp, fontFamily = FontFamily.Serif, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${s.pages} pages", color = Muted, fontSize = 12.sp)
                        }
                        TextButton(onClick = { pickPdf.launch(arrayOf("application/pdf")) }) { Text("swap", color = Lipstick) }
                    }
                    Spacer(Modifier.height(28.dp))
                    Label("which pages")
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = range, onValueChange = { range = it }, singleLine = true,
                        placeholder = { Text("1-3, 7, 10-", color = Muted) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Lipstick, unfocusedBorderColor = Line, cursorColor = Lipstick,
                            focusedTextColor = Champ, unfocusedTextColor = Champ,
                            focusedContainerColor = Card, unfocusedContainerColor = Card
                        )
                    )
                    Spacer(Modifier.height(28.dp))
                    Label("make it a")
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("PDF", "PNG", "JPG", "WEBP").forEach { f -> Chip(f, fmt == f) { fmt = f } }
                    }
                    Spacer(Modifier.height(28.dp))
                    Label("drop it in")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (outDir ?: fallbackDir()).path.removePrefix("/storage/emulated/0/"),
                            color = Champ, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { pickDir.launch(null) }) { Text("change", color = Lipstick) }
                    }
                    Spacer(Modifier.height(24.dp))
                    if (status.isNotEmpty()) {
                        Text(status, color = Champ, fontSize = 13.sp, lineHeight = 19.sp)
                        Spacer(Modifier.height(14.dp))
                    }
                    Button(
                        onClick = { export() }, enabled = !busy, shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = Lipstick, contentColor = Bg, disabledContainerColor = Wine, disabledContentColor = Champ),
                        modifier = Modifier.fillMaxWidth().height(58.dp)
                    ) { Text(if (busy) "..." else "yoink it", fontSize = 18.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic) }
                }
                Spacer(Modifier.height(40.dp))
                Text("nothing leaves your phone.", color = Line, fontSize = 11.sp, letterSpacing = 1.sp)
            }
        }
    }
}

@Composable
fun Label(t: String) = Text(t.uppercase(), color = Muted, fontSize = 11.sp, letterSpacing = 2.sp)

@Composable
fun Chip(t: String, on: Boolean, click: () -> Unit) {
    val sh = RoundedCornerShape(50)
    Box(
        Modifier.clip(sh).background(if (on) Lipstick else Color.Transparent).border(1.dp, if (on) Lipstick else Line, sh)
            .clickable(onClick = click).padding(horizontal = 18.dp, vertical = 10.dp)
    ) { Text(t.lowercase(), color = if (on) Bg else Champ, fontSize = 14.sp) }
}

@Composable
fun Halftone(modifier: Modifier) {
    Canvas(modifier) {
        val step = 14.dp.toPx()
        val diag = hypot(size.width, size.height)
        var y = 0f; var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else step / 2
            while (x < size.width) {
                val d = hypot(size.width - x, y) / diag
                val r = (1f - d * 1.7f).coerceAtLeast(0f) * step * 0.5f
                if (r > 0.4f) drawCircle(if (d < 0.25f) Lipstick else Wine, r, Offset(x, y))
                x += step
            }
            y += step * 0.866f; row++
        }
    }
}

// ---------- logic ----------

fun parseRanges(text: String, max: Int): List<Int> {
    require(text.isNotBlank()) { "type some pages first." }
    val out = mutableListOf<Int>()
    val parts = text.replace(Regex("\\s*-\\s*"), "-").split(Regex("[,\\s]+")).filter { it.isNotBlank() }
    for (p in parts) {
        val m = Regex("^(\\d*)-(\\d*)$").matchEntire(p)
        if (m != null && (m.groupValues[1].isNotEmpty() || m.groupValues[2].isNotEmpty())) {
            val a = m.groupValues[1].toIntOrNull() ?: 1
            val b = m.groupValues[2].toIntOrNull() ?: max
            require(a in 1..max && b in 1..max) { "pages go 1 to $max." }
            require(a <= b) { "\"$p\" runs backwards." }
            out.addAll(a..b)
        } else {
            val n = p.toIntOrNull() ?: throw IllegalArgumentException("\"$p\" isn't a page.")
            require(n in 1..max) { "pages go 1 to $max." }
            out.add(n)
        }
    }
    return out.distinct()
}

fun openSrc(ctx: Context, uri: Uri): Src {
    var name = "document.pdf"
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) name = it.getString(0) ?: name
    }
    if (uri.scheme == "file") name = File(uri.path!!).name
    val cache = File(ctx.cacheDir, "src.pdf")
    (ctx.contentResolver.openInputStream(uri) ?: error("can't read file")).use { i ->
        FileOutputStream(cache).use { o -> i.copyTo(o) }
    }
    val r = PdfRenderer(ParcelFileDescriptor.open(cache, ParcelFileDescriptor.MODE_READ_ONLY))
    val n = r.pageCount
    r.close()
    return Src(name, cache, n)
}

fun fallbackDir() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "yoink")

fun docIdToFile(id: String): File {
    val parts = id.split(":", limit = 2)
    val base = if (parts[0] == "primary") "/storage/emulated/0" else "/storage/${parts[0]}"
    return File(base, parts.getOrElse(1) { "" })
}

fun sourceDir(ctx: Context, uri: Uri): File? = runCatching {
    when {
        uri.scheme == "file" -> File(uri.path!!).parentFile
        !DocumentsContract.isDocumentUri(ctx, uri) -> null
        uri.authority == "com.android.externalstorage.documents" ->
            docIdToFile(DocumentsContract.getDocumentId(uri)).parentFile
        uri.authority == "com.android.providers.downloads.documents" -> {
            val id = DocumentsContract.getDocumentId(uri)
            if (id.startsWith("raw:")) File(id.removePrefix("raw:")).parentFile
            else Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        }
        else -> null
    }
}.getOrNull()

fun uniqueFile(dir: File, name: String): File {
    var f = File(dir, name)
    val stem = name.substringBeforeLast("."); val ext = name.substringAfterLast(".")
    var i = 1
    while (f.exists()) { f = File(dir, "$stem ($i).$ext"); i++ }
    return f
}

fun doExport(ctx: Context, s: Src, pages: List<Int>, fmt: String, dir: File): String {
    dir.mkdirs()
    val base = s.name.removeSuffix(".pdf").removeSuffix(".PDF")
    val written = mutableListOf<String>()
    if (fmt == "PDF") {
        val f = uniqueFile(dir, "${base}_yoinked.pdf")
        PDDocument.load(s.cache).use { src ->
            PDDocument().use { out ->
                pages.forEach { out.importPage(src.getPage(it - 1)) }
                out.save(f)
            }
        }
        written += f.path
    } else {
        val (cf, ext) = when (fmt) {
            "PNG" -> Bitmap.CompressFormat.PNG to "png"
            "JPG" -> Bitmap.CompressFormat.JPEG to "jpg"
            else -> Bitmap.CompressFormat.WEBP_LOSSY to "webp"
        }
        val r = PdfRenderer(ParcelFileDescriptor.open(s.cache, ParcelFileDescriptor.MODE_READ_ONLY))
        try {
            for (n in pages) {
                val p = r.openPage(n - 1)
                try {
                    val sc = minOf(3f, 4096f / maxOf(p.width, p.height))
                    val bmp = Bitmap.createBitmap((p.width * sc).toInt(), (p.height * sc).toInt(), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val f = uniqueFile(dir, "${base}_p$n.$ext")
                    FileOutputStream(f).use { bmp.compress(cf, 95, it) }
                    bmp.recycle()
                    written += f.path
                } finally { p.close() }
            }
        } finally { r.close() }
    }
    written.forEach { check(File(it).let { f -> f.exists() && f.length() > 0 }) { "nothing got written to $it" } }
    MediaScannerConnection.scanFile(ctx, written.toTypedArray(), null, null)
    return "done. ${pages.size} page${if (pages.size == 1) "" else "s"} -> ${written.first().removePrefix("/storage/emulated/0/")}"
}