package com.pkdownloader.app

import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.database.Cursor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.URI
import java.util.Locale

private val Page = Color(0xFF0B0F19)
private val Panel = Color(0xFF151B28)
private val Accent = Color(0xFF5865F2)
private val Muted = Color(0xFF9AA4B2)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(11, 15, 25)
        window.navigationBarColor = android.graphics.Color.rgb(11, 15, 25)
        setContent { PkDownloaderApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PkDownloaderApp() {
    val context = LocalContext.current
    var url by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("Paste a direct media link to download.") }
    var refreshDownloads by remember { mutableIntStateOf(0) }
    var extracting by remember { mutableStateOf(false) }
    var extractedTitle by remember { mutableStateOf("") }
    var extractedFormats by remember { mutableStateOf(listOf<String>()) }
    val scope = rememberCoroutineScope()
    val site = remember(url) { detectSite(url) }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Page, surface = Panel, onBackground = Color.White, onSurface = Color.White)) {
        Scaffold(containerColor = Page, bottomBar = {
            NavigationBar(containerColor = Panel, contentColor = Color.White) {
                NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Default.Link, null) }, label = { Text("Home") })
                NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1; refreshDownloads++ }, icon = { Icon(Icons.Default.Download, null) }, label = { Text("Downloads") })
                NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Icon(Icons.Default.History, null) }, label = { Text("History") })
                NavigationBarItem(selected = selectedTab == 3, onClick = { selectedTab = 3 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("PK DOWNLOADER", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                        Text("Your video download manager", color = Muted, fontSize = 13.sp)
                    }
                    Surface(color = Accent.copy(alpha = .16f), shape = RoundedCornerShape(14.dp)) {
                        Text("BETA", color = Color(0xFF9DA6FF), modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), fontWeight = FontWeight.Bold)
                    }
                }
                when (selectedTab) {
                    0 -> {
                        Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text("Download direct media", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                Text("Paste a direct MP4, WebM, MP3 or M4A file URL. Website-page links need the extractor engine, which is being added separately.", color = Muted, fontSize = 13.sp)
                                OutlinedTextField(value = url, onValueChange = { url = it; message = "Link updated." }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Paste direct media link…") }, minLines = 2, shape = RoundedCornerShape(14.dp), trailingIcon = {
                                    IconButton(onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        url = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                        message = if (url.isBlank()) "Clipboard is empty." else "Link pasted."
                                    }) { Icon(Icons.Default.ContentPaste, "Paste") }
                                })
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(color = Accent.copy(alpha = .18f), shape = RoundedCornerShape(10.dp)) {
                                        Text(site, color = Color(0xFFB8BEFF), modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text("Source detected from URL", color = Muted, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    enabled = url.isNotBlank() && !extracting,
                                    onClick = {
                                        extracting = true
                                        extractedTitle = ""
                                        extractedFormats = emptyList()
                                        message = "Reading media information and available formats…"
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    if (!Python.isStarted()) Python.start(AndroidPlatform(context))
                                                    Python.getInstance().getModule("extractor").callAttr("inspect_url", url.trim()).toString()
                                                }
                                            }
                                            result.onSuccess { raw ->
                                                runCatching {
                                                    val json = JSONObject(raw)
                                                    extractedTitle = json.optString("title", "Untitled media")
                                                    val formats = json.optJSONArray("formats")
                                                    extractedFormats = if (formats == null) emptyList() else (0 until formats.length()).map { i ->
                                                        val f = formats.getJSONObject(i)
                                                        val size = f.optLong("filesize", -1L)
                                                        val sizeText = if (size > 0) " • " + formatBytes(size) else ""
                                                        val codec = if (f.optString("vcodec") == "none") "Audio" else "Video"
                                                        f.optString("format_id") + " • " + f.optString("resolution") + " • " + f.optString("ext") + " • " + codec + sizeText
                                                    }
                                                    message = if (extractedFormats.isEmpty()) "Media found, but no direct downloadable formats were returned." else "Formats found. Download integration is the next step."
                                                }.onFailure { message = "Could not read extractor response: ${it.message}" }
                                            }.onFailure { message = "Extractor error: ${it.message ?: "This source may be unsupported or restricted."}" }
                                            extracting = false
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    if (extracting) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    else Text("ANALYZE LINK / FIND FORMATS", fontWeight = FontWeight.Bold)
                                }
                                if (extractedTitle.isNotBlank()) {
                                    Text(extractedTitle, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    extractedFormats.take(30).forEach { format ->
                                        Surface(color = Color(0xFF202A3B), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                            Text(format, color = Color(0xFFD5DAE5), modifier = Modifier.padding(11.dp), fontSize = 12.sp)
                                        }
                                    }
                                }
                                Button(onClick = {
                                    val parsed = runCatching { URI(url.trim()) }.getOrNull()
                                    val extension = parsed?.path?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
                                    val supported = setOf("mp4", "m4v", "webm", "mp3", "m4a", "aac", "wav", "ogg", "mov")
                                    message = when {
                                        url.isBlank() -> "Please paste a link first."
                                        parsed == null || (parsed.scheme != "https" && parsed.scheme != "http") || parsed.host.isNullOrBlank() -> "Please enter a valid http or https URL."
                                        extension !in supported -> "This looks like a webpage or an unknown file. Direct file links ending in MP4, WebM, MP3 or M4A are supported in this stage."
                                        else -> runCatching {
                                            val request = DownloadManager.Request(Uri.parse(url.trim()))
                                                .setTitle(fileName(parsed.path))
                                                .setDescription("Downloading with Pk Downloader")
                                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                                .setAllowedOverMetered(true)
                                                .setAllowedOverRoaming(false)
                                                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName(parsed.path))
                                            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                                            manager.enqueue(request)
                                            refreshDownloads++
                                            "Download added. Android will continue it in the background; check the Downloads tab."
                                        }.getOrElse { "Could not start download: ${it.message ?: "unknown error"}" }
                                    }
                                }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) {
                                    Text("DOWNLOAD DIRECT FILE", fontWeight = FontWeight.Bold)
                                }
                                Text(message, color = Muted, fontSize = 12.sp)
                            }
                        }
                        Text("Available in this build", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        FeatureRow("Direct media downloads", "Android background download service and completion notification")
                        FeatureRow("Device storage", "Files are saved in the public Downloads folder")
                        FeatureRow("Website extraction", "YouTube, Facebook and other page links require the next extractor integration")
                        Text("Only download content you own or have permission to save. DRM-protected and restricted content is not supported.", color = Muted, fontSize = 11.sp)
                    }
                    1 -> DownloadList(context, refreshDownloads)
                    2 -> InfoPanel("History", "Completed and failed download history will be expanded with the persistent app database.")
                    else -> InfoPanel("Settings", "Download quality, concurrency and storage preferences will be added with the extractor and queue.")
                }
            }
        }
    }
}

@Composable
private fun DownloadList(context: Context, refreshKey: Int) {
    val items = remember(refreshKey) { queryDownloads(context) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Downloads", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (items.isEmpty()) {
            InfoPanel("No downloads yet", "Direct media downloads started from Home will appear here.")
        } else {
            items.forEach { item ->
                Surface(color = Panel, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(item.status, color = Muted, fontSize = 12.sp)
                        if (item.total > 0) {
                            LinearProgressIndicator(progress = { item.downloaded.toFloat() / item.total.toFloat() }, modifier = Modifier.fillMaxWidth(), color = Accent)
                            Text("${(item.downloaded * 100 / item.total).coerceIn(0, 100)}% • ${formatBytes(item.downloaded)} / ${formatBytes(item.total)}", color = Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        Text("Refresh this tab by switching away and back. Android also shows ongoing download notifications.", color = Muted, fontSize = 11.sp)
    }
}

private data class DownloadItem(val name: String, val status: String, val downloaded: Long, val total: Long)

private fun queryDownloads(context: Context): List<DownloadItem> {
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val cursor: Cursor = manager.query(DownloadManager.Query())
    val result = mutableListOf<DownloadItem>()
    cursor.use {
        val titleCol = it.getColumnIndex(DownloadManager.COLUMN_TITLE)
        val statusCol = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
        val downloadedCol = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
        val totalCol = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
        while (it.moveToNext()) {
            val status = when (it.getInt(statusCol)) {
                DownloadManager.STATUS_SUCCESSFUL -> "Completed"
                DownloadManager.STATUS_FAILED -> "Failed"
                DownloadManager.STATUS_PAUSED -> "Paused by Android"
                DownloadManager.STATUS_PENDING -> "Waiting"
                DownloadManager.STATUS_RUNNING -> "Downloading"
                else -> "Unknown"
            }
            result += DownloadItem(it.getString(titleCol) ?: "Download", status, it.getLong(downloadedCol), it.getLong(totalCol))
        }
    }
    return result.reversed()
}

@Composable
private fun InfoPanel(title: String, detail: String) {
    Surface(color = Panel, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = Muted)
        }
    }
}

@Composable
private fun FeatureRow(title: String, detail: String) {
    Surface(color = Panel, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(detail, color = Muted, fontSize = 12.sp)
        }
    }
}

private fun fileName(path: String?): String {
    val raw = path?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "downloaded-media"
    return raw.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "Unknown"
    if (bytes < 1024) return "$bytes B"
    if (bytes < 1024 * 1024) return "${bytes / 1024} KB"
    return String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
}

private fun detectSite(raw: String): String {
    val host = runCatching { URI(raw.trim()).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
    return when {
        host.contains("youtube.com") || host == "youtu.be" -> "YouTube"
        host.contains("facebook.com") || host == "fb.watch" -> "Facebook"
        host.contains("tiktok.com") -> "TikTok"
        host.contains("instagram.com") -> "Instagram"
        host.isBlank() -> "No link detected"
        else -> "Website / Direct URL"
    }
}
