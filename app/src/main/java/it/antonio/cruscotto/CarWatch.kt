package it.antonio.cruscotto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.OrientationEventListener

/**
 * Runs only while the phone is connected to the 3008.
 * Opens the dashboard when the phone is turned to landscape (from the motion sensor, so it works
 * even with auto-rotate off). Never in portrait. If Antonio closes the dashboard while still in
 * landscape it does not reopen: the phone has to go back to portrait and then to landscape again.
 */
class CarWatchService : Service() {

    companion object {
        private const val CHANNEL = "auto"
        private const val ID = 3008

        fun start(ctx: Context) {
            try { ctx.startForegroundService(Intent(ctx, CarWatchService::class.java)) }
            catch (e: Exception) { Diagnostics.note(ctx, "auto: servizio non avviato", e) }
        }

        fun stop(ctx: Context) {
            try { ctx.stopService(Intent(ctx, CarWatchService::class.java)) } catch (e: Exception) { }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var listener: OrientationEventListener? = null
    private var landscape: Boolean? = null
    private var pending: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "In auto", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Attivo solo mentre il telefono è collegato alla 3008"
            setShowBadge(false)
        })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Cruscotto 3008 pronto")
            .setContentText("Gira il telefono in orizzontale per aprirlo")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            Diagnostics.note(this, "auto: notifica fissa rifiutata", e); stopSelf(); return
        }
        listener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(deg: Int) {
                if (deg == ORIENTATION_UNKNOWN) return          // lying flat: no decision
                val isLand = deg in 60..120 || deg in 240..300
                val isPort = deg <= 30 || deg >= 330 || deg in 150..210
                if (!isLand && !isPort) return                  // in between: wait
                if (isLand == landscape) return
                landscape = isLand
                pending?.let { main.removeCallbacks(it) }
                if (isLand) {
                    // must stay in landscape for a moment, so a quick tilt does nothing
                    val r = Runnable { openDashboard() }
                    pending = r; main.postDelayed(r, 1200)
                }
            }
        }.also { if (it.canDetectOrientation()) it.enable() }
    }

    private fun openDashboard() {
        if (MainActivity.current != null) return
        if (!Settings.canDrawOverlays(this)) { Diagnostics.note(this, "auto: manca 'Mostra sopra altre app'"); return }
        try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { Diagnostics.note(this, "auto: Android ha rifiutato l'apertura", e) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onDestroy() {
        listener?.disable(); listener = null
        pending?.let { main.removeCallbacks(it) }
        super.onDestroy()
    }
}
