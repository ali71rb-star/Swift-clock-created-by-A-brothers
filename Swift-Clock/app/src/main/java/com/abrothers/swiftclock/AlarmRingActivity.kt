@file:Suppress("DEPRECATION")
package com.abrothers.swiftclock
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import kotlin.math.abs
class AlarmRingActivity : ScreenActivity() {
    private val ended = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { finish() }
    }
    private var detector: GestureDetector? = null
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean { detector?.onTouchEvent(ev); return super.dispatchTouchEvent(ev) }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if ((event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && AlarmPrefs.volumeStop(this)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) send(if (AlarmPrefs.volumeAction(this) == "dismiss") AlarmService.STOP else AlarmService.STOPDAY)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = android.media.AudioManager.STREAM_ALARM
        setup("Alarm",true)
        val dismiss = button("Dismiss") { send(AlarmService.STOP) }.apply { textSize = 22f; minHeight = dp(88); gravity = Gravity.CENTER }
        val stop = button("Stop") { send(AlarmService.STOPDAY) }.apply { textSize = 22f; minHeight = dp(88); gravity = Gravity.CENTER }
        column.addView(dismiss)
        column.addView(stop)
        column.addView(label("Dismiss lets the repeat alarm ring again. Stop ends this alarm for the day. With the screen reader off swipe up with one finger to dismiss or swipe down with one finger to stop.",14,muted))
        detector = GestureDetector(this,object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onFling(first: MotionEvent?, second: MotionEvent, vx: Float, vy: Float): Boolean {
                if (first == null) return false
                val dy = second.y - first.y
                val dx = second.x - first.x
                if (abs(dy) < dp(120) || abs(dy) < abs(dx) || abs(vy) < 600f) return false
                send(if (dy < 0) AlarmService.STOP else AlarmService.STOPDAY)
                return true
            }
        })
        val filter = IntentFilter(AlarmService.ENDED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ended,filter,Context.RECEIVER_NOT_EXPORTED) else registerReceiver(ended,filter)
        if (!AlarmService.ringing) finish()
    }
    private fun send(action: String) {
        try { startService(Intent(this,AlarmService::class.java).setAction(action)) } catch (e: Exception) { Diagnostics.error(this,"Alarm screen action",e) }
        finish()
    }
    override fun onDestroy() {
        try { unregisterReceiver(ended) } catch (_: Exception) { }
        super.onDestroy()
    }
}
