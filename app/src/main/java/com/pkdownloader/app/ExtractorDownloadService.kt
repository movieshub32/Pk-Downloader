package com.pkdownloader.app

import android.app.*
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class ExtractorDownloadService : Service() {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var running = false
    @Volatile private var progressThread: Thread? = null
    private val prefs by lazy { getSharedPreferences("extractor_download", Context.MODE_PRIVATE) }
    private val dir by lazy { File(filesDir, "extractor-download").apply { mkdirs() } }
    private val progressFile by lazy { File(dir, "progress.json") }
    private val controlFile by lazy { File(dir, "control.txt") }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null && prefs.getString("status", "").orEmpty() !in setOf("downloading", "paused", "queued")) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action ?: ACTION_RESUME) {
            ACTION_START -> {
                val url = intent?.getStringExtra(EXTRA_URL).orEmpty()
                val format = intent?.getStringExtra(EXTRA_FORMAT).orEmpty()
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
                if (url.isBlank() || format.isBlank()) { stopSelf(); return START_NOT_STICKY }
                val template = File(dir, "media-%(ext)s").absolutePath
                val currentStatus = prefs.getString("status", "").orEmpty()
                runCatching { startForeground(NOTIFICATION_ID, notification("Preparing download…", prefs.getInt("progress", 0), running)) }
                if (running || currentStatus == "paused") {
                    enqueue(url, format, title)
                    updateNotification("Added to download queue", prefs.getInt("progress", 0), running)
                } else if (currentStatus == "downloading" || currentStatus == "queued" || currentStatus == "cancelling") {
                    enqueue(url, format, title)
                    controlFile.writeText("")
                    beginDownload()
                } else {
                    prefs.edit().putString("url", url).putString("format", format)
                        .putString("title", title).putString("template", template).putString("status", "queued").apply()
                    controlFile.writeText("")
                    beginDownload()
                }
            }
            ACTION_PAUSE -> controlFile.writeText("pause")
            ACTION_CANCEL -> {
                controlFile.writeText("cancel")
                if (!running) {
                    cleanPartial()
                    prefs.edit().putString("status", "cancelled").apply()
                    addHistory(prefs.getString("title", "Media download").orEmpty(), "Cancelled", prefs.getString("url", "").orEmpty())
                    updateNotification("Download cancelled", 0, false)
                    if (!startNextQueued()) {
                        stopForeground(STOP_FOREGROUND_DETACH)
                        stopSelf()
                    }
                } else {
                    prefs.edit().putString("status", "cancelling").apply()
                    updateNotification("Cancelling download…", 0, false)
                }
            }
            ACTION_RESUME -> {
                if (!running) {
                    controlFile.writeText("")
                    beginDownload()
                }
            }
            ACTION_CLEAR_QUEUE -> {
                prefs.edit().putString("queue", "[]").apply()
                if (running) updateNotification("Waiting queue cleared", prefs.getInt("progress", 0), true) else stopIfIdle()
            }
            ACTION_REMOVE_QUEUED -> {
                val removeIndex = intent?.getIntExtra(EXTRA_QUEUE_INDEX, -1) ?: -1
                val queue = runCatching { org.json.JSONArray(prefs.getString("queue", "[]")) }.getOrElse { org.json.JSONArray() }
                val remaining = org.json.JSONArray()
                for (index in 0 until queue.length()) if (index != removeIndex) remaining.put(queue.getJSONObject(index))
                prefs.edit().putString("queue", remaining.toString()).apply()
                if (running) updateNotification("Queue updated", prefs.getInt("progress", 0), true) else stopIfIdle()
            }
        }
        return START_STICKY
    }

    private fun stopIfIdle() {
        if (!running && prefs.getString("status", "") != "paused") stopSelf()
    }

    private fun beginDownload() {
        if (running) return
        progressThread?.interrupt()
        progressThread = null
        running = true
        runCatching { startForeground(NOTIFICATION_ID, notification("Preparing download…", 0, true)) }
        executor.execute {
            try {
                val url = prefs.getString("url", "").orEmpty()
                val format = prefs.getString("format", "").orEmpty()
                val template = prefs.getString("template", File(dir, "media-%(ext)s").absolutePath).orEmpty()
                prefs.edit().putString("status", "downloading").apply()
                if (!Python.isStarted()) Python.start(AndroidPlatform(applicationContext))
                val module = Python.getInstance().getModule("pk_extractor")
                val mergeParts = format.split(":", limit = 3)
                val downloaded: File
                val mediaTitle: String
                if (mergeParts.size == 3 && mergeParts[0] == "merge") {
                    val videoTemplate = File(dir, "video-stream-%(ext)s").absolutePath
                    val audioTemplate = File(dir, "audio-stream-%(ext)s").absolutePath
                    val videoRaw = module.callAttr("download_format", url, mergeParts[1], videoTemplate, progressFile.absolutePath, controlFile.absolutePath).toString()
                    val videoData = JSONObject(videoRaw)
                    val video = File(videoData.getString("filepath"))
                    val audioRaw = module.callAttr("download_format", url, mergeParts[2], audioTemplate, progressFile.absolutePath, controlFile.absolutePath).toString()
                    val audioData = JSONObject(audioRaw)
                    val audio = File(audioData.getString("filepath"))
                    mediaTitle = videoData.optString("title", "download")
                    val command = controlFile.readText().trim()
                    if (command == "pause") throw RuntimeException("PK_DOWNLOADER_PAUSE")
                    if (command == "cancel") throw RuntimeException("PK_DOWNLOADER_CANCEL")
                    updateNotification("Merging video and audio…", 99, true)
                    prefs.edit().putInt("progress", 99).putString("detail", "Merging video and audio…").apply()
                    val mp4 = File(dir, "merged-output.mp4")
                    val mkv = File(dir, "merged-output.mkv")
                    mp4.delete(); mkv.delete()
                    val mp4Session = FFmpegKit.executeWithArguments(arrayOf("-y", "-i", video.absolutePath, "-i", audio.absolutePath, "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", mp4.absolutePath))
                    downloaded = if (ReturnCode.isSuccess(mp4Session.returnCode) && mp4.exists() && mp4.length() > 0L) mp4 else {
                        val mkvSession = FFmpegKit.executeWithArguments(arrayOf("-y", "-i", video.absolutePath, "-i", audio.absolutePath, "-map", "0:v:0", "-map", "1:a:0", "-c", "copy", mkv.absolutePath))
                        if (!ReturnCode.isSuccess(mkvSession.returnCode) || !mkv.exists() || mkv.length() == 0L) error("Could not merge the selected video and audio streams.")
                        mkv
                    }
                    video.delete(); audio.delete()
                } else {
                    val raw = module.callAttr("download_format", url, format, template, progressFile.absolutePath, controlFile.absolutePath).toString()
                    val data = JSONObject(raw)
                    downloaded = File(data.getString("filepath"))
                    mediaTitle = data.optString("title", "download")
                }
                val finalCommand = if (controlFile.exists()) controlFile.readText().trim() else ""
                if (finalCommand == "pause") throw RuntimeException("PK_DOWNLOADER_PAUSE")
                if (finalCommand == "cancel") {
                    cleanPartial()
                    prefs.edit().putString("status", "cancelled").apply()
                    addHistory(prefs.getString("title", "Media download").orEmpty(), "Cancelled", url)
                    updateNotification("Download cancelled", 0, false)
                } else {
                    if (!downloaded.exists() || downloaded.length() == 0L) error("No downloaded media file was created.")
                    val name = safeName(mediaTitle) + "." + downloaded.extension.ifBlank { "mp4" }
                    publish(downloaded, name)
                    downloaded.delete()
                    prefs.edit().putString("status", "completed").putString("saved_name", name)
                        .putInt("progress", 100).putLong("speed", 0L).putLong("eta", 0L).apply()
                    addHistory(name, "Completed", url)
                    updateNotification("Download complete: $name", 100, false)
                }
            } catch (error: Throwable) {
                val command = runCatching { controlFile.readText().trim() }.getOrDefault("")
                when (command) {
                    "pause" -> {
                        prefs.edit().putString("status", "paused").apply()
                        updateNotification("Paused — tap Resume to continue", prefs.getInt("progress", 0), false)
                    }
                    "cancel" -> {
                        cleanPartial()
                        prefs.edit().putString("status", "cancelled").apply()
                        addHistory(prefs.getString("title", "Media download").orEmpty(), "Cancelled", prefs.getString("url", "").orEmpty())
                        updateNotification("Download cancelled", 0, false)
                    }
                    else -> {
                        cleanPartial()
                        prefs.edit().putString("status", "failed").putString("error", error.message ?: "Unknown error").apply()
                        addHistory(prefs.getString("title", "Media download").orEmpty(), "Failed", prefs.getString("url", "").orEmpty())
                        updateNotification("Download failed: ${error.message ?: "Unknown error"}", 0, false)
                    }
                }
            } finally {
                running = false
                progressThread?.interrupt()
                progressThread = null
                progressFile.delete()
                if (prefs.getString("status", "") != "paused") {
                    if (!startNextQueued()) {
                        stopForeground(STOP_FOREGROUND_DETACH)
                        stopSelf()
                    }
                }
            }
        }
        progressThread = Thread {
            while (running) {
                val data = runCatching { if (progressFile.exists()) JSONObject(progressFile.readText()) else null }.getOrNull()
                if (data != null) {
                    val total = data.optLong("total", 0L)
                    val done = data.optLong("downloaded", 0L)
                    val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 99) else 0
                    val speed = data.optDouble("speed", 0.0).toLong()
                    val eta = data.optLong("eta", 0L)
                    val detail = "Downloading $percent% • ${formatBytes(speed)}/s • ETA ${eta}s"
                    if (running && prefs.getString("status", "") == "downloading") {
                        updateNotification(detail, percent, true)
                        prefs.edit().putInt("progress", percent)
                            .putString("detail", detail).putLong("speed", speed).putLong("eta", eta).apply()
                    }
                }
                try { Thread.sleep(900) } catch (_: InterruptedException) { break }
            }
        }.also { it.name = "PkDownloaderProgress" }
        progressThread?.start()
    }

    private fun addHistory(name: String, status: String, url: String) {
        val old = runCatching { org.json.JSONArray(prefs.getString("history", "[]")) }.getOrElse { org.json.JSONArray() }
        val item = JSONObject().apply {
            put("name", name)
            put("status", status)
            put("url", url)
            put("time", System.currentTimeMillis())
        }
        val updated = org.json.JSONArray().apply {
            put(item)
            for (index in 0 until minOf(old.length(), 99)) put(old.getJSONObject(index))
        }
        prefs.edit().putString("history", updated.toString()).apply()
    }

    private fun enqueue(url: String, format: String, title: String) {
        val queue = runCatching { org.json.JSONArray(prefs.getString("queue", "[]")) }.getOrElse { org.json.JSONArray() }
        queue.put(JSONObject().apply { put("url", url); put("format", format); put("title", title) })
        prefs.edit().putString("queue", queue.toString()).apply()
    }

    private fun startNextQueued(): Boolean {
        val queue = runCatching { org.json.JSONArray(prefs.getString("queue", "[]")) }.getOrElse { org.json.JSONArray() }
        if (queue.length() == 0) return false
        val next = queue.getJSONObject(0)
        val remaining = org.json.JSONArray()
        for (index in 1 until queue.length()) remaining.put(queue.getJSONObject(index))
        val template = File(dir, "media-%(ext)s").absolutePath
        prefs.edit().putString("queue", remaining.toString())
            .putString("url", next.optString("url"))
            .putString("format", next.optString("format"))
            .putString("title", next.optString("title"))
            .putString("template", template)
            .putString("status", "queued").putInt("progress", 0).putLong("speed", 0L).putLong("eta", 0L).apply()
        controlFile.writeText("")
        beginDownload()
        return true
    }

    private fun cleanPartial() {
        dir.listFiles()?.filter {
            it.name.startsWith("media-") || it.name.startsWith("video-stream") ||
                it.name.startsWith("audio-stream") || it.name.startsWith("merged-output")
        }?.forEach { it.delete() }
    }

    private fun publish(file: File, name: String) {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, when (file.extension.lowercase(Locale.ROOT)) {
                    "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "webm" -> "video/webm"; "mkv" -> "video/x-matroska"; else -> "video/mp4"
                })
                val folder = getSharedPreferences("app_settings", Context.MODE_PRIVATE).getString("download_folder", "Pk Downloader").orEmpty()
                    .replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().trim('.').take(60).ifBlank { "Pk Downloader" }
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Cannot create output file.")
            try {
                contentResolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } }
                    ?: error("Cannot write output file.")
                contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Throwable) { contentResolver.delete(uri, null, null); throw e }
        } else {
            val folderName = getSharedPreferences("app_settings", Context.MODE_PRIVATE).getString("download_folder", "Pk Downloader").orEmpty()
                .replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().trim('.').take(60).ifBlank { "Pk Downloader" }
            val folder = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), folderName).apply { mkdirs() }
            file.copyTo(File(folder, name), overwrite = true)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Media downloads", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun notification(text: String, progress: Int, controls: Boolean): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Pk Downloader").setContentText(text)
            .setOnlyAlertOnce(true).setOngoing(controls)
        if (controls) {
            builder.addAction(0, "Pause", actionPending(ACTION_PAUSE, 1))
            builder.addAction(0, "Cancel", actionPending(ACTION_CANCEL, 2))
        } else if (prefs.getString("status", "") == "paused") {
            builder.addAction(0, "Resume", actionPending(ACTION_RESUME, 3))
            builder.addAction(0, "Cancel", actionPending(ACTION_CANCEL, 2))
        }
        if (controls) builder.setProgress(100, progress, progress == 0)
        return builder.build()
    }

    private fun actionPending(action: String, code: Int): PendingIntent {
        val i = Intent(this, ExtractorDownloadService::class.java).setAction(action)
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun updateNotification(text: String, progress: Int, controls: Boolean) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text, progress, controls))
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }

    private fun safeName(value: String) = value.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(100).ifBlank { "Pk-Downloader-media" }
    private fun formatBytes(value: Long): String = if (value < 1024) "$value B" else String.format(Locale.US, "%.1f MB", value / (1024f * 1024f))

    companion object {
        const val ACTION_START = "com.pkdownloader.START"
        const val ACTION_PAUSE = "com.pkdownloader.PAUSE"
        const val ACTION_RESUME = "com.pkdownloader.RESUME"
        const val ACTION_CANCEL = "com.pkdownloader.CANCEL"
        const val ACTION_CLEAR_QUEUE = "com.pkdownloader.CLEAR_QUEUE"
        const val ACTION_REMOVE_QUEUED = "com.pkdownloader.REMOVE_QUEUED"
        const val EXTRA_QUEUE_INDEX = "queue_index"
        const val EXTRA_URL = "url"
        const val EXTRA_FORMAT = "format"
        const val EXTRA_TITLE = "title"
        private const val CHANNEL_ID = "pk_media_downloads"
        private const val NOTIFICATION_ID = 4107
    }
}
