package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.PoeticSpeechRepository
import com.example.ai.SpeechClip
import com.example.audio.PlaybackState
import com.example.audio.SukhanAudioEngine
import com.example.audio.VoiceProfile
import com.example.data.ClipStorageRepository
import com.example.data.ThemeMode
import com.example.data.ThemePreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "SukhanViewModel"

enum class GenerationStage {
    IDLE,
    CRAFTING_AI,
    SYNTHESIZING_TTS
}

data class SukhanUiState(
    val inputText: String = "",
    val selectedPhotoUri: Uri? = null,
    val stage: GenerationStage = GenerationStage.IDLE,
    val errorMessage: String? = null,
    val activeClip: SpeechClip? = null,
    val clips: List<SpeechClip> = emptyList(),
    val statusNotice: String? = null
) {
    val isBusy: Boolean get() = stage != GenerationStage.IDLE
    val canGenerate: Boolean get() = !isBusy && (inputText.isNotBlank() || selectedPhotoUri != null)
}

class SukhanViewModel(application: Application) : AndroidViewModel(application) {
    private val themePreferences = ThemePreferences(application)
    private val speechRepository = PoeticSpeechRepository(application)
    private val clipStorage = ClipStorageRepository(application)
    private val audioEngine = SukhanAudioEngine(application, viewModelScope)

    val themeMode: StateFlow<ThemeMode> = themePreferences.themeMode.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ThemeMode.DARK
    )

    val selectedVoice: StateFlow<VoiceProfile> = themePreferences.voiceProfile.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = VoiceProfile.MEHFIL
    )

    val previewingVoiceId: StateFlow<String?> = audioEngine.previewingVoiceId

    val previewLoadingVoiceId: StateFlow<String?> = audioEngine.previewLoadingVoiceId

    val playbackState: StateFlow<PlaybackState> = audioEngine.playbackState

    private var previewJob: Job? = null

    private val _uiState = MutableStateFlow(SukhanUiState())
    val uiState: StateFlow<SukhanUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val savedClips = clipStorage.loadClips()
            _uiState.update { state ->
                state.copy(
                    clips = savedClips,
                    activeClip = savedClips.firstOrNull()
                )
            }
        }
    }

    fun onInputTextChanged(text: String) {
        _uiState.update { it.copy(inputText = text, errorMessage = null) }
    }

    fun onPhotoSelected(uri: Uri?) {
        _uiState.update { it.copy(selectedPhotoUri = uri, errorMessage = null) }
    }

    fun clearPhoto() {
        _uiState.update { it.copy(selectedPhotoUri = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun clearStatusNotice() {
        _uiState.update { it.copy(statusNotice = null) }
    }

    fun cycleThemeMode() {
        val next = when (themeMode.value) {
            ThemeMode.DARK -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.SYSTEM
            ThemeMode.SYSTEM -> ThemeMode.DARK
        }
        viewModelScope.launch {
            themePreferences.setThemeMode(next)
        }
    }

    fun selectVoice(profile: VoiceProfile) {
        viewModelScope.launch {
            themePreferences.setVoiceProfile(profile)
        }
    }

    fun previewVoice(profile: VoiceProfile) {
        val wasActive = previewingVoiceId.value == profile.id || previewLoadingVoiceId.value == profile.id
        previewJob?.cancel()
        previewJob = null
        if (wasActive) {
            audioEngine.stopPreview()
            return
        }
        previewJob = viewModelScope.launch {
            audioEngine.previewVoice(profile)
        }
    }

    fun stopVoicePreview() {
        previewJob?.cancel()
        previewJob = null
        audioEngine.stopPreview()
    }

    fun generateSpeech() {
        val current = _uiState.value
        if (!current.canGenerate) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    stage = GenerationStage.CRAFTING_AI,
                    errorMessage = null,
                    statusNotice = null
                )
            }
            try {
                val voiceAvailability = audioEngine.getVoiceAvailability()
                val photoUri = current.selectedPhotoUri
                val crafted = if (photoUri != null) {
                    speechRepository.craftSpeechFromPhoto(
                        imageUri = photoUri,
                        optionalNote = current.inputText,
                        hindiVoiceAvailable = voiceAvailability.hindiAvailable,
                        indianEnglishVoiceAvailable = voiceAvailability.indianEnglishAvailable
                    )
                } else {
                    speechRepository.craftSpeechFromText(
                        userText = current.inputText,
                        hindiVoiceAvailable = voiceAvailability.hindiAvailable,
                        indianEnglishVoiceAvailable = voiceAvailability.indianEnglishAvailable
                    )
                }

                _uiState.update { it.copy(stage = GenerationStage.SYNTHESIZING_TTS) }

                val clip = audioEngine.synthesizeSpeech(crafted, selectedVoice.value)
                val updatedClips = listOf(clip) + _uiState.value.clips
                clipStorage.saveClips(updatedClips)

                _uiState.update {
                    it.copy(
                        stage = GenerationStage.IDLE,
                        activeClip = clip,
                        clips = updatedClips,
                        inputText = "",
                        selectedPhotoUri = null
                    )
                }
                audioEngine.playClip(clip)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Speech generation timed out", e)
                _uiState.update {
                    it.copy(
                        stage = GenerationStage.IDLE,
                        errorMessage = "Request timed out. Please check your connection and try again."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "Failed to generate poetic speech: ${e.javaClass.simpleName}, cause=${e.cause?.javaClass?.name}: ${e.cause?.message}",
                    e
                )
                _uiState.update {
                    it.copy(
                        stage = GenerationStage.IDLE,
                        errorMessage = formatAiError(e)
                    )
                }
            }
        }
    }

    fun selectAndToggleClip(clip: SpeechClip) {
        _uiState.update { it.copy(activeClip = clip) }
        audioEngine.togglePlayPause(clip)
    }

    fun toggleActivePlayPause() {
        val clip = _uiState.value.activeClip ?: return
        audioEngine.togglePlayPause(clip)
    }

    fun seekTo(positionMs: Long) {
        audioEngine.seekTo(positionMs)
    }

    fun deleteClip(clip: SpeechClip) {
        viewModelScope.launch {
            audioEngine.stopIfActive(clip.id)
            clipStorage.deleteClipFile(clip)
            val remaining = _uiState.value.clips.filterNot { it.id == clip.id }
            clipStorage.saveClips(remaining)
            _uiState.update { state ->
                val nextActive = if (state.activeClip?.id == clip.id) {
                    remaining.firstOrNull()
                } else {
                    state.activeClip
                }
                state.copy(clips = remaining, activeClip = nextActive)
            }
        }
    }

    fun saveClipToUri(clip: SpeechClip, destinationUri: Uri, successMsg: String, failMsg: String) {
        viewModelScope.launch {
            val saved = clipStorage.copyAudioToUri(clip, destinationUri)
            _uiState.update {
                it.copy(statusNotice = if (saved) successMsg else failMsg)
            }
        }
    }

    fun buildShareIntent(clip: SpeechClip): Intent {
        return clipStorage.buildShareIntent(clip)
    }

    private fun formatAiError(e: Exception): String {
        val rootCause = generateSequence<Throwable>(e) { it.cause }.lastOrNull()
        return when {
            rootCause is java.net.UnknownHostException || rootCause is java.net.ConnectException ->
                "Unable to reach the AI service. Please check your internet connection."
            rootCause is java.net.SocketTimeoutException ->
                "The connection timed out. Please try again."
            e is com.google.firebase.ai.type.UnknownException && rootCause != null && rootCause !== e ->
                "AI service error (${rootCause.javaClass.simpleName}): ${rootCause.localizedMessage ?: "Please try again."}"
            else ->
                e.localizedMessage ?: "Something went wrong while crafting audio."
        }
    }

    override fun onCleared() {
        super.onCleared()
        audioEngine.release()
    }
}
