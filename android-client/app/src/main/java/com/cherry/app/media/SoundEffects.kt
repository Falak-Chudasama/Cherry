package com.cherry.app.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import com.cherry.app.R
import com.cherry.app.data.local.PreferencesStore

enum class UiSfx { TASK_DONE, FAILED, NOTIFICATION }

enum class TemperamentSfx { HIGH, LOW, PSYCHO }

class SoundEffects(
    private val context: Context,
    private val prefs: PreferencesStore,
) {
    private val pool: SoundPool
    private val loaded = mutableMapOf<UiSfx, Int>()
    private var activePlayer: MediaPlayer? = null

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        pool = SoundPool.Builder()
            .setMaxStreams(3)
            .setAudioAttributes(attrs)
            .build()

        loaded[UiSfx.TASK_DONE] = pool.load(context, R.raw.sfx_task_done_bell, 1)
        loaded[UiSfx.FAILED] = pool.load(context, R.raw.sfx_failed, 1)
        loaded[UiSfx.NOTIFICATION] = pool.load(context, R.raw.sfx_notification, 1)
    }

    fun isTemperamentPlaying(): Boolean = activePlayer != null

    fun playUi(sfx: UiSfx) {
        if (!prefs.soundEnabled.value) return
        if (sfx == UiSfx.TASK_DONE && activePlayer != null) return
        val id = loaded[sfx] ?: return
        val vol = when (sfx) {
            UiSfx.TASK_DONE -> 0.72f
            UiSfx.NOTIFICATION -> 0.70f
            UiSfx.FAILED -> 0.64f
        }
        runCatching { pool.play(id, vol, vol, 1, 0, 1.0f) }
    }

    fun playTemperament(sfx: TemperamentSfx) {
        if (!prefs.soundEnabled.value) return
        val resId = when (sfx) {
            TemperamentSfx.HIGH -> R.raw.sfx_high_temperament
            TemperamentSfx.LOW -> R.raw.sfx_low_temperament
            TemperamentSfx.PSYCHO -> R.raw.sfx_psycho_temperament
        }
        runCatching {
            activePlayer?.release()
            val player = MediaPlayer.create(context, resId) ?: return
            player.setVolume(1.0f, 1.0f)
            player.setOnCompletionListener { mp ->
                runCatching { mp.release() }
                if (activePlayer === mp) activePlayer = null
            }
            activePlayer = player
            player.start()
        }
    }

    fun release() {
        runCatching { activePlayer?.release() }
        activePlayer = null
        runCatching { pool.release() }
    }
}
