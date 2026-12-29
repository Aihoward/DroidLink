package com.droidlink.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.util.Log
import kotlin.math.pow

/** Keeps voices louder than the game. Two different ways, because only the joiner's DroidLink plays the game itself. */
object VoicePriority {
    /** The joiner's game while voice is connected, and while anybody talks. Shares of the volume the player chose. */
    const val STEADY = 0.5f
    const val TALKING = 0.2f
    const val HOLD_MS = 900L
    /** A lost connection usually returns within this time. */
    const val DROP_GRACE_MS = 10_000L
    /** How far the host's media volume goes down. */
    const val HOST_LOWER_DB = 9f
    private const val MAX_BOOST = 1.6f

    fun gameShare(priority: Boolean, connected: Boolean, talking: Boolean) = when {
        !priority || !connected -> 1f
        talking -> TALKING
        else -> STEADY
    }

    /** One 100 ms step. Down quickly so the first word is heard, back up slowly so the game does not jump. */
    fun step(now: Float, target: Float) = when {
        target < now -> maxOf(target, now - 0.25f)
        else -> minOf(target, now + 0.05f)
    }

    /** The highest volume step that is at least [HOST_LOWER_DB] quieter. Never silent, never louder. */
    fun lowerIndex(current: Int, db: (Int) -> Float): Int {
        if (current <= 1) return current
        val wanted = db(current) - HOST_LOWER_DB
        return (current - 1 downTo 1).firstOrNull { db(it) <= wanted } ?: 1
    }

    /** Gives voices back part of what the lower media volume took, without distorting them. */
    fun boost(loweredDb: Float) = 10f.pow(loweredDb.coerceAtLeast(0f) / 20f).coerceIn(1f, MAX_BOOST)
}

/**
 * Lowers the host's media volume while voice is connected and puts it back afterwards. The old value is saved, so it is
 * also put back after a crash. A volume the player changed in the meantime is left alone.
 */
class HostVolume(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val saved = context.getSharedPreferences("droid_link_voice_volume", Context.MODE_PRIVATE)
    private var lowered: Int? = null
    var boost = 1f; private set

    private fun route(): Int {
        val types = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        return listOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).firstOrNull { it in types } ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
    }

    /** Android keeps a separate volume for each output, so this runs again when headphones are plugged in. */
    fun lower() {
        val route = route()
        if (lowered == route || audio.isVolumeFixed) return
        restore()
        lowered = route
        val before = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        fun db(index: Int) = audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, index, route)
        val after = VoicePriority.lowerIndex(before, ::db)
        if (after >= before) return
        saved.edit().putInt("from_$route", before).putInt("to_$route", after).apply()
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, after, 0)
        boost = VoicePriority.boost(db(before) - db(after))
        Log.d("DroidLink", "VOICE_PRIORITY_HOST: route=$route volume=$before->$after boost=$boost")
    }

    fun restore() {
        lowered = null; boost = 1f
        val route = route()
        val from = saved.getInt("from_$route", -1)
        if (from < 0) return
        val untouched = audio.getStreamVolume(AudioManager.STREAM_MUSIC) == saved.getInt("to_$route", -1)
        saved.edit().remove("from_$route").remove("to_$route").apply()
        if (untouched) audio.setStreamVolume(AudioManager.STREAM_MUSIC, from, 0)
        Log.d("DroidLink", "VOICE_PRIORITY_HOST: route=$route restored=$untouched volume=$from")
    }
}
