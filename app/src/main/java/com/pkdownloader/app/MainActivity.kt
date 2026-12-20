package com.pkdownloader.app

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
    var message by remember { mutableStateOf("Paste a video link to get started.") }
    val site = remember(url) { detectSite(url) }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Page, surface = Panel, onBackground = Color.White, onSurface = Color.White)) {
        Scaffold(containerColor = Page, bottomBar = {
            NavigationBar(containerColor = Panel, contentColor = Color.White) {
                NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Default.Link, null) }, label = { Text("Home") })
                NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Default.Download, null) }, label = { Text("Downloads") })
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
                if (selectedTab == 0) {
                    Surface(color = Panel, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text("Download video", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Text("Paste a supported video URL below. The app will identify the source.", color = Muted, fontSize = 13.sp)
                            OutlinedTextField(value = url, onValueChange = { url = it; message = "Link updated." }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Paste video link here…") }, minLines = 2, shape = RoundedCornerShape(14.dp), trailingIcon = {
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
                                Text("Automatic source detection", color = Muted, fontSize = 12.sp)
                            }
                            Button(onClick = {
                                message = when {
                                    url.isBlank() -> "Please paste a video link first."
                                    !url.startsWith("http://") && !url.startsWith("https://") -> "Please enter a valid http or https URL."
                                    else -> "Link received. Download engine integration is the next build stage."
                                }
                            }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) {
                                Text("SEARCH FORMATS", fontWeight = FontWeight.Bold)
                            }
                            Text(message, color = Muted, fontSize = 12.sp)
                        }
                    }
                    Text("Features planned", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    FeatureRow("Format selection", "Video quality, audio and combined formats")
                    FeatureRow("Background downloads", "Progress notifications and download queue")
                    FeatureRow("Download controls", "Pause, resume, cancel and remove")
                    FeatureRow("Save to device", "Movies and audio saved in Downloads / Gallery")
                    Text("Only download content you own or have permission to save. Some websites restrict downloading.", color = Muted, fontSize = 11.sp)
                } else {
                    Surface(color = Panel, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(when (selectedTab) { 1 -> "Downloads"; 2 -> "History"; else -> "Settings" }, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text("This section will be connected as the download engine and storage manager are added.", color = Muted)
                        }
                    }
                }
            }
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

private fun detectSite(raw: String): String {
    val host = runCatching { java.net.URI(raw.trim()).host?.lowercase() }.getOrNull().orEmpty()
    return when {
        host.contains("youtube.com") || host == "youtu.be" -> "YouTube"
        host.contains("facebook.com") || host == "fb.watch" -> "Facebook"
        host.contains("tiktok.com") -> "TikTok"
        host.contains("instagram.com") -> "Instagram"
        host.isBlank() -> "No link detected"
        else -> "Website / Direct URL"
    }
}
