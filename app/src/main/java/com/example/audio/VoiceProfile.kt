package com.example.audio

enum class VoiceProfile(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val geminiVoiceName: String,
    val pitch: Float,
    val rateMultiplier: Float,
    val preferredSlot: Int
) {
    MEHFIL(
        id = "mehfil",
        displayName = "Mehfil",
        subtitle = "Warm & poised",
        geminiVoiceName = "Kore",
        pitch = 0.96f,
        rateMultiplier = 1.00f,
        preferredSlot = 0
    ),
    SHAYAR(
        id = "shayar",
        displayName = "Shayar",
        subtitle = "Deep & grounded",
        geminiVoiceName = "Charon",
        pitch = 0.84f,
        rateMultiplier = 0.94f,
        preferredSlot = 1
    ),
    NOOR(
        id = "noor",
        displayName = "Noor",
        subtitle = "Soft & tender",
        geminiVoiceName = "Aoede",
        pitch = 1.08f,
        rateMultiplier = 0.97f,
        preferredSlot = 2
    ),
    DASTAAN(
        id = "dastaan",
        displayName = "Dastaan",
        subtitle = "Clear storyteller",
        geminiVoiceName = "Fenrir",
        pitch = 0.92f,
        rateMultiplier = 1.00f,
        preferredSlot = 3
    ),
    GHAZAL(
        id = "ghazal",
        displayName = "Ghazal",
        subtitle = "Slow & serene",
        geminiVoiceName = "Zephyr",
        pitch = 0.90f,
        rateMultiplier = 0.90f,
        preferredSlot = 4
    ),
    KIRAN(
        id = "kiran",
        displayName = "Kiran",
        subtitle = "Crisp & bright",
        geminiVoiceName = "Puck",
        pitch = 1.04f,
        rateMultiplier = 1.04f,
        preferredSlot = 5
    );

    companion object {
        fun fromId(id: String?): VoiceProfile {
            return entries.firstOrNull { it.id == id } ?: MEHFIL
        }
    }
}
