package com.example.ai

data class CraftedSpeech(
    val title: String,
    val spokenText: String,
    val languageTag: String,
    val speechRate: Float,
    val sourceSummary: String,
    val isFromPhoto: Boolean
)

data class SpeechClip(
    val id: String,
    val title: String,
    val spokenText: String,
    val sourceSummary: String,
    val languageTag: String,
    val speechRate: Float,
    val voiceName: String = "Mehfil",
    val audioFilePath: String,
    val durationMs: Long,
    val isFromPhoto: Boolean,
    val createdAtMillis: Long
)
