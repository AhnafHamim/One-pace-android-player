package com.personal.paceplayer

import android.annotation.SuppressLint
import android.app.Activity
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only receives touches that the player controls and overlaid buttons did not consume. */
@OptIn(UnstableApi::class)
class PlaybackGestures(
    private val activity: Activity,
    private val view: PlayerView,
    private val feedback: TextView,
    private val active: () -> Boolean,
) : View.OnTouchListener {
    private val audio = activity.getSystemService(Activity.AUDIO_SERVICE) as AudioManager
    private val store = App.store
    private val config = ViewConfiguration.get(activity)
    private val slop = config.scaledTouchSlop
    private val timeout = ViewConfiguration.getDoubleTapTimeout().toLong()
    private var x = 0f
    private var y = 0f
    private var side = 0
    private var dragging = false
    private var cancelled = false
    private var initial = 0f
    private var sensitivity = 0
    private var lastUp = -1L
    private var lastX = 0f
    private var lastY = 0f
    private var lastSide = 0
    private val hide = Runnable { feedback.visibility = View.GONE }
    private val single = Runnable {
        lastUp = -1L
        if (active()) view.performClick()
    }

    fun reset() {
        view.removeCallbacks(single)
        lastUp = -1L
        feedback.removeCallbacks(hide)
        feedback.visibility = View.GONE
        cancelled = true
    }

    private fun show(text: String) {
        feedback.text = text
        feedback.visibility = View.VISIBLE
        feedback.removeCallbacks(hide)
        feedback.postDelayed(hide, 850L)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, e: MotionEvent): Boolean {
        if (!active()) { reset(); return false }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x = e.x
                y = e.y
                side = when {
                    x < v.width * 0.4f -> -1
                    x > v.width * 0.6f -> 1
                    else -> 0
                }
                sensitivity = when (side) {
                    -1 -> store.brightnessSensitivity
                    1 -> store.volumeSensitivity
                    else -> 0
                }
                dragging = false
                cancelled = false
                if (lastUp >= 0) {
                    view.removeCallbacks(single)
                    val distance = config.scaledDoubleTapSlop.toFloat()
                    val dx = x - lastX
                    val dy = y - lastY
                    if (side != lastSide || e.eventTime - lastUp > timeout || dx*dx + dy*dy > distance*distance) {
                        single.run()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> reset()
            MotionEvent.ACTION_MOVE -> if (!cancelled) {
                val dy = y - e.y
                val dx = abs(e.x - x)
                if (!dragging && maxOf(dx, abs(dy)) > slop) {
                    lastUp = -1L
                    if (sensitivity == 0 || abs(dy) <= dx) {
                        cancelled = true
                        return true
                    }
                    dragging = true
                    initial = if (side < 0) brightness() else audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                }
                if (dragging) {
                    val delta = (dy - dy.coerceIn(-slop.toFloat(), slop.toFloat())) /
                        v.height.coerceAtLeast(1) * sensitivity / 100f
                    if (side < 0) setBrightness(delta) else setVolume(delta)
                }
            }
            MotionEvent.ACTION_UP -> if (!cancelled && !dragging) {
                if (side == 0 || store.doubleTapSeconds == 0) {
                    view.performClick()
                } else if (lastUp >= 0) {
                    lastUp = -1L
                    seek(side * store.doubleTapSeconds)
                } else {
                    lastX = x
                    lastY = y
                    lastSide = side
                    lastUp = e.eventTime
                    view.postDelayed(single, timeout)
                }
            }
        }
        return true
    }

    private fun brightness(): Float {
        val current = activity.window.attributes.screenBrightness
        if (current >= 0f) return current
        return Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
    }

    private fun setBrightness(delta: Float) {
        val level = (initial + delta).coerceIn(0.01f, 1f)
        val window = activity.window
        window.attributes = window.attributes.apply { screenBrightness = level }
        show("Brightness  " + (level * 100).roundToInt() + "%")
    }

    private fun setVolume(delta: Float) {
        if (audio.isVolumeFixed) { show("Volume fixed"); return }
        val stream = AudioManager.STREAM_MUSIC
        val min = if (Build.VERSION.SDK_INT >= 28) audio.getStreamMinVolume(stream) else 0
        val max = audio.getStreamMaxVolume(stream)
        if (max <= min) return
        val level = (initial + delta * (max - min)).roundToInt().coerceIn(min, max)
        try {
            if (level != audio.getStreamVolume(stream)) audio.setStreamVolume(stream, level, 0)
            show("Volume  " + ((audio.getStreamVolume(stream) - min) * 100f / (max - min)).roundToInt() + "%")
        } catch (_: SecurityException) {
            show("Volume unavailable")
        }
    }

    private fun seek(seconds: Int) {
        val player = view.player ?: return
        if (!player.isCurrentMediaItemSeekable) { show("Seeking unavailable"); return }
        val from = player.currentPosition
        val end = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (from + seconds * 1000L).coerceIn(0L, end)
        player.seekTo(target)
        val sign = if (seconds > 0) "+" else "-"
        show(sign + (abs(target - from) / 1000f).roundToInt() + " s")
    }
}
