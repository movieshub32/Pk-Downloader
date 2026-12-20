package com.pkdownloader.app

import android.app.DownloadManager
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.database.Cursor
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Delete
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
    var extractedFormats by remember { mutableStateOf(listOf<ExtractedFormat>()) }
    var selectedFormatId by remember { mutableStateOf("") }
    var selectedMediaType by remember { mutableStateOf("video") }
    var downloadingExtracted by remember { mutableStateOf(false) }
    var extractedProgress by remember { mutableFloatStateOf(0f) }
    var extractedSpeed by remember { mutableStateOf("") }
    var extractedEta by remember { mutableStateOf("") }
    var queuedCount by remember { mutableIntStateOf(0) }
    var queuedTitles by remember { mutableStateOf(listOf<String>()) }
    var autoBestQuality by remember { mutableStateOf(context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).getBoolean("auto_best_quality", true)) }
    var downloadFolder by remember { mutableStateOf(context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).getString("download_folder", "Pk Downloader").orEmpty()) }
    val scope = rememberCoroutineScope()
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var pendingDirectUrl by remember { mutableStateOf("") }
    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && pendingDirectUrl.isNotBlank()) {
            runCatching {
                enqueueDirectFile(context, pendingDirectUrl, downloadFolder)
            }.onSuccess {
                refreshDownloads++
                message = "Download added. Android will continue it in the background; check the Downloads tab."
            }.onFailure {
                message = "Could not start download: ${it.message ?: "unknown error"}"
            }
        } else if (!granted) {
            message = "Storage permission is needed to save direct downloads on Android 9 and older."
        }
        pendingDirectUrl = ""
    }
    val site = remember(url) { detectSite(url) }
    LaunchedEffect(selectedTab) {
        if (selectedTab == 1) {
            while (true) {
                delay(1500)
                refreshDownloads++
            }
        }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val prefs = context.getSharedPreferences("extractor_download", Context.MODE_PRIVATE)
        while (true) {
            val status = prefs.getString("status", "").orEmpty()
            extractedProgress = prefs.getInt("progress", 0) / 100f
            val currentSpeed = prefs.getLong("speed", 0L)
            val currentEta = prefs.getLong("eta", 0L)
            extractedSpeed = if (currentSpeed > 0L) formatBytes(currentSpeed) + "/s" else ""
            extractedEta = if (currentEta > 0L) "ETA " + currentEta + "s" else ""
            val queued = runCatching { org.json.JSONArray(prefs.getString("queue", "[]")) }.getOrElse { org.json.JSONArray() }
            queuedCount = queued.length()
            queuedTitles = (0 until queued.length()).map { queued.getJSONObject(it).optString("title", "Queued download") }
            downloadingExtracted = status == "queued" || status == "downloading" || status == "cancelling"
            when (status) {
                "paused" -> message = "Download paused. Tap Resume to continue."
                "completed" -> message = "Download complete: " + prefs.getString("saved_name", "Saved to Downloads/Pk Downloader")
                "cancelled" -> message = "Download cancelled."
                "failed" -> message = "Download failed: " + prefs.getString("error", "Unknown error")
                "downloading" -> message = prefs.getString("detail", "Downloading in background…").orEmpty()
            }
            delay(800)
        }
    }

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
                                Text("Download a video or audio", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                Text("Paste a supported video-page link or a direct media-file URL. Analyze a page to view available formats, then choose a format to download.", color = Muted, fontSize = 13.sp)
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
                                                    val parsedFormats = if (formats == null) emptyList() else (0 until formats.length()).mapNotNull { i ->
                                                        val f = formats.getJSONObject(i)
                                                        val id = f.optString("format_id")
                                                        val video = f.optString("vcodec", "none") != "none"
                                                        val audio = f.optString("acodec", "none") != "none"
                                                        if (id.isBlank() || (!video && !audio)) null else {
                                                            val size = f.optLong("filesize", -1L)
                                                            val sizeText = if (size > 0) " • " + formatBytes(size) else ""
                                                            val ext = f.optString("ext").uppercase(Locale.ROOT)
                                                            val height = f.optInt("height", 0)
                                                            val audioKbps = f.optDouble("abr", f.optDouble("tbr", 0.0)).toInt()
                                                            val quality = if (audio && !video) (if (audioKbps > 0) "${audioKbps} kbps" else "Best audio") else (if (height > 0) "${height}p" else "Video")
                                                            ExtractedFormat(id, quality + " • " + ext + sizeText, video && audio || audio, height, video && !audio, audio && !video, audioKbps.toDouble())
                                                        }
                                                    }
                                                    val bestAudio = parsedFormats.filter { it.audioOnly }.maxByOrNull { it.bitrate }
                                                    val mergeChoices = if (Build.SUPPORTED_ABIS.contains("arm64-v8a") && bestAudio != null) {
                                                        parsedFormats.filter { it.videoOnly }.map { video ->
                                                            ExtractedFormat("merge:" + video.id + ":" + bestAudio.id, video.label.substringBefore(" • ") + " • MP4 (video + audio merge)", true, video.height, merge = true)
                                                        }
                                                    } else emptyList()
                                                    extractedFormats = mergeChoices.take(12) + parsedFormats
                                                    selectedFormatId = (if (autoBestQuality) extractedFormats.filter { it.downloadable }.maxByOrNull { it.height } else extractedFormats.firstOrNull { it.downloadable })?.id.orEmpty()
                                                    message = if (mergeChoices.isEmpty() && bestAudio != null && parsedFormats.any { it.videoOnly }) "Combined-stream formats are available. Video/audio merging is not enabled on this device architecture." else "Choose a format below and tap Download selected format."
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
                                    Text(extractedTitle, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(onClick = { selectedMediaType = "video"; selectedFormatId = extractedFormats.filter { it.downloadable && !it.audioOnly }.maxByOrNull { it.height }?.id.orEmpty() }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (selectedMediaType == "video") Accent else Color(0xFF263044))) {
                                            Text("VIDEO")
                                        }
                                        Button(onClick = { selectedMediaType = "audio"; selectedFormatId = extractedFormats.filter { it.downloadable && it.audioOnly }.maxByOrNull { it.bitrate }?.id.orEmpty() }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (selectedMediaType == "audio") Accent else Color(0xFF263044))) {
                                            Text("AUDIO")
                                        }
                                    }
                                    val visibleFormats = if (selectedMediaType == "audio") {
                                        extractedFormats.filter { it.downloadable && it.audioOnly }.sortedByDescending { it.bitrate }
                                    } else {
                                        extractedFormats.filter { it.downloadable && !it.audioOnly }.sortedByDescending { it.height }
                                    }
                                    if (visibleFormats.isEmpty()) {
                                        InfoPanel(if (selectedMediaType == "audio") "No audio formats found" else "No video formats found", "Try another link or source.")
                                    } else {
                                        visibleFormats.take(12).forEach { format ->
                                            val quality = if (selectedMediaType == "audio") format.label.substringBefore(" •") else if (format.height > 0) "${format.height}p" else format.label.substringBefore(" •")
                                            Surface(
                                                color = if (selectedFormatId == format.id) Accent.copy(alpha = .22f) else Color(0xFF202A3B),
                                                shape = RoundedCornerShape(13.dp),
                                                modifier = Modifier.fillMaxWidth(),
                                                onClick = { if (!downloadingExtracted) selectedFormatId = format.id }
                                            ) {
                                                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                        Text(quality, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                                        Text(if (selectedMediaType == "audio") format.label.substringAfter(" •").substringBefore(" •") else "Video with audio • " + format.label.substringAfter(" •").substringBefore(" •"), color = Muted, fontSize = 11.sp)
                                                    }
                                                    if (selectedFormatId == format.id) Icon(Icons.Default.Download, contentDescription = "Selected", tint = Color.White)
                                                    else RadioButton(selected = false, onClick = { if (!downloadingExtracted) selectedFormatId = format.id })
                                                }
                                            }
                                        }
                                    }
                                    if (downloadingExtracted || extractedProgress > 0f) {
                                        LinearProgressIndicator(progress = { extractedProgress }, modifier = Modifier.fillMaxWidth(), color = Accent)
                                        Text((extractedProgress * 100).toInt().toString() + "%  " + listOf(extractedSpeed, extractedEta).filter { it.isNotBlank() }.joinToString(" • "), color = Muted, fontSize = 11.sp)
                                    }
                                    if (queuedCount > 0) {
                                        Surface(color = Color(0xFF202A3B), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text("Waiting queue ($queuedCount)", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                                    TextButton(onClick = {
                                                        context.startService(android.content.Intent(context, ExtractorDownloadService::class.java).setAction(ExtractorDownloadService.ACTION_CLEAR_QUEUE))
                                                        message = "Waiting queue cleared."
                                                    }) { Text("CLEAR ALL") }
                                                }
                                                queuedTitles.forEachIndexed { queueIndex, title ->
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text((queueIndex + 1).toString() + ". " + title, color = Muted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                                                        IconButton(onClick = {
                                                            context.startService(android.content.Intent(context, ExtractorDownloadService::class.java)
                                                                .setAction(ExtractorDownloadService.ACTION_REMOVE_QUEUED)
                                                                .putExtra(ExtractorDownloadService.EXTRA_QUEUE_INDEX, queueIndex))
                                                            message = "Removed from waiting queue."
                                                        }) { Icon(Icons.Default.Delete, contentDescription = "Remove queued download", tint = Muted) }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Button(
                                        enabled = selectedFormatId.isNotBlank() && !extracting,
                                        onClick = {
                                            val serviceIntent = android.content.Intent(context, ExtractorDownloadService::class.java)
                                                .setAction(ExtractorDownloadService.ACTION_START)
                                                .putExtra(ExtractorDownloadService.EXTRA_URL, url.trim())
                                                .putExtra(ExtractorDownloadService.EXTRA_FORMAT, selectedFormatId)
                                                .putExtra(ExtractorDownloadService.EXTRA_TITLE, extractedTitle)
                                            androidx.core.content.ContextCompat.startForegroundService(context, serviceIntent)
                                            downloadingExtracted = true
                                            extractedProgress = 0f
                                            message = "Download started in the background. You can leave the app; use the notification or controls below."
                                        },
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        if (downloadingExtracted) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        else Text(if (downloadingExtracted || queuedCount > 0) "ADD TO QUEUE" else "DOWNLOAD SELECTED FORMAT", fontWeight = FontWeight.Bold)
                                    }
                                    val downloadStatus = context.getSharedPreferences("extractor_download", Context.MODE_PRIVATE).getString("status", "").orEmpty()
                                    if (downloadStatus == "downloading" || downloadStatus == "queued" || downloadStatus == "paused") {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (downloadStatus == "paused") {
                                                OutlinedButton(onClick = { context.startService(android.content.Intent(context, ExtractorDownloadService::class.java).setAction(ExtractorDownloadService.ACTION_RESUME)) }, modifier = Modifier.weight(1f)) { Text("RESUME") }
                                            } else {
                                                OutlinedButton(onClick = { context.startService(android.content.Intent(context, ExtractorDownloadService::class.java).setAction(ExtractorDownloadService.ACTION_PAUSE)) }, modifier = Modifier.weight(1f)) { Text("PAUSE") }
                                            }
                                            OutlinedButton(onClick = { context.startService(android.content.Intent(context, ExtractorDownloadService::class.java).setAction(ExtractorDownloadService.ACTION_CANCEL)) }, modifier = Modifier.weight(1f)) { Text("CANCEL") }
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
                                        else -> {
                                            val raw = url.trim()
                                            if (Build.VERSION.SDK_INT <= 28 && androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                                                pendingDirectUrl = raw
                                                legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                                "Storage permission requested."
                                            } else runCatching {
                                                enqueueDirectFile(context, raw, downloadFolder)
                                                refreshDownloads++
                                                "Download added. Android will continue it in the background; check the Downloads tab."
                                            }.getOrElse { "Could not start download: ${it.message ?: "unknown error"}" }
                                        }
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
                        FeatureRow("Website format analysis", "Embedded yt-dlp reads supported page metadata and available formats")
                        FeatureRow("Selected format download", "Combined formats and paired video/audio streams are supported on 64-bit ARM devices")
                        Text("Only download content you own or have permission to save. DRM-protected and restricted content is not supported.", color = Muted, fontSize = 11.sp)
                    }
                    1 -> DownloadList(context, refreshDownloads) { refreshDownloads++ }
                    2 -> ExtractorHistory(context)
                    else -> DownloaderSettings(context, autoBestQuality, downloadFolder, { enabled -> autoBestQuality = enabled; context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).edit().putBoolean("auto_best_quality", enabled).apply() }, { folder -> downloadFolder = folder; context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).edit().putString("download_folder", folder).apply() })
                }
            }
        }
    }
}

@Composable
private fun DownloaderSettings(context: Context, autoBestQuality: Boolean, downloadFolder: String, onAutoBestQualityChange: (Boolean) -> Unit, onDownloadFolderChange: (String) -> Unit) {
    var folderDraft by remember(downloadFolder) { mutableStateOf(downloadFolder) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Automatically select best quality", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Select the highest-resolution downloadable format when a link is analyzed.", color = Muted, fontSize = 12.sp)
                }
                Switch(checked = autoBestQuality, onCheckedChange = onAutoBestQualityChange)
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Save location", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Downloads /", color = Muted, fontSize = 12.sp)
                OutlinedTextField(value = folderDraft, onValueChange = { folderDraft = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Folder name") }, placeholder = { Text("Pk Downloader") })
                Button(onClick = {
                    val clean = safeFolderName(folderDraft)
                    folderDraft = clean
                    onDownloadFolderChange(clean)
                }, enabled = folderDraft.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("SAVE DOWNLOAD FOLDER") }
                Text("New downloads will be saved in Downloads/$downloadFolder. Existing files will not be moved.", color = Muted, fontSize = 11.sp)
            }
        }
        Surface(color = Panel, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Download engine", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("yt-dlp • One extractor download at a time. Direct media links use Android DownloadManager.", color = Muted, fontSize = 12.sp)
                Text("Some sites require sign-in, block automated access, or use DRM and may not be downloadable.", color = Muted, fontSize = 11.sp)
            }
        }
        Text("Pk Downloader • Version 1.2.1", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun ExtractorHistory(context: Context) {
    var refresh by remember { mutableIntStateOf(0) }
    val prefs = context.getSharedPreferences("extractor_download", Context.MODE_PRIVATE)
    val entries = remember(refresh) {
        val extractorEntries = runCatching {
            val array = org.json.JSONArray(prefs.getString("history", "[]"))
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                Triple(item.optString("name", "Media download"), item.optString("status", "Unknown"), item.optLong("time", 0L))
            }
        }.getOrDefault(emptyList())
        val directEntries = queryDownloads(context).map { item ->
            Triple(item.name, "Direct • " + item.status, item.time)
        }
        (extractorEntries + directEntries).sortedByDescending { it.third }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Download history", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { prefs.edit().putString("history", "[]").apply(); refresh++ }) { Text("CLEAR") }
        }
        if (entries.isEmpty()) {
            InfoPanel("No history yet", "Direct-file and extractor downloads will appear here after you start downloading.")
        } else {
            entries.forEach { entry ->
                Surface(color = Panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.first, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(entry.second, color = if (entry.second == "Completed") Color(0xFF77D69A) else Muted, fontSize = 12.sp)
                        Text(if (entry.third > 0) java.text.SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(java.util.Date(entry.third)) else "", color = Muted, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadList(context: Context, refreshKey: Int, onRefresh: () -> Unit) {
    val items = remember(refreshKey) { queryDownloads(context) }
    val extractorPrefs = context.getSharedPreferences("extractor_download", Context.MODE_PRIVATE)
    val extractorStatus = extractorPrefs.getString("status", "").orEmpty()
    val extractorTitle = extractorPrefs.getString("title", "Media download").orEmpty()
    val extractorProgress = extractorPrefs.getInt("progress", 0).coerceIn(0, 100)
    val extractorSpeed = extractorPrefs.getLong("speed", 0L)
    val extractorEta = extractorPrefs.getLong("eta", 0L)
    val queue = runCatching { org.json.JSONArray(extractorPrefs.getString("queue", "[]")) }.getOrElse { org.json.JSONArray() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Downloads", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("REFRESH") }
        }
        if (extractorStatus in setOf("queued", "downloading", "paused", "cancelling", "completed", "failed", "cancelled")) {
            Surface(color = Panel, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(if (extractorStatus == "completed") extractorPrefs.getString("saved_name", extractorTitle).orEmpty() else extractorTitle, color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Extractor • " + extractorStatus.uppercase(Locale.ROOT), color = if (extractorStatus == "completed") Color(0xFF77D69A) else Muted, fontSize = 12.sp)
                    if (extractorStatus in setOf("queued", "downloading", "paused", "cancelling")) {
                        LinearProgressIndicator(progress = { extractorProgress / 100f }, modifier = Modifier.fillMaxWidth(), color = Accent)
                        Text("$extractorProgress% • ${if (extractorSpeed > 0L) formatBytes(extractorSpeed) + "/s" else "Waiting"} • ${if (extractorEta > 0L) "ETA ${extractorEta}s" else ""}", color = Muted, fontSize = 11.sp)
                    }
                    if (extractorStatus == "failed") Text(extractorPrefs.getString("error", "Download failed").orEmpty(), color = Muted, fontSize = 11.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        if (extractorStatus == "paused") {
                            TextButton(onClick = { context.startService(android.content.Intent(context, ExtractorDownloadService::class.java).setAction(ExtractorDownloadService.ACTION_RESUME)) }) { Text("RESUME") }
                        } else if (extractorStatus == "downloading" || extractorStatus == "queued") {
                            TextButton(onClick = { context.startService(android.content.Intent(context, ExtractorDownloadService::class.java).setAction(ExtractorDownloadService.ACTION_PAUSE)) }) { Text("PAUSE") }
                        }
                        if (extractorStatus in setOf("failed", "cancelled")) {
                            TextButton(onClick = { context.startService(android.content.Intent(context, ExtractorDownloadService::class.java).setAction(ExtractorDownloadService.ACTION_RESUME)); onRefresh() }) { Text("RETRY") }
                        } else if (extractorStatus in setOf("queued", "downloading", "paused")) {
                            TextButton(onClick = { context.startService(android.content.Intent(context, ExtractorDownloadService::class.java).setAction(ExtractorDownloadService.ACTION_CANCEL)) }) { Text("CANCEL") }
                        }
                    }
                }
            }
        }
        if (queue.length() > 0) {
            Surface(color = Panel, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Waiting queue (${queue.length()})", color = Color.White, fontWeight = FontWeight.SemiBold)
                    for (index in 0 until queue.length()) {
                        Text("${index + 1}. ${queue.optJSONObject(index)?.optString("title", "Queued download") ?: "Queued download"}", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        if (items.isEmpty() && extractorStatus !in setOf("queued", "downloading", "paused", "cancelling")) {
            InfoPanel("No downloads yet", "Your direct-file and extractor downloads will appear here.")
        } else if (items.isNotEmpty()) {
            items.forEach { item ->
                Surface(color = Panel, shape = RoundedCornerShape(15.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(item.status, color = Muted, fontSize = 12.sp)
                        if (item.total > 0) {
                            LinearProgressIndicator(progress = { (item.downloaded.toFloat() / item.total.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = Accent)
                            Text("${(item.downloaded * 100 / item.total).coerceIn(0, 100)}% • ${formatBytes(item.downloaded)} / ${formatBytes(item.total)}", color = Muted, fontSize = 11.sp)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = {
                                val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                                manager.remove(item.id)
                                onRefresh()
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = Muted)
                                Text(if (item.status == "Downloading" || item.status == "Waiting" || item.status == "Paused by Android") "CANCEL" else "DELETE")
                            }
                        }
                    }
                }
            }
        }
        Text("Direct downloads use Android DownloadManager. Extractor downloads run in the background with notification controls.", color = Muted, fontSize = 11.sp)
    }
}

private data class ExtractedFormat(val id: String, val label: String, val downloadable: Boolean, val height: Int, val videoOnly: Boolean = false, val audioOnly: Boolean = false, val bitrate: Double = 0.0, val merge: Boolean = false)

private data class DownloadItem(val id: Long, val name: String, val status: String, val downloaded: Long, val total: Long, val time: Long)

private fun queryDownloads(context: Context): List<DownloadItem> {
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val cursor: Cursor = manager.query(DownloadManager.Query())
    val result = mutableListOf<DownloadItem>()
    cursor.use {
        val idCol = it.getColumnIndex(DownloadManager.COLUMN_ID)
        val titleCol = it.getColumnIndex(DownloadManager.COLUMN_TITLE)
        val statusCol = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
        val downloadedCol = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
        val totalCol = it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
        val timeCol = it.getColumnIndex(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
        while (it.moveToNext()) {
            val status = when (it.getInt(statusCol)) {
                DownloadManager.STATUS_SUCCESSFUL -> "Completed"
                DownloadManager.STATUS_FAILED -> "Failed"
                DownloadManager.STATUS_PAUSED -> "Paused by Android"
                DownloadManager.STATUS_PENDING -> "Waiting"
                DownloadManager.STATUS_RUNNING -> "Downloading"
                else -> "Unknown"
            }
            result += DownloadItem(it.getLong(idCol), it.getString(titleCol) ?: "Download", status, it.getLong(downloadedCol), it.getLong(totalCol), if (timeCol >= 0) it.getLong(timeCol) else 0L)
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

private fun enqueueDirectFile(context: Context, rawUrl: String, folderName: String): Long {
    val parsed = URI(rawUrl)
    val name = fileName(parsed.path)
    val request = DownloadManager.Request(Uri.parse(rawUrl))
        .setTitle(name)
        .setDescription("Downloading with Pk Downloader")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setAllowedOverMetered(true)
        .setAllowedOverRoaming(false)
        .setDestinationInExternalPublicDir(
            Environment.DIRECTORY_DOWNLOADS + "/" + safeFolderName(folderName),
            name
        )
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    return manager.enqueue(request)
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


private fun safeFolderName(value: String): String = value.replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().trim('.').take(60).ifBlank { "Pk Downloader" }
