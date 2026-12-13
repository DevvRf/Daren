package com.gamespace.app

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock

/** Short, low-volume UI confirmation sound used only by Home screen controls. */
object HomeButtonSfx {
    @Volatile private var pool: SoundPool? = null
    @Volatile private var sampleId: Int = 0
    @Volatile private var loaded = false
    @Volatile private var lastPlayAt = 0L

    @Synchronized
    fun initialize(context: Context) {
        if (pool != null) return
        val soundPool = SoundPool.Builder()
            .setMaxStreams(2)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        pool = soundPool
        soundPool.setOnLoadCompleteListener { _, id, status ->
            if (id == sampleId) loaded = status == 0
        }
        sampleId = soundPool.load(context.applicationContext, R.raw.cubereactor_click, 1)
    }

    fun play() {
        val now = SystemClock.uptimeMillis()
        if (now - lastPlayAt < 55L) return
        lastPlayAt = now
        val soundPool = pool ?: return
        val sound = sampleId
        if (loaded && sound != 0) soundPool.play(sound, 0.30f, 0.30f, 1, 0, 1f)
    }

    @Synchronized
    fun release() {
        loaded = false
        sampleId = 0
        pool?.release()
        pool = null
    }
}
