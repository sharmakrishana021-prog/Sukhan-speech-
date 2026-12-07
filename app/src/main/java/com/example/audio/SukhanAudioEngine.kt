package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.ai.CraftedSpeech
import com.example.ai.NeuralTtsRepository
import com.example.ai.SpeechClip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "SukhanAudioEngine"
private const val MAX_AUDIO_DURATION_MS = 50_000L

data class PlaybackState(
    val activeClipId: String? = null,
    val isPlaying: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L
)

data class VoiceAvailability(
    val hindiAvailable: Boolean,
    val indianEnglishAvailable: Boolean
)

class SukhanAudioEngine(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val audioDir = File(appContext.filesDir, "sukhan_audio").apply { mkdirs() }
    private val previewCacheDir = File(appContext.cacheDir, "voice_previews").apply { mkdirs() }
    private val neuralTts = NeuralTtsRepository()
    private val synthMutex = Mutex()
    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Result<Unit>>>()

    private var tts: TextToSpeech? = null
    private var initDeferred = CompletableDeferred<Boolean>()

    private var mediaPlayer: MediaPlayer? = null
    private var previewPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private val _previewingVoiceId = MutableStateFlow<String?>(null)
    val previewingVoiceId: StateFlow<String?> = _previewingVoiceId.asStateFlow()

    private val _previewLoadingVoiceId = MutableStateFlow<String?>(null)
    val previewLoadingVoiceId: StateFlow<String?> = _previewLoadingVoiceId.asStateFlow()

    init {
        initializeTts()
    }

    private fun initializeTts() {
        tts = TextToSpeech(appContext) { status ->
            val ok = status == TextToSpeech.SUCCESS
            if (ok) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let { id ->
                            if (id.startsWith("preview_")) {
                                _previewingVoiceId.value = null
                            } else {
                                pendingUtterances.remove(id)?.complete(Result.success(Unit))
                            }
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        utteranceId?.let { id ->
                            if (id.startsWith("preview_")) {
                                _previewingVoiceId.value = null
                            } else {
                                pendingUtterances.remove(id)?.complete(
                                    Result.failure(IllegalStateException("TTS synthesis failed."))
                                )
                            }
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        utteranceId?.let { id ->
                            if (id.startsWith("preview_")) {
                                _previewingVoiceId.value = null
                            } else {
                                pendingUtterances.remove(id)?.complete(
                                    Result.failure(IllegalStateException("TTS synthesis error ($errorCode)."))
                                )
                            }
                        }
                    }
                })
            } else {
                Log.e(TAG, "TextToSpeech initialization failed with status=$status")
            }
            if (!initDeferred.isCompleted) {
                initDeferred.complete(ok)
            }
        }
    }

    suspend fun getVoiceAvailability(): VoiceAvailability {
        val ready = awaitTtsReady()
        val engine = tts
        if (!ready || engine == null) {
            return VoiceAvailability(hindiAvailable = false, indianEnglishAvailable = false)
        }
        return withContext(Dispatchers.Main) {
            val hindi = engine.isLanguageAvailable(Locale.forLanguageTag("hi-IN")) >= TextToSpeech.LANG_AVAILABLE
            val enIn = engine.isLanguageAvailable(Locale.forLanguageTag("en-IN")) >= TextToSpeech.LANG_AVAILABLE
            VoiceAvailability(hindiAvailable = hindi, indianEnglishAvailable = enIn)
        }
    }

    private suspend fun awaitTtsReady(): Boolean {
        return withTimeoutOrNull(10_000L) { initDeferred.await() } ?: false
    }

    suspend fun previewVoice(voiceProfile: VoiceProfile) {
        stopInternal()
        stopPreviewInternal()

        val cachedPreview = File(previewCacheDir, "preview_v2_${voiceProfile.id}.wav")
        if (cachedPreview.exists() && cachedPreview.length() > 44L) {
            playPreviewFile(cachedPreview, voiceProfile)
            return
        }

        _previewLoadingVoiceId.value = voiceProfile.id
        val sampleLine = "Aadaab... main ${voiceProfile.displayName} hoon. Aaiye, sukoon aur thehrav ke saath sunte hain."
        val tempPreview = File(previewCacheDir, "tmp_${voiceProfile.id}_${System.currentTimeMillis()}.wav")
        val neuralReady = try {
            val ok = neuralTts.synthesizeToWav(sampleLine, voiceProfile, tempPreview)
            if (ok && tempPreview.exists() && tempPreview.length() > 44L) {
                if (!tempPreview.renameTo(cachedPreview)) {
                    tempPreview.copyTo(cachedPreview, overwrite = true)
                    tempPreview.delete()
                }
                true
            } else {
                tempPreview.delete()
                false
            }
        } catch (e: CancellationException) {
            tempPreview.delete()
            _previewLoadingVoiceId.value = null
            throw e
        } catch (e: Exception) {
            tempPreview.delete()
            Log.w(TAG, "Neural voice preview unavailable, using device TTS preview", e)
            false
        }
        _previewLoadingVoiceId.value = null

        if (neuralReady && cachedPreview.exists() && cachedPreview.length() > 44L) {
            playPreviewFile(cachedPreview, voiceProfile)
            return
        }

        val ready = awaitTtsReady()
        val engine = tts
        if (!ready || engine == null) return

        withContext(Dispatchers.Main) {
            val availability = getVoiceAvailability()
            val preferredTag = when {
                availability.hindiAvailable -> "hi-IN"
                availability.indianEnglishAvailable -> "en-IN"
                else -> "en-US"
            }
            val locale = resolveBestLocale(engine, preferredTag)
            applyVoiceProfile(engine, locale, voiceProfile, baseRate = 0.90f)

            val fallbackSample = if (locale.language == "hi") {
                "नमस्ते, मैं सुखन हूँ, आइए सुकून से सुनते हैं।"
            } else {
                "Hello, I am ${voiceProfile.displayName}, listening with calm and poise."
            }

            val utteranceId = "preview_${voiceProfile.id}_${System.currentTimeMillis()}"
            _previewingVoiceId.value = voiceProfile.id
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            val result = engine.speak(fallbackSample, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                _previewingVoiceId.value = null
            }
        }
    }

    private fun playPreviewFile(file: File, voiceProfile: VoiceProfile) {
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(file.absolutePath)
                prepare()
                setOnCompletionListener {
                    _previewingVoiceId.value = null
                    try {
                        release()
                    } catch (_: Exception) {
                    }
                    if (previewPlayer === this) {
                        previewPlayer = null
                    }
                }
                start()
            }
            previewPlayer = player
            _previewingVoiceId.value = voiceProfile.id
        } catch (e: Exception) {
            Log.w(TAG, "Failed to play neural preview WAV", e)
            _previewingVoiceId.value = null
        }
    }

    fun stopPreview() {
        stopPreviewInternal()
    }

    private fun stopPreviewInternal() {
        _previewLoadingVoiceId.value = null
        _previewingVoiceId.value = null
        try {
            previewPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            previewPlayer?.release()
        } catch (_: Exception) {
        }
        previewPlayer = null
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    suspend fun synthesizeSpeech(
        crafted: CraftedSpeech,
        voiceProfile: VoiceProfile
    ): SpeechClip = synthMutex.withLock {
        stopPreviewInternal()

        val clipId = UUID.randomUUID().toString()
        val outputFile = File(audioDir, "sukhan_${System.currentTimeMillis()}_$clipId.wav")
        var effectiveRate = crafted.speechRate.coerceIn(0.84f, 0.96f)

        // Primary: Studio-smooth neural voice via Firebase AI Logic (gemini-3.1-flash-tts-preview)
        val neuralSucceeded = try {
            neuralTts.synthesizeToWav(crafted.spokenText, voiceProfile, outputFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Neural TTS failed, falling back to reliable device TextToSpeech", e)
            false
        }

        if (!neuralSucceeded || !outputFile.exists() || outputFile.length() <= 44L) {
            // Reliable fallback: polished on-device TextToSpeech engine
            val ready = awaitTtsReady()
            val engine = tts
            if (!ready || engine == null) {
                throw IllegalStateException("Voice synthesis is unavailable right now. Please check your connection or device TTS.")
            }

            val smoothFallbackText = smoothTextForDeviceTts(crafted.spokenText)
            synthesizeInternal(
                engine = engine,
                text = smoothFallbackText,
                preferredLanguageTag = crafted.languageTag,
                voiceProfile = voiceProfile,
                speechRate = effectiveRate,
                outputFile = outputFile
            )

            var deviceDurationMs = readDurationMs(outputFile)
            if (deviceDurationMs > MAX_AUDIO_DURATION_MS) {
                val scaleFactor = deviceDurationMs.toFloat() / 47_500f
                effectiveRate = (effectiveRate * scaleFactor).coerceIn(0.92f, 1.14f)
                synthesizeInternal(
                    engine = engine,
                    text = smoothFallbackText,
                    preferredLanguageTag = crafted.languageTag,
                    voiceProfile = voiceProfile,
                    speechRate = effectiveRate,
                    outputFile = outputFile
                )
            }
        }

        val durationMs = readDurationMs(outputFile).coerceAtLeast(1000L)

        SpeechClip(
            id = clipId,
            title = crafted.title,
            spokenText = crafted.spokenText,
            sourceSummary = crafted.sourceSummary,
            languageTag = crafted.languageTag,
            speechRate = effectiveRate,
            voiceName = voiceProfile.displayName,
            audioFilePath = outputFile.absolutePath,
            durationMs = durationMs,
            isFromPhoto = crafted.isFromPhoto,
            createdAtMillis = System.currentTimeMillis()
        )
    }

    private fun smoothTextForDeviceTts(text: String): String {
        return text
            .replace("...", ", ")
            .replace("…", ", ")
            .replace("—", ", ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private suspend fun synthesizeInternal(
        engine: TextToSpeech,
        text: String,
        preferredLanguageTag: String,
        voiceProfile: VoiceProfile,
        speechRate: Float,
        outputFile: File
    ) {
        val utteranceId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Result<Unit>>()
        pendingUtterances[utteranceId] = deferred

        withContext(Dispatchers.Main) {
            val locale = resolveBestLocale(engine, preferredLanguageTag)
            applyVoiceProfile(engine, locale, voiceProfile, speechRate)

            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            val result = engine.synthesizeToFile(text, params, outputFile, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                pendingUtterances.remove(utteranceId)
                deferred.complete(
                    Result.failure(IllegalStateException("Could not start TTS audio synthesis."))
                )
            }
        }

        val outcome = withTimeoutOrNull(35_000L) { deferred.await() }
        pendingUtterances.remove(utteranceId)

        if (outcome == null) {
            throw IllegalStateException("Audio synthesis timed out. Please try shorter text.")
        }
        outcome.getOrThrow()

        if (!outputFile.exists() || outputFile.length() <= 44L) {
            throw IllegalStateException("Synthesized audio file was empty. Check device TTS voice data.")
        }
    }

    private fun applyVoiceProfile(
        engine: TextToSpeech,
        locale: Locale,
        voiceProfile: VoiceProfile,
        baseRate: Float
    ) {
        engine.language = locale
        try {
            val allVoices = engine.voices
                ?.filter { !it.isNetworkConnectionRequired && it.quality >= android.speech.tts.Voice.QUALITY_NORMAL }
                .orEmpty()
            val exactCountryVoices = allVoices
                .filter {
                    it.locale.language.equals(locale.language, ignoreCase = true) &&
                        it.locale.country.equals(locale.country, ignoreCase = true)
                }
                .sortedWith(
                    compareByDescending<android.speech.tts.Voice> { it.quality }
                        .thenBy { it.latency }
                        .thenBy { it.name }
                )
            val languageVoices = if (exactCountryVoices.isNotEmpty()) {
                exactCountryVoices
            } else {
                allVoices
                    .filter { it.locale.language.equals(locale.language, ignoreCase = true) }
                    .sortedWith(
                        compareByDescending<android.speech.tts.Voice> { it.quality }
                            .thenBy { it.latency }
                            .thenBy { it.name }
                    )
            }
            if (languageVoices.isNotEmpty()) {
                val chosen = languageVoices[voiceProfile.preferredSlot % languageVoices.size]
                engine.voice = chosen
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to query device TTS voices; using default locale voice", e)
        }
        engine.setPitch(voiceProfile.pitch)
        engine.setSpeechRate((baseRate * voiceProfile.rateMultiplier).coerceIn(0.78f, 1.14f))
    }

    private fun resolveBestLocale(engine: TextToSpeech, preferredTag: String): Locale {
        val candidates = listOf(
            Locale.forLanguageTag(preferredTag),
            Locale.forLanguageTag("en-IN"),
            Locale.US,
            Locale.getDefault()
        )
        for (candidate in candidates) {
            val availability = engine.isLanguageAvailable(candidate)
            if (availability >= TextToSpeech.LANG_AVAILABLE) {
                return candidate
            }
        }
        return Locale.getDefault()
    }

    private suspend fun readDurationMs(file: File): Long = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val raw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            raw?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            Log.w(TAG, "Failed to extract WAV duration", e)
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    fun playClip(clip: SpeechClip) {
        val file = File(clip.audioFilePath)
        if (!file.exists()) {
            Log.w(TAG, "Audio file missing at ${clip.audioFilePath}")
            return
        }

        if (_playbackState.value.activeClipId == clip.id && mediaPlayer != null) {
            val player = mediaPlayer!!
            if (!player.isPlaying) {
                player.start()
                startProgressUpdates(clip.id)
            }
            return
        }

        stopInternal()

        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(file.absolutePath)
                prepare()
                setOnCompletionListener {
                    progressJob?.cancel()
                    _playbackState.value = _playbackState.value.copy(
                        isPlaying = false,
                        currentPositionMs = 0L
                    )
                    try {
                        seekTo(0)
                    } catch (_: Exception) {
                    }
                }
                start()
            }
            mediaPlayer = player
            val duration = player.duration.toLong().coerceAtLeast(clip.durationMs)
            _playbackState.value = PlaybackState(
                activeClipId = clip.id,
                isPlaying = true,
                currentPositionMs = 0L,
                durationMs = duration
            )
            startProgressUpdates(clip.id)
        } catch (e: Exception) {
            Log.e(TAG, "MediaPlayer failed to play clip", e)
            stopInternal()
        }
    }

    fun togglePlayPause(clip: SpeechClip) {
        val current = _playbackState.value
        val player = mediaPlayer
        if (current.activeClipId == clip.id && player != null) {
            if (player.isPlaying) {
                player.pause()
                progressJob?.cancel()
                _playbackState.value = current.copy(
                    isPlaying = false,
                    currentPositionMs = player.currentPosition.toLong()
                )
            } else {
                player.start()
                startProgressUpdates(clip.id)
            }
        } else {
            playClip(clip)
        }
    }

    fun seekTo(positionMs: Long) {
        val player = mediaPlayer ?: return
        val clamped = positionMs.coerceIn(0L, player.duration.toLong().coerceAtLeast(0L))
        player.seekTo(clamped.toInt())
        _playbackState.value = _playbackState.value.copy(currentPositionMs = clamped)
    }

    fun stopIfActive(clipId: String) {
        if (_playbackState.value.activeClipId == clipId) {
            stopInternal()
        }
    }

    private fun startProgressUpdates(clipId: String) {
        progressJob?.cancel()
        progressJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                val player = mediaPlayer
                if (player == null || !player.isPlaying) break
                _playbackState.value = PlaybackState(
                    activeClipId = clipId,
                    isPlaying = true,
                    currentPositionMs = player.currentPosition.toLong(),
                    durationMs = player.duration.toLong().coerceAtLeast(1L)
                )
                delay(100L)
            }
        }
    }

    private fun stopInternal() {
        progressJob?.cancel()
        progressJob = null
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        _playbackState.value = PlaybackState()
    }

    fun release() {
        stopInternal()
        pendingUtterances.values.forEach { it.cancel() }
        pendingUtterances.clear()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
