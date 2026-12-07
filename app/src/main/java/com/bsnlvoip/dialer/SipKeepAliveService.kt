package com.bsnlvoip.dialer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.linphone.core.Call
import org.linphone.core.RegistrationState

/**
 * Crash-proof Foreground Service (phoneCall):
 * - Keeps SIP registered even after the app is minimized or swiped away from recents
 * - Keeps active calls alive across minimize and screen lock
 * - Uses standard NotificationCompat (no Android 14+ CallStyle crash) promoted via startForeground()
 *   so active & incoming calls always show a clean notification with Answer/Decline/End Call buttons.
 */
class SipKeepAliveService : Service(), SipManager.Listener {

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        SipManager.init(this)
        SipManager.addListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ANSWER -> {
                SipManager.acceptCall()
                bringAppToFront()
            }
            ACTION_DECLINE, ACTION_HANGUP -> SipManager.hangUpAll()
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        promoteCurrentNotification()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep SIP alive in the background even when user swipes the app away
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        SipManager.removeListener(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onRegistrationChanged(state: RegistrationState, message: String) {
        promoteCurrentNotification()
    }

    override fun onCallChanged(call: Call?, state: Call.State?, message: String) {
        promoteCurrentNotification()
        if (state == Call.State.IncomingReceived) {
            bringAppToFront()
        }
    }

    private fun promoteCurrentNotification() {
        val call = SipManager.currentCall()
        val state = call?.state
        val isActiveCall = call != null && state != null &&
            state != Call.State.Released && state != Call.State.End && state != Call.State.Error

        val notification = if (isActiveCall) {
            buildCallNotification(call!!, state!!)
        } else {
            buildIdleNotification(SipManager.lastRegState, SipManager.lastRegMessage)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                )
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Exception) {
            try {
                startForeground(NOTIF_ID, notification)
            } catch (_: Exception) {
            }
        }
    }

    private fun buildIdleNotification(state: RegistrationState, message: String): Notification {
        val openPi = openAppPendingIntent(10)
        val statusText = when (state) {
            RegistrationState.Ok -> "Connected • Ready for Wi-Fi landline calls"
            RegistrationState.Progress -> "Connecting to SIP..."
            RegistrationState.Cleared -> message.ifBlank { "Standby (Waiting for Wi-Fi)" }
            RegistrationState.Failed -> "SIP Offline ($message)"
            else -> "Open LandlineFi to configure SIP"
        }

        return NotificationCompat.Builder(this, CHANNEL_IDLE)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("LandlineFi")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openPi)
            .build()
    }

    private fun buildCallNotification(call: Call, state: Call.State): Notification {
        val remoteNum = call.remoteAddress.username ?: call.remoteAddress.asStringUriOnly()
        val displayName = PhoneRepository.lookupContactNameFast(remoteNum)
            ?: PhoneRepository.lookupContactNameFast(remoteNum.removePrefix("0"))
            ?: remoteNum

        val openPi = openAppPendingIntent(20)
        val builder = NotificationCompat.Builder(this, CHANNEL_CALL)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle(displayName)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(openPi)

        if (state == Call.State.IncomingReceived) {
            val answerPi = serviceActionPi(ACTION_ANSWER, 21)
            val declinePi = serviceActionPi(ACTION_DECLINE, 22)
            builder
                .setContentText("Incoming LandlineFi Call • $remoteNum")
                .setFullScreenIntent(openPi, true)
                .addAction(R.drawable.ic_call, "Answer", answerPi)
                .addAction(R.drawable.ic_call_end, "Decline", declinePi)
        } else {
            val stateLabel = when (state) {
                Call.State.OutgoingInit, Call.State.OutgoingProgress -> "Dialing..."
                Call.State.OutgoingRinging -> "Ringing..."
                Call.State.Paused, Call.State.Pausing -> "Call on Hold"
                else -> "Ongoing Call • Tap to return"
            }
            val hangupPi = serviceActionPi(ACTION_HANGUP, 23)
            builder
                .setContentText(stateLabel)
                .setSilent(true)
                .setUsesChronometer(state == Call.State.Connected || state == Call.State.StreamsRunning)
                .addAction(R.drawable.ic_call_end, "End Call", hangupPi)
        }

        return builder.build()
    }

    private fun bringAppToFront() {
        try {
            val i = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(i)
        } catch (_: Exception) {
        }
    }

    private fun openAppPendingIntent(reqCode: Int): PendingIntent {
        val i = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this, reqCode, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun serviceActionPi(action: String, reqCode: Int): PendingIntent {
        val i = Intent(this, SipKeepAliveService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this, reqCode, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val idleChannel = NotificationChannel(
            CHANNEL_IDLE,
            "SIP Background Connection",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Keeps LandlineFi connected to SIP in the background"
            setShowBadge(false)
        }

        val callChannel = NotificationChannel(
            CHANNEL_CALL,
            "Active & Incoming Calls",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Shows call controls while on a call or receiving an incoming call"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        nm.createNotificationChannel(idleChannel)
        nm.createNotificationChannel(callChannel)
    }

    companion object {
        private const val CHANNEL_IDLE = "landlinefi_sip_idle"
        private const val CHANNEL_CALL = "landlinefi_active_call"
        private const val NOTIF_ID = 2001

        const val ACTION_ANSWER = "com.bsnlvoip.dialer.ACTION_ANSWER"
        const val ACTION_DECLINE = "com.bsnlvoip.dialer.ACTION_DECLINE"
        const val ACTION_HANGUP = "com.bsnlvoip.dialer.ACTION_HANGUP"
        const val ACTION_STOP = "com.bsnlvoip.dialer.ACTION_STOP"

        fun startOrSync(context: Context) {
            val appCtx = context.applicationContext
            if (!SipManager.hasSavedCredentials(appCtx)) return
            try {
                val i = Intent(appCtx, SipKeepAliveService::class.java)
                ContextCompat.startForegroundService(appCtx, i)
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                val i = Intent(context.applicationContext, SipKeepAliveService::class.java).apply {
                    action = ACTION_STOP
                }
                context.applicationContext.startService(i)
            } catch (_: Exception) {
            }
        }
    }
}
