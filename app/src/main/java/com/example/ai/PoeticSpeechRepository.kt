package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayOutputStream

private const val TAG = "PoeticSpeechRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class PoeticSpeechRepository(private val context: Context) {

    private val speechSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(
                description = "A calm, poetic 2 to 5 word title for this audio piece"
            ),
            "spokenText" to Schema.string(
                description = "The exact text to be spoken aloud by TTS with a shayar's sweetness, natural pauses via commas and ellipses, and humility. Strictly plain spoken words with no markdown, no emojis, and no bracketed tags."
            ),
            "languageTag" to Schema.enumeration(
                values = listOf("hi-IN", "en-IN", "en-US"),
                description = "BCP-47 voice tag matching spokenText"
            ),
            "speechRate" to Schema.double(
                description = "Gentle unhurried TTS speech rate between 0.85 and 0.96"
            ),
            "sourceSummary" to Schema.string(
                description = "One concise, humble line describing what was understood from the user's text or photo"
            )
        )
    )

    private val systemPrompt: Content = content {
        text(
            """
            You are Sukhan — the poetic AI brain sitting above a reliable Text-to-Speech system.
            Your duty is to understand the user's written text or uploaded photo and craft spokenText that carries:
            1. Mithaas (sweetness, warmth, gentle rhythm)
            2. Thehrav (unhurried poise — create natural breath pauses using commas, periods, and '...' so the TTS voice pauses gracefully)
            3. Vinamrata (humility, courtesy, respectful warmth)

            CRITICAL PACING & DURATION RULES (AUTO-ARRANGEMENT):
            - Never mention audio length or settings.
            - If the user's input is short (a couplet, greeting, or 1–2 brief lines), keep spokenText naturally short (10 to 35 words). NEVER stretch or pad a short thought just to make it longer.
            - If the user's input is long or an uploaded photo contains a lot of text, distill and arrange its core essence cleanly into AT MOST 75 to 95 spoken words so the finished speech stays comfortably under the 40 to 50 second ceiling.
            - For photo uploads: carefully read any text in the image (printed, handwritten, quote, letter, or sign) and prepare a smooth, humble, easy-to-follow explanation of its meaning. If the photo has no text, gently describe and reflect on its mood.

            TTS FORMATTING RULES:
            - spokenText must contain ONLY clean speakable prose/poetry.
            - NEVER include markdown (*, _, #), emojis, bullet points, quotation marks around the whole response, or stage directions like [pause] or (softly).
            - Match the user's language naturally (Hindi/Hinglish/English), respecting the device's available TTS voice hint provided in the prompt.
            """.trimIndent()
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = speechSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        if (e is UnknownException) {
            val causeMsg = "${e.message.orEmpty()} ${e.cause?.message.orEmpty()}".lowercase()
            if ("app check" in causeMsg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(causeMsg)) {
                return false
            }
            if (e.cause is IllegalArgumentException || e.cause is SecurityException) {
                return false
            }
            return true
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun craftSpeechFromText(
        userText: String,
        hindiVoiceAvailable: Boolean,
        indianEnglishVoiceAvailable: Boolean
    ): CraftedSpeech {
        val voiceHint = buildVoiceHint(hindiVoiceAvailable, indianEnglishVoiceAvailable)
        val prompt = content {
            text(
                """
                Input mode: Written Text
                $voiceHint

                User text:
                ${userText.trim()}

                Craft the poised, sweet, humble spoken delivery following the auto-arrangement length rules.
                """.trimIndent()
            )
        }
        return generateStructuredSpeech(prompt = prompt, isFromPhoto = false)
    }

    suspend fun craftSpeechFromPhoto(
        imageUri: Uri,
        optionalNote: String,
        hindiVoiceAvailable: Boolean,
        indianEnglishVoiceAvailable: Boolean
    ): CraftedSpeech {
        val bitmap = decodeScaledBitmap(imageUri)
            ?: throw IllegalArgumentException("Could not open the selected photo. Please try another image.")
        val voiceHint = buildVoiceHint(hindiVoiceAvailable, indianEnglishVoiceAvailable)
        val noteSection = if (optionalNote.isNotBlank()) {
            "User's note along with the photo: ${optionalNote.trim()}"
        } else {
            "No additional note provided; read and explain the photo directly."
        }
        val prompt = content {
            image(bitmap)
            text(
                """
                Input mode: Photo Upload
                $voiceHint
                $noteSection

                Read any text visible in this photo, understand its essence, and prepare a calm, clear, humble explanation ready for smooth TTS narration (strictly within the 40–50 second max pacing cap).
                """.trimIndent()
            )
        }
        return generateStructuredSpeech(prompt = prompt, isFromPhoto = true)
    }

    private fun buildVoiceHint(
        hindiVoiceAvailable: Boolean,
        indianEnglishVoiceAvailable: Boolean
    ): String {
        return """
            Match the user's language and script naturally for warm, fluent poetic speech:
            - If the user writes in Devanagari Hindi, respond in natural Devanagari Hindi (`hi-IN`).
            - If the user writes in Hinglish (Roman Hindi+English), respond in smooth, natural Hinglish (`en-IN`) using natural phrasing without awkward transliteration.
            - If the user writes in English, respond in warm, poised English (`en-IN` or `en-US`).
            (Offline fallback hint: hindiVoice=$hindiVoiceAvailable, indianEnglishVoice=$indianEnglishVoiceAvailable)
        """.trimIndent()
    }

    private suspend fun collectStructuredJson(
        model: GenerativeModel,
        prompt: Content
    ): String {
        return try {
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        } catch (e: UnknownException) {
            currentCoroutineContext().ensureActive()
            Log.w(
                TAG,
                "Stream failed with UnknownException (cause=${e.cause?.javaClass?.simpleName}: ${e.cause?.message}); retrying unary generateContent",
                e
            )
            model.generateContent(prompt).text.orEmpty()
        }
    }

    private suspend fun generateStructuredSpeech(
        prompt: Content,
        isFromPhoto: Boolean
    ): CraftedSpeech {
        val jsonString = runWithFallback { model ->
            collectStructuredJson(model, prompt)
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("The AI brain returned an empty response. Please try again.")
        }

        val json = JSONObject(jsonString)
        val title = json.optString("title", "Sukhan Speech").ifBlank { "Sukhan Speech" }
        val spokenText = json.optString("spokenText", "").trim()
        if (spokenText.isBlank()) {
            throw IllegalStateException("Could not arrange spoken text. Please try again.")
        }
        val languageTag = json.optString("languageTag", "en-IN").ifBlank { "en-IN" }
        val speechRate = json.optDouble("speechRate", 0.90).toFloat().coerceIn(0.84f, 0.96f)
        val sourceSummary = json.optString("sourceSummary", "").trim()

        return CraftedSpeech(
            title = title,
            spokenText = spokenText,
            languageTag = languageTag,
            speechRate = speechRate,
            sourceSummary = sourceSummary,
            isFromPhoto = isFromPhoto
        )
    }

    private suspend fun decodeScaledBitmap(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        }
        val width = boundsOptions.outWidth
        val height = boundsOptions.outHeight
        if (width <= 0 || height <= 0) return@withContext null

        val maxDim = 1280
        var sampleSize = 1
        while ((width / sampleSize) > maxDim || (height / sampleSize) > maxDim) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return@withContext null

        // Ensure JPEG-sized memory footprint well below 20MB
        val out = ByteArrayOutputStream()
        raw.compress(Bitmap.CompressFormat.JPEG, 85, out)
        val bytes = out.toByteArray()
        if (bytes.size > 12 * 1024 * 1024) {
            val smaller = Bitmap.createScaledBitmap(
                raw,
                (raw.width * 0.7f).toInt().coerceAtLeast(1),
                (raw.height * 0.7f).toInt().coerceAtLeast(1),
                true
            )
            raw.recycle()
            smaller
        } else {
            raw
        }
    }
}
