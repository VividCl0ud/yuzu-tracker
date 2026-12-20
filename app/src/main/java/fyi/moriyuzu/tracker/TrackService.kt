package fyi.moriyuzu.tracker

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Keeps GPS and the clock running with the screen off: a foreground service with a "recording" notification. */
class TrackService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var lm: LocationManager? = null
    private var wake: PowerManager.WakeLock? = null
    private var ticks = 0

    private val listener = LocationListener { loc: Location -> Tracker.onLocation(loc) }
    private val rough = LocationListener { loc: Location -> Tracker.onRough(loc) }

    private val ticker = object : Runnable {
        override fun run() {
            lm?.let { Tracker.setLocationOff(!it.isLocationEnabled) }
            Tracker.tick()
            val st = Tracker.state.value
            if (!st.active) { stopSelf(); return }
            if (++ticks % 5 == 0) notifyNow()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        makeChannel()
        ServiceCompat.startForeground(this, NOTE_ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        if (lm == null) {
            wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yuzu:track").apply { acquire(6 * 60 * 60 * 1000L) }
            lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                lm?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
                try {
                    if (lm?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true)
                        lm?.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 0f, rough, Looper.getMainLooper())
                } catch (e: Exception) { }
            }
            handler.post(ticker)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        lm?.removeUpdates(listener)
        lm?.removeUpdates(rough)
        lm = null
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    private fun makeChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun build(): Notification {
        val st = Tracker.state.value
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val what = when (st.kind) { "ruck" -> "Ruck"; "walk" -> "Walk"; else -> "Run" }
        val text = "%.2f mi · %s".format(st.miles, fmtTime(st.movingMs)) + (if (st.paused) " · paused" else "")
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Yuzu Tracker · $what")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    private fun notifyNow() {
        getSystemService(NotificationManager::class.java).notify(NOTE_ID, build())
    }

    companion object {
        const val CHANNEL = "tracking"
        const val NOTE_ID = 7
        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, TrackService::class.java))
    }
}
