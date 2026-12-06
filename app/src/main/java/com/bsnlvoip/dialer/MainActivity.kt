package com.bsnlvoip.dialer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.linphone.core.Account
import org.linphone.core.AudioDevice
import org.linphone.core.Call
import org.linphone.core.Core
import org.linphone.core.CoreListenerStub
import org.linphone.core.Factory
import org.linphone.core.RegistrationState

class MainActivity : AppCompatActivity() {

    private lateinit var core: Core
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var statusText: TextView
    private lateinit var callStatusText: TextView
    private var speakerOn = false

    private val coreListener = object : CoreListenerStub() {
        override fun onAccountRegistrationStateChanged(
            core: Core,
            account: Account,
            state: RegistrationState,
            message: String
        ) {
            runOnUiThread {
                statusText.text = "SIP: $state ($message)"
            }
        }

        override fun onCallStateChanged(
            core: Core,
            call: Call,
            state: Call.State,
            message: String
        ) {
            runOnUiThread {
                val remote = call.remoteAddress.username ?: call.remoteAddress.asStringUriOnly()
                callStatusText.text = "Call ($remote): $state"
            }
        }
    }

    private val iterateRunnable = object : Runnable {
        override fun run() {
            core.iterate()
            handler.postDelayed(this, 20)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 100)
        }

        val prefs = getSharedPreferences("bsnl_sip", MODE_PRIVATE)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        statusText = TextView(this).apply {
            text = "SIP: Not Registered"
            textSize = 16f
            setPadding(0, 0, 0, 12)
        }

        callStatusText = TextView(this).apply {
            text = "Call: Idle"
            textSize = 16f
            setPadding(0, 0, 0, 24)
        }

        val userInput = EditText(this).apply {
            hint = "SIP Username (e.g. +911508xxxxxx)"
            setText(prefs.getString("user", ""))
        }

        val passInput = EditText(this).apply {
            hint = "SIP Password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("pass", ""))
        }

        val domainInput = EditText(this).apply {
            hint = "SIP Domain (e.g. rj.ftth.ims.bsnl.in)"
            setText(prefs.getString("domain", "rj.ftth.ims.bsnl.in"))
        }

        val proxyInput = EditText(this).apply {
            hint = "Outbound Proxy IP (optional, e.g. 10.x.x.x)"
            setText(prefs.getString("proxy", ""))
        }

        val registerBtn = Button(this).apply {
            text = "Save & Register SIP"
            setOnClickListener {
                val user = userInput.text.toString().trim()
                val pass = passInput.text.toString().trim()
                val domain = domainInput.text.toString().trim()
                val proxy = proxyInput.text.toString().trim()

                if (user.isEmpty() || pass.isEmpty() || domain.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Fill username, password, and domain", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                prefs.edit()
                    .putString("user", user)
                    .putString("pass", pass)
                    .putString("domain", domain)
                    .putString("proxy", proxy)
                    .apply()

                registerSip(user, pass, domain, proxy)
            }
        }

        val dialInput = EditText(this).apply {
            hint = "Phone number to dial"
            inputType = InputType.TYPE_CLASS_PHONE
            setPadding(0, 32, 0, 16)
        }

        val callBtn = Button(this).apply {
            text = "Call"
            setOnClickListener {
                val number = dialInput.text.toString().trim()
                val domain = domainInput.text.toString().trim()
                if (number.isNotEmpty() && domain.isNotEmpty()) {
                    val addr = core.interpretUrl("sip:$number@$domain")
                    if (addr != null) {
                        core.inviteAddress(addr)
                    } else {
                        Toast.makeText(this@MainActivity, "Invalid number/domain", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        val answerBtn = Button(this).apply {
            text = "Answer Incoming"
            setOnClickListener { core.currentCall?.accept() }
        }

        val hangupBtn = Button(this).apply {
            text = "Hang Up"
            setOnClickListener { core.terminateAllCalls() }
        }

        val muteBtn = Button(this).apply {
            text = "Mute: OFF"
            setOnClickListener {
                val newMicState = !core.isMicEnabled
                core.isMicEnabled = newMicState
                text = if (newMicState) "Mute: OFF" else "Mute: ON"
            }
        }

        val speakerBtn = Button(this).apply {
            text = "Speaker: OFF"
            setOnClickListener {
                speakerOn = !speakerOn
                val targetType = if (speakerOn) AudioDevice.Type.Speaker else AudioDevice.Type.Earpiece
                val device = core.audioDevices.firstOrNull { it.type == targetType }
                if (device != null) {
                    core.outputAudioDevice = device
                    text = if (speakerOn) "Speaker: ON" else "Speaker: OFF"
                }
            }
        }

        listOf(
            statusText,
            callStatusText,
            userInput,
            passInput,
            domainInput,
            proxyInput,
            registerBtn,
            dialInput,
            callBtn,
            answerBtn,
            hangupBtn,
            muteBtn,
            speakerBtn
        ).forEach { layout.addView(it) }

        setContentView(ScrollView(this).apply { addView(layout) })

        val factory = Factory.instance()
        factory.setDebugMode(true, "BSNL_VOIP")
        core = factory.createCore(null, null, this)
        core.addListener(coreListener)
        core.start()
        handler.post(iterateRunnable)
    }

    private fun registerSip(user: String, pass: String, domain: String, proxy: String) {
        core.clearAllAuthInfo()
        core.clearAccounts()

        val authInfo = Factory.instance().createAuthInfo(user, null, pass, null, null, domain)
        core.addAuthInfo(authInfo)

        val identity = Factory.instance().createAddress("sip:$user@$domain") ?: return
        val serverAddr = if (proxy.isNotEmpty()) {
            Factory.instance().createAddress("sip:$proxy;transport=udp")
        } else {
            Factory.instance().createAddress("sip:$domain;transport=udp")
        } ?: return

        val params = core.createAccountParams().apply {
            identityAddress = identity
            serverAddress = serverAddr
            isRegisterEnabled = true
        }

        val account = core.createAccount(params)
        core.addAccount(account)
        core.defaultAccount = account
    }

    override fun onDestroy() {
        handler.removeCallbacks(iterateRunnable)
        core.removeListener(coreListener)
        core.stop()
        super.onDestroy()
    }
}
