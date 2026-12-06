package com.bsnlvoip.dialer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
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
 * Singleton SIP engine wrapper:
 * - Uses Linphone 5.3 native autoIterate (no manual 20ms polling loop)
 * - Auto-toggles SIP registration on Wi-Fi / saved Home Wi-Fi SSID
 * - Manages audio focus (pauses music/videos during calls), Bluetooth/Speaker/Earpiece routing,
 *   and proximity sensor screen-off wake lock.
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
    private var audioFocusRequest: AudioFocusRequest? = null
    private var networkCallbackRegistered = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<Listener>()

    var lastRegState: RegistrationState = RegistrationState.None
        private set
    var lastRegMessage: String = "Not configured"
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
                    requestAudioFocus()
                    startRingtone()
                }
                Call.State.OutgoingInit, Call.State.OutgoingProgress -> {
                    activeCallDirectionOutgoing = true
                    if (activeCallRawNumber.isEmpty()) {
                        activeCallRawNumber = call.remoteAddress.username ?: ""
                    }
                    stopRingtone()
                    requestAudioFocus()
                    updateProximitySensor(true)
                }
                Call.State.Connected, Call.State.StreamsRunning -> {
                    stopRingtone()
                    requestAudioFocus()
                    updateProximitySensor(true)
                    if (activeCallStartMs == 0L) {
                        activeCallStartMs = System.currentTimeMillis()
                    }
                }
                Call.State.End, Call.State.Released, Call.State.Error -> {
                    stopRingtone()
                    if (state == Call.State.Released || state == Call.State.Error) {
                        updateProximitySensor(false)
                        abandonAudioFocus()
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
                    }
                }
                else -> {}
            }
            notifyCall(call, state, message)
        }
    }

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.postDelayed({ evaluateNetworkAndRegister() }, 600L)
        }

        override fun onLost(network: Network) {
            mainHandler.postDelayed({ evaluateNetworkAndRegister() }, 600L)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            mainHandler.post { evaluateNetworkAndRegister() }
        }
    }

    fun init(context: Context) {
        if (core != null) return
        val appCtx = context.applicationContext
        appContext = appCtx

        val factory = Factory.instance()
        factory.setDebugMode(false, "LandlineFi")
        val c = factory.createCore(null, null, appCtx)
        c.isIpv6Enabled = false
        c.isAutoIterateEnabled = true
        c.addListener(coreListener)
        c.start()
        core = c

        registerNetworkObserver(appCtx)
        evaluateNetworkAndRegister()
    }

    private fun registerNetworkObserver(context: Context) {
        if (networkCallbackRegistered) return
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(req, wifiCallback)
            networkCallbackRegistered = true
        } catch (_: Exception) {
        }
    }

    fun evaluateNetworkAndRegister() {
        val ctx = appContext ?: return
        if (!hasSavedCredentials(ctx)) return

        val wifiOnly = isWifiOnlyEnabled(ctx)
        if (wifiOnly && !isOnAllowedWifi(ctx)) {
            if (core?.defaultAccount != null) {
                core?.clearAccounts()
                core?.clearAllAuthInfo()
            }
            val targetSsid = getHomeWifiSsid(ctx)
            lastRegState = RegistrationState.Cleared
            lastRegMessage = if (targetSsid.isNotEmpty()) {
                "Waiting for $targetSsid"
            } else {
                "Waiting for Wi-Fi"
            }
            notifyRegistration(lastRegState, lastRegMessage)
            return
        }

        if (core?.defaultAccount == null || lastRegState == RegistrationState.Cleared || lastRegState == RegistrationState.None) {
            val prefs = getPrefs(ctx)
            val user = prefs.getString("user", "").orEmpty().trim()
            val pass = prefs.getString("pass", "").orEmpty().trim()
            val domain = prefs.getString("domain", "").orEmpty().trim()
            val proxy = prefs.getString("proxy", "").orEmpty().trim()
            if (user.isNotEmpty() && pass.isNotEmpty() && domain.isNotEmpty()) {
                applySipAccount(user, pass, domain, proxy)
            }
        }
    }

    fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun getCurrentWifiSsid(context: Context): String? {
        try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return null
            @Suppress("DEPRECATION")
            val raw = wm.connectionInfo?.ssid ?: return null
            val cleaned = raw.trim().removeSurrounding("\"")
            if (cleaned.isEmpty() || cleaned.equals("<unknown ssid>", ignoreCase = true)) return null
            return cleaned
        } catch (_: Exception) {
            return null
        }
    }

    private fun isOnAllowedWifi(context: Context): Boolean {
        if (!isOnWifi(context)) return false
        val savedSsid = getHomeWifiSsid(context)
        if (savedSsid.isEmpty()) return true
        val current = getCurrentWifiSsid(context) ?: return true
        return current.equals(savedSsid, ignoreCase = true)
    }

    fun onAppForeground() {
        core?.enterForeground()
        evaluateNetworkAndRegister()
    }

    fun onAppBackground() {
        val ctx = appContext
        val keepBg = ctx != null && isBackgroundServiceEnabled(ctx)
        if (!keepBg && core?.currentCall == null) {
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

    fun hasSavedCredentials(context: Context): Boolean {
        val p = getPrefs(context)
        return !p.getString("user", "").isNullOrBlank() &&
            !p.getString("pass", "").isNullOrBlank() &&
            !p.getString("domain", "").isNullOrBlank()
    }

    fun isAutoZeroEnabled(context: Context): Boolean = getPrefs(context).getBoolean("auto_zero", true)
    fun setAutoZeroEnabled(context: Context, enabled: Boolean) = getPrefs(context).edit().putBoolean("auto_zero", enabled).apply()

    fun isConfirmCallEnabled(context: Context): Boolean = getPrefs(context).getBoolean("confirm_call", false)
    fun setConfirmCallEnabled(context: Context, enabled: Boolean) = getPrefs(context).edit().putBoolean("confirm_call", enabled).apply()

    fun isKeypadTonesEnabled(context: Context): Boolean = getPrefs(context).getBoolean("keypad_tones", true)
    fun setKeypadTonesEnabled(context: Context, enabled: Boolean) = getPrefs(context).edit().putBoolean("keypad_tones", enabled).apply()

    fun isBackgroundServiceEnabled(context: Context): Boolean = getPrefs(context).getBoolean("bg_service", true)
    fun setBackgroundServiceEnabled(context: Context, enabled: Boolean) = getPrefs(context).edit().putBoolean("bg_service", enabled).apply()

    fun isWifiOnlyEnabled(context: Context): Boolean = getPrefs(context).getBoolean("wifi_only", true)
    fun setWifiOnlyEnabled(context: Context, enabled: Boolean) = getPrefs(context).edit().putBoolean("wifi_only", enabled).apply()

    fun getHomeWifiSsid(context: Context): String = getPrefs(context).getString("home_wifi", "").orEmpty().trim()
    fun setHomeWifiSsid(context: Context, ssid: String) = getPrefs(context).edit().putString("home_wifi", ssid.trim()).apply()

    fun getPreset(context: Context): String = getPrefs(context).getString("preset", "BSNL FTTH (India)").orEmpty()
    fun setPreset(context: Context, preset: String) = getPrefs(context).edit().putString("preset", preset).apply()

    fun getThemeMode(context: Context): String = getPrefs(context).getString("theme_mode", "system").orEmpty()
    fun setThemeMode(context: Context, mode: String) = getPrefs(context).edit().putString("theme_mode", mode).apply()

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
        getPrefs(context).edit()
            .putString("user", user)
            .putString("pass", pass)
            .putString("domain", domain)
            .putString("proxy", proxy)
            .apply()

        applySipAccount(user, pass, domain, proxy)
        SipForegroundService.sync(context)
    }

    private fun applySipAccount(user: String, pass: String, domain: String, proxy: String) {
        val c = core ?: return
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

    fun getAvailableAudioOutputs(): List<AudioDevice> {
        val c = core ?: return emptyList()
        return c.audioDevices.filter {
            it.hasCapability(AudioDevice.Capabilities.CapabilityPlay) &&
                (it.type == AudioDevice.Type.Earpiece ||
                    it.type == AudioDevice.Type.Speaker ||
                    it.type == AudioDevice.Type.Bluetooth ||
                    it.type == AudioDevice.Type.Headset ||
                    it.type == AudioDevice.Type.Headphones)
        }.distinctBy { it.type }
    }

    fun currentAudioOutputType(): AudioDevice.Type =
        core?.outputAudioDevice?.type ?: AudioDevice.Type.Earpiece

    fun selectAudioOutput(device: AudioDevice) {
        val c = core ?: return
        c.outputAudioDevice = device
        updateProximitySensor(c.currentCall != null)
    }

    fun sendDtmf(digit: Char) {
        core?.currentCall?.sendDtmf(digit)
    }

    private fun requestAudioFocus() {
        try {
            val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonAudioFocus() {
        try {
            val am = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
    }

    private fun updateProximitySensor(activeCall: Boolean) {
        try {
            val isEarpiece = currentAudioOutputType() == AudioDevice.Type.Earpiece
            val shouldLock = activeCall && isEarpiece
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
