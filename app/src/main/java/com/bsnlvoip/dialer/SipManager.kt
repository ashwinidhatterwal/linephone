package com.bsnlvoip.dialer

import android.content.Context
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import org.linphone.core.Account
import org.linphone.core.AudioDevice
import org.linphone.core.Call
import org.linphone.core.Core
import org.linphone.core.CoreListenerStub
import org.linphone.core.Factory
import org.linphone.core.RegistrationState

/**
 * Singleton SIP engine wrapper optimized for low CPU & battery:
 * - Relies on Linphone 5.3 native autoIterate (no redundant 20ms Handler polling loop)
 * - Disables IPv6 for reliable BSNL IPv4 VoIP
 * - Manages proximity sensor wake-lock to prevent accidental cheek taps during calls
 */
object SipManager {

    interface Listener {
        fun onRegistrationChanged(state: RegistrationState, message: String)
        fun onCallChanged(call: Call?, state: Call.State?, message: String)
    }

    private const val PREFS_NAME = "bsnl_sip"
    private var core: Core? = null
    private var appContext: Context? = null
    private var ringtone: Ringtone? = null
    private var proximityLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<Listener>()

    var lastRegState: RegistrationState = RegistrationState.None
        private set
    var lastRegMessage: String = "Not configured"
        private set
    var isSpeakerOn: Boolean = false
        private set

    private var activeCallStartMs: Long = 0L
    private var activeCallDirectionOutgoing: Boolean = false
    private var activeCallRawNumber: String = ""

    private val coreListener = object : CoreListenerStub() {
        override fun onAccountRegistrationStateChanged(
            core: Core,
            account: Account,
            state: RegistrationState,
            message: String
        ) {
            lastRegState = state
            lastRegMessage = message
            notifyRegistration(state, message)
        }

        override fun onCallStateChanged(
            core: Core,
            call: Call,
            state: Call.State,
            message: String
        ) {
            when (state) {
                Call.State.IncomingReceived -> {
                    activeCallDirectionOutgoing = false
                    activeCallRawNumber = call.remoteAddress.username ?: ""
                    activeCallStartMs = 0L
                    startRingtone()
                }
                Call.State.OutgoingInit, Call.State.OutgoingProgress -> {
                    activeCallDirectionOutgoing = true
                    if (activeCallRawNumber.isEmpty()) {
                        activeCallRawNumber = call.remoteAddress.username ?: ""
                    }
                    stopRingtone()
                    setAudioModeInCall(true)
                    updateProximitySensor(true)
                }
                Call.State.Connected, Call.State.StreamsRunning -> {
                    stopRingtone()
                    setAudioModeInCall(true)
                    updateProximitySensor(true)
                    if (activeCallStartMs == 0L) {
                        activeCallStartMs = System.currentTimeMillis()
                    }
                }
                Call.State.End, Call.State.Released, Call.State.Error -> {
                    stopRingtone()
                    if (state == Call.State.Released || state == Call.State.Error) {
                        updateProximitySensor(false)
                        setAudioModeInCall(false)
                        if (state == Call.State.Released) {
                            val durationSec = if (activeCallStartMs > 0L) {
                                ((System.currentTimeMillis() - activeCallStartMs) / 1000L).coerceAtLeast(1L)
                            } else {
                                0L
                            }
                            val numberToLog = activeCallRawNumber.ifEmpty { call.remoteAddress.username ?: "" }
                            val ctx = appContext
                            if (ctx != null && numberToLog.isNotEmpty()) {
                                PhoneRepository.logCallToPhoneHistory(
                                    context = ctx,
                                    number = numberToLog,
                                    outgoing = activeCallDirectionOutgoing,
                                    durationSec = durationSec
                                )
                            }
                        }
                        activeCallStartMs = 0L
                        activeCallRawNumber = ""
                        isSpeakerOn = false
                    }
                }
                else -> {}
            }
            notifyCall(call, state, message)
        }
    }

    fun init(context: Context) {
        if (core != null) return
        appContext = context.applicationContext
        val factory = Factory.instance()
        factory.setDebugMode(false, "LandlineFi")
        val c = factory.createCore(null, null, appContext)
        // BSNL FTTH VoIP is strictly IPv4; disabling IPv6 avoids DNS/SDP overhead
        c.isIpv6Enabled = false
        // Native auto-iterate is far lighter on battery than manual 20ms Handler loops
        c.isAutoIterateEnabled = true
        c.addListener(coreListener)
        c.start()
        core = c

        // Auto-register if credentials are already saved
        val prefs = getPrefs(context)
        val user = prefs.getString("user", "").orEmpty().trim()
        val pass = prefs.getString("pass", "").orEmpty().trim()
        val domain = prefs.getString("domain", "").orEmpty().trim()
        val proxy = prefs.getString("proxy", "").orEmpty().trim()
        if (user.isNotEmpty() && pass.isNotEmpty() && domain.isNotEmpty()) {
            registerSip(context, user, pass, domain, proxy)
        }
    }

    fun onAppForeground() {
        core?.enterForeground()
    }

    fun onAppBackground() {
        if (core?.currentCall == null) {
            core?.enterBackground()
        }
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun getPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAutoZeroEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean("auto_zero", true)

    fun setAutoZeroEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean("auto_zero", enabled).apply()
    }

    fun isConfirmCallEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean("confirm_call", false)

    fun setConfirmCallEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean("confirm_call", enabled).apply()
    }

    fun isKeypadTonesEnabled(context: Context): Boolean =
        getPrefs(context).getBoolean("keypad_tones", true)

    fun setKeypadTonesEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean("keypad_tones", enabled).apply()
    }

    fun formatForBsnl(rawNumber: String, autoZero: Boolean): String {
        val cleaned = rawNumber.trim().replace(Regex("[^0-9+*#]"), "")
        if (cleaned.isEmpty()) return ""
        if (!autoZero) return cleaned
        if (cleaned.startsWith("*") || cleaned.startsWith("#")) return cleaned

        return when {
            cleaned.startsWith("+91") -> {
                val rest = cleaned.removePrefix("+91").trimStart('0')
                if (rest.isNotEmpty()) "0$rest" else cleaned
            }
            cleaned.startsWith("0091") -> {
                val rest = cleaned.removePrefix("0091").trimStart('0')
                if (rest.isNotEmpty()) "0$rest" else cleaned
            }
            cleaned.length == 12 && cleaned.startsWith("91") -> {
                val rest = cleaned.removePrefix("91").trimStart('0')
                if (rest.isNotEmpty()) "0$rest" else cleaned
            }
            cleaned.startsWith("0") -> cleaned
            cleaned.startsWith("+") -> cleaned
            else -> "0$cleaned"
        }
    }

    fun registerSip(context: Context, user: String, pass: String, domain: String, proxy: String) {
        init(context)
        val c = core ?: return
        getPrefs(context).edit()
            .putString("user", user)
            .putString("pass", pass)
            .putString("domain", domain)
            .putString("proxy", proxy)
            .apply()

        c.clearAllAuthInfo()
        c.clearAccounts()

        val authInfo = Factory.instance().createAuthInfo(user, null, pass, null, null, domain)
        c.addAuthInfo(authInfo)

        val identity = Factory.instance().createAddress("sip:$user@$domain") ?: return
        val serverAddr = if (proxy.isNotEmpty()) {
            Factory.instance().createAddress("sip:$proxy;transport=udp")
        } else {
            Factory.instance().createAddress("sip:$domain;transport=udp")
        } ?: return

        val params = c.createAccountParams().apply {
            identityAddress = identity
            serverAddress = serverAddr
            isRegisterEnabled = true
        }

        val account = c.createAccount(params)
        c.addAccount(account)
        c.defaultAccount = account
    }

    fun unregister() {
        val c = core ?: return
        c.clearAccounts()
        c.clearAllAuthInfo()
        lastRegState = RegistrationState.Cleared
        lastRegMessage = "Disconnected"
        notifyRegistration(lastRegState, lastRegMessage)
    }

    fun placeCall(context: Context, rawNumber: String): String? {
        val c = core ?: return null
        val domain = getPrefs(context).getString("domain", "").orEmpty().trim()
        if (domain.isEmpty()) return null

        val formatted = formatForBsnl(rawNumber, isAutoZeroEnabled(context))
        if (formatted.isEmpty()) return null

        val addr = c.interpretUrl("sip:$formatted@$domain") ?: return null
        activeCallRawNumber = formatted
        activeCallDirectionOutgoing = true
        activeCallStartMs = 0L
        c.inviteAddress(addr)
        return formatted
    }

    fun currentCall(): Call? = core?.currentCall

    fun acceptCall() {
        stopRingtone()
        core?.currentCall?.accept()
    }

    fun hangUpAll() {
        stopRingtone()
        core?.terminateAllCalls()
    }

    fun toggleMute(): Boolean {
        val c = core ?: return false
        c.isMicEnabled = !c.isMicEnabled
        return !c.isMicEnabled
    }

    fun isMuted(): Boolean = !(core?.isMicEnabled ?: true)

    fun toggleHold(): Boolean {
        val call = core?.currentCall ?: return false
        return if (call.state == Call.State.Paused || call.state == Call.State.Pausing) {
            call.resume()
            false
        } else {
            call.pause()
            true
        }
    }

    fun toggleSpeaker(): Boolean {
        val c = core ?: return false
        isSpeakerOn = !isSpeakerOn
        val targetType = if (isSpeakerOn) AudioDevice.Type.Speaker else AudioDevice.Type.Earpiece
        val device = c.audioDevices.firstOrNull { it.type == targetType }
        if (device != null) {
            c.outputAudioDevice = device
        }
        updateProximitySensor(c.currentCall != null)
        return isSpeakerOn
    }

    fun sendDtmf(digit: Char) {
        core?.currentCall?.sendDtmf(digit)
    }

    private fun setAudioModeInCall(inCall: Boolean) {
        try {
            val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            am.mode = if (inCall) AudioManager.MODE_IN_COMMUNICATION else AudioManager.MODE_NORMAL
        } catch (_: Exception) {
        }
    }

    private fun updateProximitySensor(activeCall: Boolean) {
        try {
            val shouldLock = activeCall && !isSpeakerOn
            if (shouldLock) {
                if (proximityLock == null) {
                    val pm = appContext?.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                    if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                        proximityLock = pm.newWakeLock(
                            PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                            "LandlineFi:Proximity"
                        )
                    }
                }
                if (proximityLock?.isHeld == false) {
                    proximityLock?.acquire(60 * 60 * 1000L)
                }
            } else {
                if (proximityLock?.isHeld == true) {
                    proximityLock?.release()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun startRingtone() {
        try {
            stopRingtone()
            val ctx = appContext ?: return
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(ctx, uri)
            ringtone?.play()
        } catch (_: Exception) {
        }
    }

    private fun stopRingtone() {
        try {
            ringtone?.stop()
            ringtone = null
        } catch (_: Exception) {
        }
    }

    private fun notifyRegistration(state: RegistrationState, message: String) {
        mainHandler.post {
            listeners.toList().forEach { it.onRegistrationChanged(state, message) }
        }
    }

    private fun notifyCall(call: Call?, state: Call.State?, message: String) {
        mainHandler.post {
            listeners.toList().forEach { it.onCallChanged(call, state, message) }
        }
    }
}
