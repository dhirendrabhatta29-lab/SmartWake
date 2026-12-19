package com.smartwake.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import com.smartwake.shared.AlarmSoundCategory
import java.io.File

object AlarmSoundManager {
    private var previewPlayer: MediaPlayer? = null
    private var previewPath: String? = null

    private fun categoryDir(context: Context, category: AlarmSoundCategory): File {
        val dir = File(context.filesDir, "alarm_sounds/${category.name.lowercase()}")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun listSounds(context: Context, category: AlarmSoundCategory): List<File> {
        if (category == AlarmSoundCategory.DEFAULT) return emptyList()
        return categoryDir(context, category)
            .listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    fun importSound(context: Context, category: AlarmSoundCategory, uri: Uri): File? {
        if (category == AlarmSoundCategory.DEFAULT) return null
        val displayName = resolveDisplayName(context, uri)
            .replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            .ifBlank { "alarm_${System.currentTimeMillis()}.mp3" }
        val targetDir = categoryDir(context, category)
        var dest = File(targetDir, displayName)
        if (dest.exists()) {
            val base = dest.nameWithoutExtension
            val ext = dest.extension.ifBlank { "mp3" }
            dest = File(targetDir, "${base}_${System.currentTimeMillis() % 10000}.$ext")
        }
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            if (dest.length() == 0L) {
                dest.delete()
                null
            } else {
                dest
            }
        }.getOrNull()
    }

    fun deleteSound(file: File): Boolean {
        if (previewPath == file.absolutePath) stopPreview()
        return runCatching { file.delete() }.getOrDefault(false)
    }

    fun pickNextSoundForAlarm(context: Context): File? {
        val category = PhoneStorage.loadActiveSoundCategory(context)
        if (category == AlarmSoundCategory.DEFAULT) return null
        val files = listSounds(context, category)
        if (files.isEmpty()) return null

        val cycle = PhoneStorage.isCycleSoundsEnabled(context)
        val idx = PhoneStorage.loadCategorySoundIndex(context, category)
        val safeIdx = idx.coerceIn(0, files.lastIndex)
        val chosen = files[safeIdx]
        if (cycle && files.size > 1) {
            PhoneStorage.saveCategorySoundIndex(context, category, (safeIdx + 1) % files.size)
        }
        return chosen
    }

    fun isPreviewing(file: File): Boolean = previewPath == file.absolutePath && previewPlayer?.isPlaying == true

    fun togglePreview(context: Context, file: File, onCompleteOrStop: () -> Unit) {
        if (isPreviewing(file)) {
            stopPreview()
            onCompleteOrStop()
            return
        }
        stopPreview()
        runCatching {
            previewPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setOnCompletionListener {
                    stopPreview()
                    onCompleteOrStop()
                }
                prepare()
                start()
            }
            previewPath = file.absolutePath
        }.onFailure {
            stopPreview()
            onCompleteOrStop()
        }
    }

    fun stopPreview() {
        runCatching {
            previewPlayer?.stop()
            previewPlayer?.release()
        }
        previewPlayer = null
        previewPath = null
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "sound_${System.currentTimeMillis()}.mp3"
    }
}
