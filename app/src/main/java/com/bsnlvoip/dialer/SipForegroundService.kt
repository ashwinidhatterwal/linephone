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
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import org.linphone.core.Call
import org.linphone.core.RegistrationState

/**
 * Lightweight Foreground Service (phoneCall type) that:
 * - Keeps SIP registration alive in the background so incoming landline calls ring when locked
 * - Posts native Android CallStyle notifications for incoming & active calls
 * - Handles Answer / Decline / Hangup actions directly from notifications
 */
class SipForegroundService : Service(), SipManager.Listener {

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        SipManager.init(this)
        SipManager.addListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ANSWER -> SipManager.acceptCall()
            ACTION_DECLINE, ACTION_HANGUP -> SipManager.hangUpAll()
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        // Immediately promote to foreground to satisfy Android 14-16 FGS timing rules
        promoteForeground(buildStatusNotification(SipManager.lastRegState, SipManager.lastRegMessage))
        updateCallNotification(SipManager.currentCall(), SipManager.currentCall()?.state)
        return START_STICKY
    }

    override fun onDestroy() {
        SipManager.removeListener(this)
        cancelCallNotification()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onRegistrationChanged(state: RegistrationState, message: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID_SERVICE, buildStatusNotification(state, message))
    }

    override fun onCallChanged(call: Call?, state: Call.State?, message: String) {
        updateCallNotification(call, state)
    }

    private fun promoteForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID_SERVICE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                )
            } else {
                startForeground(NOTIF_ID_SERVICE, notification)
            }
        } catch (_: Exception) {
            try {
                startForeground(NOTIF_ID_SERVICE, notification)
            } catch (_: Exception) {
            }
        }
    }

    private fun buildStatusNotification(state: RegistrationState, message: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            this, 10, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val statusLine = when (state) {
            RegistrationState.Ok -> "Ready for Wi-Fi landline calls"
            RegistrationState.Progress -> "Connecting to SIP server..."
            RegistrationState.Cleared -> message.ifBlank { "Standby (Waiting for Wi-Fi)" }
            RegistrationState.Failed -> "Connection failed ($message)"
            else -> "Open LandlineFi to configure SIP"
        }

        return NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("LandlineFi")
            .setContentText(statusLine)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPi)
            .build()
    }

    private fun updateCallNotification(call: Call?, state: Call.State?) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (call == null || state == null ||
            state == Call.State.Released || state == Call.State.End || state == Call.State.Error
        ) {
            nm.cancel(NOTIF_ID_CALL)
            return
        }

        val remoteNum = call.remoteAddress.username ?: call.remoteAddress.asStringUriOnly()
        val displayName = PhoneRepository.lookupContactName(this, remoteNum)
            ?: PhoneRepository.lookupContactName(this, remoteNum.removePrefix("0"))
            ?: remoteNum

        val callerPerson = Person.Builder()
            .setName(displayName)
            .setImportant(true)
            .build()

        val fullScreenIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val fullScreenPi = PendingIntent.getActivity(
            this, 20, fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_CALLS)
            .setSmallIcon(R.drawable.ic_call)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(fullScreenPi)

        if (state == Call.State.IncomingReceived) {
            val answerPi = serviceActionPendingIntent(ACTION_ANSWER, 21)
            val declinePi = serviceActionPendingIntent(ACTION_DECLINE, 22)
            builder
                .setFullScreenIntent(fullScreenPi, true)
                .setStyle(
                    NotificationCompat.CallStyle.forIncomingCall(
                        callerPerson,
                        declinePi,
                        answerPi
                    )
                )
        } else {
            val hangupPi = serviceActionPendingIntent(ACTION_HANGUP, 23)
            builder.setStyle(
                NotificationCompat.CallStyle.forOngoingCall(
                    callerPerson,
                    hangupPi
                )
            )
        }

        nm.notify(NOTIF_ID_CALL, builder.build())
    }

    private fun cancelCallNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID_CALL)
    }

    private fun serviceActionPendingIntent(action: String, reqCode: Int): PendingIntent {
        val i = Intent(this, SipForegroundService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this, reqCode, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val serviceChannel = NotificationChannel(
            CHANNEL_SERVICE,
            "LandlineFi Background Status",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps your Wi-Fi landline registered for incoming calls"
            setShowBadge(false)
        }

        val callChannel = NotificationChannel(
            CHANNEL_CALLS,
            "Incoming & Active Calls",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Full-screen incoming call alerts and ongoing call controls"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        nm.createNotificationChannel(serviceChannel)
        nm.createNotificationChannel(callChannel)
    }

    companion object {
        private const val CHANNEL_SERVICE = "landlinefi_service"
        private const val CHANNEL_CALLS = "landlinefi_calls"
        private const val NOTIF_ID_SERVICE = 1001
        private const val NOTIF_ID_CALL = 1002

        const val ACTION_ANSWER = "com.bsnlvoip.dialer.ACTION_ANSWER"
        const val ACTION_DECLINE = "com.bsnlvoip.dialer.ACTION_DECLINE"
        const val ACTION_HANGUP = "com.bsnlvoip.dialer.ACTION_HANGUP"
        const val ACTION_STOP = "com.bsnlvoip.dialer.ACTION_STOP"

        fun sync(context: Context) {
            val appCtx = context.applicationContext
            if (SipManager.isBackgroundServiceEnabled(appCtx) && SipManager.hasSavedCredentials(appCtx)) {
                try {
                    val intent = Intent(appCtx, SipForegroundService::class.java)
                    ContextCompat.startForegroundService(appCtx, intent)
                } catch (_: Exception) {
                    // Safely ignore if OS blocks background FGS start
                }
            } else {
                try {
                    val intent = Intent(appCtx, SipForegroundService::class.java).apply {
                        action = ACTION_STOP
                    }
                    appCtx.startService(intent)
                } catch (_: Exception) {
                }
            }
        }
    }
}
