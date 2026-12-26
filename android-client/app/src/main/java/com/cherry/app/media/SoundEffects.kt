package com.cherry.app.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import com.cherry.app.R
import com.cherry.app.data.local.PreferencesStore

enum class UiSfx { ENTER, BACK, FAILED, NAV, NOTIFICATION, SCROLL }

enum class TemperamentSfx { HIGH, LOW, ROGUE }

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
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()

        loaded[UiSfx.ENTER] = pool.load(context, R.raw.sfx_enter, 1)
        loaded[UiSfx.BACK] = pool.load(context, R.raw.sfx_back, 1)
        loaded[UiSfx.FAILED] = pool.load(context, R.raw.sfx_failed, 1)
        loaded[UiSfx.NAV] = pool.load(context, R.raw.sfx_nav, 1)
        loaded[UiSfx.NOTIFICATION] = pool.load(context, R.raw.sfx_notification, 1)
        loaded[UiSfx.SCROLL] = pool.load(context, R.raw.sfx_scroll, 1)
    }

    fun playUi(sfx: UiSfx) {
        if (!prefs.soundEnabled.value) return
        val id = loaded[sfx] ?: return
        runCatching { pool.play(id, 0.85f, 0.85f, 1, 0, 1.0f) }
    }

    fun playTemperament(sfx: TemperamentSfx) {
        if (!prefs.soundEnabled.value) return
        val resId = when (sfx) {
            TemperamentSfx.HIGH -> R.raw.sfx_high_temperament
            TemperamentSfx.LOW -> R.raw.sfx_low_temperament
            TemperamentSfx.ROGUE -> R.raw.sfx_rogue_temperament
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
