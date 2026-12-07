package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.example.ai.SpeechClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "ClipStorageRepo"

class ClipStorageRepository(private val context: Context) {
    private val indexFile = File(context.filesDir, "sukhan_clips.json")

    suspend fun loadClips(): List<SpeechClip> = withContext(Dispatchers.IO) {
        if (!indexFile.exists()) return@withContext emptyList()
        try {
            val raw = indexFile.readText()
            if (raw.isBlank()) return@withContext emptyList()
            val array = JSONArray(raw)
            val result = mutableListOf<SpeechClip>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val path = obj.getString("audioFilePath")
                if (!File(path).exists()) continue
                result.add(
                    SpeechClip(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        spokenText = obj.getString("spokenText"),
                        sourceSummary = obj.optString("sourceSummary", ""),
                        languageTag = obj.optString("languageTag", "en-IN"),
                        speechRate = obj.optDouble("speechRate", 0.90).toFloat(),
                        voiceName = obj.optString("voiceName", "Mehfil"),
                        audioFilePath = path,
                        durationMs = obj.optLong("durationMs", 1000L),
                        isFromPhoto = obj.optBoolean("isFromPhoto", false),
                        createdAtMillis = obj.optLong("createdAtMillis", 0L)
                    )
                )
            }
            result.sortedByDescending { it.createdAtMillis }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read clips index", e)
            emptyList()
        }
    }

    suspend fun saveClips(clips: List<SpeechClip>) = withContext(Dispatchers.IO) {
        try {
            val array = JSONArray()
            clips.forEach { clip ->
                val obj = JSONObject().apply {
                    put("id", clip.id)
                    put("title", clip.title)
                    put("spokenText", clip.spokenText)
                    put("sourceSummary", clip.sourceSummary)
                    put("languageTag", clip.languageTag)
                    put("speechRate", clip.speechRate.toDouble())
                    put("voiceName", clip.voiceName)
                    put("audioFilePath", clip.audioFilePath)
                    put("durationMs", clip.durationMs)
                    put("isFromPhoto", clip.isFromPhoto)
                    put("createdAtMillis", clip.createdAtMillis)
                }
                array.put(obj)
            }
            indexFile.writeText(array.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to persist clips index", e)
        }
    }

    suspend fun deleteClipFile(clip: SpeechClip) = withContext(Dispatchers.IO) {
        try {
            val file = File(clip.audioFilePath)
            if (file.exists()) {
                file.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not delete clip file", e)
        }
    }

    suspend fun copyAudioToUri(clip: SpeechClip, destinationUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val src = File(clip.audioFilePath)
                if (!src.exists()) return@withContext false
                context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    src.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: return@withContext false
                true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export audio file to URI", e)
                false
            }
        }

    fun buildShareIntent(clip: SpeechClip): Intent {
        val file = File(clip.audioFilePath)
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, clip.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
