package com.example.ai

import android.util.Log
import com.example.audio.VoiceProfile
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "NeuralTtsRepo"
private const val TTS_TIMEOUT_MS = 30_000L
private const val DEFAULT_SAMPLE_RATE = 24_000

class NeuralTtsRepository {

    @OptIn(PublicPreviewAPI::class)
    private fun createTtsModel(voiceProfile: VoiceProfile): GenerativeModel {
        return Firebase.ai.generativeModel(
            modelName = "gemini-3.1-flash-tts-preview",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.AUDIO)
                speechConfig = SpeechConfig(
                    voice = Voice(voiceProfile.geminiVoiceName)
                )
            }
        )
    }

    suspend fun synthesizeToWav(
        text: String,
        voiceProfile: VoiceProfile,
        outputFile: File
    ): Boolean {
        val model = createTtsModel(voiceProfile)
        return withTimeout(TTS_TIMEOUT_MS) {
            val audioChunks = ByteArrayOutputStream()
            var detectedMimeType = "audio/L16;codec=pcm;rate=$DEFAULT_SAMPLE_RATE"

            try {
                model.generateContentStream(text).collect { chunk ->
                    val mime = appendAudioParts(chunk, audioChunks)
                    if (!mime.isNullOrBlank()) {
                        detectedMimeType = mime
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnknownException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Neural TTS stream failed (${e.cause?.message}); trying unary generateContent", e)
                audioChunks.reset()
                val response = model.generateContent(text)
                val mime = appendAudioParts(response, audioChunks)
                if (!mime.isNullOrBlank()) {
                    detectedMimeType = mime
                }
            }

            val rawBytes = audioChunks.toByteArray()
            if (rawBytes.isEmpty()) {
                return@withTimeout false
            }

            writeWavFile(rawBytes, detectedMimeType, outputFile)
            outputFile.exists() && outputFile.length() > 44L
        }
    }

    private fun appendAudioParts(
        response: GenerateContentResponse,
        out: ByteArrayOutputStream
    ): String? {
        var lastMime: String? = null
        response.inlineDataParts.forEach { part ->
            if (part.mimeType.startsWith("audio/", ignoreCase = true) && part.inlineData.isNotEmpty()) {
                out.write(part.inlineData)
                lastMime = part.mimeType
            }
        }
        return lastMime
    }

    private suspend fun writeWavFile(
        audioData: ByteArray,
        mimeType: String,
        outputFile: File
    ) = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        if (mimeType.contains("wav", ignoreCase = true) && hasRiffHeader(audioData)) {
            FileOutputStream(outputFile).use { fos ->
                fos.write(audioData)
            }
            return@withContext
        }

        val sampleRate = extractSampleRate(mimeType)
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val dataSize = audioData.size
        val chunkSize = 36 + dataSize

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM subchunk size
            putShort(1.toShort()) // AudioFormat = 1 (PCM)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }.array()

        FileOutputStream(outputFile).use { fos ->
            fos.write(header)
            fos.write(audioData)
        }
    }

    private fun hasRiffHeader(bytes: ByteArray): Boolean {
        return bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
    }

    private fun extractSampleRate(mimeType: String): Int {
        val match = Regex("rate=(\\d+)", RegexOption.IGNORE_CASE).find(mimeType)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(8000, 48000)
            ?: DEFAULT_SAMPLE_RATE
    }
}
