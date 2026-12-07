package com.example.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ai.SpeechClip
import com.example.audio.PlaybackState
import com.example.audio.VoiceProfile
import com.example.data.ThemeMode
import com.example.ui.components.EmptyPlayerState
import com.example.ui.components.RecentClipRow
import com.example.ui.components.SukhanAudioPlayerCard
import com.example.ui.components.SukhanInputCard
import com.example.ui.components.VoicePickerSheet

@Composable
fun SukhanScreen(
    viewModel: SukhanViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val selectedVoice by viewModel.selectedVoice.collectAsStateWithLifecycle()
    val previewingVoiceId by viewModel.previewingVoiceId.collectAsStateWithLifecycle()
    val previewLoadingVoiceId by viewModel.previewLoadingVoiceId.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var pendingSaveClip by remember { mutableStateOf<SpeechClip?>(null) }
    var showVoicePicker by remember { mutableStateOf(false) }
    val saveSuccessMsg = stringResource(R.string.save_success)
    val saveErrorMsg = stringResource(R.string.save_error)

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                viewModel.onPhotoSelected(uri)
            }
        }
    )

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/wav"),
        onResult = { destinationUri ->
            val clip = pendingSaveClip
            pendingSaveClip = null
            if (destinationUri != null && clip != null) {
                viewModel.saveClipToUri(clip, destinationUri, saveSuccessMsg, saveErrorMsg)
            }
        }
    )

    LaunchedEffect(uiState.statusNotice) {
        val notice = uiState.statusNotice
        if (!notice.isNullOrBlank()) {
            snackbarHostState.showSnackbar(notice)
            viewModel.clearStatusNotice()
        }
    }

    val startSaveWav: (SpeechClip) -> Unit = { clip ->
        pendingSaveClip = clip
        val sanitizedTitle = clip.title
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "sukhan_audio" }
        createDocumentLauncher.launch("$sanitizedTitle.wav")
    }

    val startShareAudio: (SpeechClip) -> Unit = { clip ->
        val shareIntent = viewModel.buildShareIntent(clip)
        context.startActivity(Intent.createChooser(shareIntent, clip.title))
    }

    val glowColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    val secondaryGlow = MaterialTheme.colorScheme.secondary.copy(alpha = 0.05f)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor, Color.Transparent),
                        center = Offset(size.width * 0.2f, size.height * 0.08f),
                        radius = size.maxDimension * 0.55f
                    ),
                    center = Offset(size.width * 0.2f, size.height * 0.08f),
                    radius = size.maxDimension * 0.55f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondaryGlow, Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.72f),
                        radius = size.maxDimension * 0.5f
                    ),
                    center = Offset(size.width * 0.85f, size.height * 0.72f),
                    radius = size.maxDimension * 0.5f
                )
            },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isWide = maxWidth >= 720.dp

            if (isWide) {
                WideSukhanLayout(
                    uiState = uiState,
                    playbackState = playbackState,
                    themeMode = themeMode,
                    selectedVoice = selectedVoice,
                    onCycleTheme = viewModel::cycleThemeMode,
                    onTextChange = viewModel::onInputTextChanged,
                    onPickPhoto = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onClearPhoto = viewModel::clearPhoto,
                    onOpenVoicePicker = { showVoicePicker = true },
                    onGenerate = viewModel::generateSpeech,
                    onDismissError = viewModel::dismissError,
                    onToggleActivePlayPause = viewModel::toggleActivePlayPause,
                    onSeekTo = viewModel::seekTo,
                    onSaveWav = startSaveWav,
                    onShare = startShareAudio,
                    onSelectAndToggleClip = viewModel::selectAndToggleClip,
                    onDeleteClip = viewModel::deleteClip
                )
            } else {
                CompactSukhanLayout(
                    uiState = uiState,
                    playbackState = playbackState,
                    themeMode = themeMode,
                    selectedVoice = selectedVoice,
                    onCycleTheme = viewModel::cycleThemeMode,
                    onTextChange = viewModel::onInputTextChanged,
                    onPickPhoto = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onClearPhoto = viewModel::clearPhoto,
                    onOpenVoicePicker = { showVoicePicker = true },
                    onGenerate = viewModel::generateSpeech,
                    onDismissError = viewModel::dismissError,
                    onToggleActivePlayPause = viewModel::toggleActivePlayPause,
                    onSeekTo = viewModel::seekTo,
                    onSaveWav = startSaveWav,
                    onShare = startShareAudio,
                    onSelectAndToggleClip = viewModel::selectAndToggleClip,
                    onDeleteClip = viewModel::deleteClip
                )
            }
        }
    }

    if (showVoicePicker) {
        VoicePickerSheet(
            selectedVoice = selectedVoice,
            previewingVoiceId = previewingVoiceId,
            previewLoadingVoiceId = previewLoadingVoiceId,
            onSelectVoice = viewModel::selectVoice,
            onPreviewVoice = viewModel::previewVoice,
            onDismiss = {
                viewModel.stopVoicePreview()
                showVoicePicker = false
            }
        )
    }
}

@Composable
private fun SukhanHeader(
    themeMode: ThemeMode,
    onCycleTheme: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.app_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        val (icon, contentDescRes) = when (themeMode) {
            ThemeMode.DARK -> Icons.Outlined.DarkMode to R.string.theme_mode_dark
            ThemeMode.LIGHT -> Icons.Outlined.LightMode to R.string.theme_mode_light
            ThemeMode.SYSTEM -> Icons.Outlined.BrightnessAuto to R.string.theme_mode_system
        }

        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            IconButton(
                onClick = onCycleTheme,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("theme_toggle_button")
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = stringResource(contentDescRes),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String?,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = message.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text(
                        text = stringResource(R.string.dismiss_error),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactSukhanLayout(
    uiState: SukhanUiState,
    playbackState: PlaybackState,
    themeMode: ThemeMode,
    selectedVoice: VoiceProfile,
    onCycleTheme: () -> Unit,
    onTextChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onClearPhoto: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onGenerate: () -> Unit,
    onDismissError: () -> Unit,
    onToggleActivePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSaveWav: (SpeechClip) -> Unit,
    onShare: (SpeechClip) -> Unit,
    onSelectAndToggleClip: (SpeechClip) -> Unit,
    onDeleteClip: (SpeechClip) -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                SukhanHeader(
                    themeMode = themeMode,
                    onCycleTheme = onCycleTheme
                )
            }

            item {
                Column {
                    SukhanInputCard(
                        inputText = uiState.inputText,
                        selectedPhotoUri = uiState.selectedPhotoUri,
                        selectedVoice = selectedVoice,
                        stage = uiState.stage,
                        onTextChange = onTextChange,
                        onPickPhoto = onPickPhoto,
                        onClearPhoto = onClearPhoto,
                        onOpenVoicePicker = onOpenVoicePicker,
                        onGenerate = onGenerate
                    )
                    ErrorBanner(
                        message = uiState.errorMessage,
                        onDismiss = onDismissError
                    )
                }
            }

            item {
                val active = uiState.activeClip
                if (active != null) {
                    SukhanAudioPlayerCard(
                        clip = active,
                        playbackState = playbackState,
                        onTogglePlayPause = onToggleActivePlayPause,
                        onSeekTo = onSeekTo,
                        onSaveWav = { onSaveWav(active) },
                        onShare = { onShare(active) }
                    )
                } else {
                    EmptyPlayerState()
                }
            }

            if (uiState.clips.size > 1) {
                item {
                    Text(
                        text = stringResource(R.string.recent_speeches_header),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(items = uiState.clips, key = { it.id }) { clip ->
                    val isActive = uiState.activeClip?.id == clip.id
                    val isPlaying = playbackState.activeClipId == clip.id && playbackState.isPlaying
                    RecentClipRow(
                        clip = clip,
                        isActive = isActive,
                        isPlaying = isPlaying,
                        onPlayToggle = { onSelectAndToggleClip(clip) },
                        onSaveWav = { onSaveWav(clip) },
                        onDelete = { onDeleteClip(clip) }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun WideSukhanLayout(
    uiState: SukhanUiState,
    playbackState: PlaybackState,
    themeMode: ThemeMode,
    selectedVoice: VoiceProfile,
    onCycleTheme: () -> Unit,
    onTextChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onClearPhoto: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onGenerate: () -> Unit,
    onDismissError: () -> Unit,
    onToggleActivePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSaveWav: (SpeechClip) -> Unit,
    onShare: (SpeechClip) -> Unit,
    onSelectAndToggleClip: (SpeechClip) -> Unit,
    onDeleteClip: (SpeechClip) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp)
    ) {
        SukhanHeader(
            themeMode = themeMode,
            onCycleTheme = onCycleTheme
        )

        Spacer(modifier = Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                SukhanInputCard(
                    inputText = uiState.inputText,
                    selectedPhotoUri = uiState.selectedPhotoUri,
                    selectedVoice = selectedVoice,
                    stage = uiState.stage,
                    onTextChange = onTextChange,
                    onPickPhoto = onPickPhoto,
                    onClearPhoto = onClearPhoto,
                    onOpenVoicePicker = onOpenVoicePicker,
                    onGenerate = onGenerate
                )
                ErrorBanner(
                    message = uiState.errorMessage,
                    onDismiss = onDismissError
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    val active = uiState.activeClip
                    if (active != null) {
                        SukhanAudioPlayerCard(
                            clip = active,
                            playbackState = playbackState,
                            onTogglePlayPause = onToggleActivePlayPause,
                            onSeekTo = onSeekTo,
                            onSaveWav = { onSaveWav(active) },
                            onShare = { onShare(active) }
                        )
                    } else {
                        EmptyPlayerState()
                    }
                }

                if (uiState.clips.size > 1) {
                    item {
                        Text(
                            text = stringResource(R.string.recent_speeches_header),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    items(items = uiState.clips, key = { it.id }) { clip ->
                        val isActive = uiState.activeClip?.id == clip.id
                        val isPlaying = playbackState.activeClipId == clip.id && playbackState.isPlaying
                        RecentClipRow(
                            clip = clip,
                            isActive = isActive,
                            isPlaying = isPlaying,
                            onPlayToggle = { onSelectAndToggleClip(clip) },
                            onSaveWav = { onSaveWav(clip) },
                            onDelete = { onDeleteClip(clip) }
                        )
                    }
                }
            }
        }
    }
}
