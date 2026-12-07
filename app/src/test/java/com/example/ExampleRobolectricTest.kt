package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.audio.VoiceProfile
import com.example.ui.components.formatDuration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Sukhan", appName)
    }

    @Test
    fun `format duration renders minutes and seconds cleanly`() {
        assertEquals("0:00", formatDuration(0L))
        assertEquals("0:48", formatDuration(48_000L))
        assertEquals("1:05", formatDuration(65_000L))
    }

    @Test
    fun `six curated voice profiles resolve by id`() {
        assertEquals(6, VoiceProfile.entries.size)
        val neuralVoices = VoiceProfile.entries.map { it.geminiVoiceName }.toSet()
        assertEquals(6, neuralVoices.size)
        VoiceProfile.entries.forEach { profile ->
            assertEquals(profile, VoiceProfile.fromId(profile.id))
            assertEquals(false, profile.geminiVoiceName.isBlank())
        }
        assertEquals(VoiceProfile.MEHFIL, VoiceProfile.fromId("unknown"))
    }
}
