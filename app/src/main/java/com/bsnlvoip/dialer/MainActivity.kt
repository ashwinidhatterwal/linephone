package com.bsnlvoip.dialer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.linphone.core.Call
import org.linphone.core.RegistrationState
import java.util.Locale

class MainActivity : AppCompatActivity(), SipManager.Listener {

    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var autoZeroBadge: TextView

    private lateinit var tabKeypad: View
    private lateinit var tabRecents: View
    private lateinit var tabContacts: View

    private lateinit var dialDisplay: EditText
    private lateinit var dialPreviewText: TextView

    private lateinit var rvRecents: RecyclerView
    private lateinit var recentsPermissionBox: View
    private lateinit var recentsAdapter: RecentsAdapter

    private lateinit var rvContacts: RecyclerView
    private lateinit var contactsPermissionBox: View
    private lateinit var contactsAdapter: ContactsAdapter

    private lateinit var callOverlay: View
    private lateinit var callCallerName: TextView
    private lateinit var callCallerNumber: TextView
    private lateinit var callStateLabel: TextView
    private lateinit var dtmfGrid: GridLayout
    private lateinit var activeControlsRow: View
    private lateinit var btnCallMute: ImageButton
    private lateinit var txtMuteLabel: TextView
    private lateinit var btnCallSpeaker: ImageButton
    private lateinit var txtSpeakerLabel: TextView
    private lateinit var btnCallAnswer: ImageButton

    private val timerHandler = Handler(Looper.getMainLooper())
    private var callConnectedAtMs: Long = 0L
    private val callTimerRunnable = object : Runnable {
        override fun run() {
            if (callConnectedAtMs > 0L) {
                val elapsedSec = (System.currentTimeMillis() - callConnectedAtMs) / 1000L
                val mins = elapsedSec / 60
                val secs = elapsedSec % 60
                callStateLabel.text = String.format(Locale.US, "%02d:%02d", mins, secs)
                timerHandler.postDelayed(this, 1000L)
            }
        }
    }

    private val requiredPermissions = arrayOf(
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        SipManager.init(this)

        val toolbar = findViewById<MaterialToolbar>(R.id.topToolbar)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_settings) {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            } else {
                false
            }
        }

        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        autoZeroBadge = findViewById(R.id.autoZeroBadge)

        tabKeypad = findViewById(R.id.tabKeypad)
        tabRecents = findViewById(R.id.tabRecents)
        tabContacts = findViewById(R.id.tabContacts)

        dialDisplay = findViewById(R.id.dialDisplay)
        dialPreviewText = findViewById(R.id.dialPreviewText)

        setupDialpad()
        setupRecents()
        setupContacts()
        setupCallOverlay()
        setupBottomNav()

        requestMissingPermissions()
    }

    override fun onStart() {
        super.onStart()
        SipManager.addListener(this)
        updateRegistrationUi(SipManager.lastRegState, SipManager.lastRegMessage)
        autoZeroBadge.text = if (SipManager.isAutoZeroEnabled(this)) "Auto 0: ON" else "Auto 0: OFF"
        updateDialPreview()
        refreshCallOverlay(SipManager.currentCall(), SipManager.currentCall()?.state)
        refreshRecents()
        refreshContacts()
    }

    override fun onStop() {
        SipManager.removeListener(this)
        timerHandler.removeCallbacks(callTimerRunnable)
        super.onStop()
    }

    private fun setupBottomNav() {
        val bottomNav = findViewById<BottomNavigationView>(R.id.bottomNav)
        bottomNav.setOnItemSelectedListener { item ->
            tabKeypad.visibility = View.GONE
            tabRecents.visibility = View.GONE
            tabContacts.visibility = View.GONE

            when (item.itemId) {
                R.id.nav_keypad -> tabKeypad.visibility = View.VISIBLE
                R.id.nav_recents -> {
                    tabRecents.visibility = View.VISIBLE
                    refreshRecents()
                }
                R.id.nav_contacts -> {
                    tabContacts.visibility = View.VISIBLE
                    refreshContacts()
                }
            }
            true
        }
    }

    private fun setupDialpad() {
        val grid = findViewById<GridLayout>(R.id.dialpadGrid)
        val keys = listOf(
            "1" to "", "2" to "ABC", "3" to "DEF",
            "4" to "GHI", "5" to "JKL", "6" to "MNO",
            "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
            "*" to "", "0" to "+", "#" to ""
        )

        val keySizePx = dpToPx(74)
        val keyMarginPx = dpToPx(8)

        keys.forEach { (digit, letters) ->
            val keyLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_dial_key)
                isClickable = true
                isFocusable = true
            }

            val tvDigit = TextView(this).apply {
                text = digit
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                gravity = Gravity.CENTER
            }
            keyLayout.addView(tvDigit)

            if (letters.isNotEmpty()) {
                val tvSub = TextView(this).apply {
                    text = letters
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                    gravity = Gravity.CENTER
                }
                keyLayout.addView(tvSub)
            }

            keyLayout.setOnClickListener {
                dialDisplay.append(digit)
                updateDialPreview()
            }

            if (digit == "0") {
                keyLayout.setOnLongClickListener {
                    dialDisplay.append("+")
                    updateDialPreview()
                    true
                }
            }

            val params = GridLayout.LayoutParams().apply {
                width = keySizePx
                height = keySizePx
                setMargins(keyMarginPx, keyMarginPx, keyMarginPx, keyMarginPx)
            }
            grid.addView(keyLayout, params)
        }

        val btnBackspace = findViewById<ImageButton>(R.id.btnBackspace)
        btnBackspace.setOnClickListener {
            val current = dialDisplay.text.toString()
            if (current.isNotEmpty()) {
                dialDisplay.setText(current.dropLast(1))
                updateDialPreview()
            }
        }
        btnBackspace.setOnLongClickListener {
            dialDisplay.setText("")
            updateDialPreview()
            true
        }

        findViewById<ImageButton>(R.id.btnDialCall).setOnClickListener {
            val raw = dialDisplay.text.toString().trim()
            if (raw.isNotEmpty()) {
                initiateCall(raw)
            }
        }
    }

    private fun updateDialPreview() {
        val raw = dialDisplay.text.toString().trim()
        if (raw.isEmpty()) {
            dialPreviewText.text = ""
            return
        }
        val formatted = SipManager.formatForBsnl(raw, SipManager.isAutoZeroEnabled(this))
        dialPreviewText.text = if (formatted != raw) {
            "BSNL will dial: $formatted"
        } else {
            ""
        }
    }

    private fun setupRecents() {
        rvRecents = findViewById(R.id.rvRecents)
        recentsPermissionBox = findViewById(R.id.recentsPermissionBox)
        recentsAdapter = RecentsAdapter { item -> initiateCall(item.number) }

        rvRecents.layoutManager = LinearLayoutManager(this)
        rvRecents.adapter = recentsAdapter
        rvRecents.addItemDecoration(DividerItemDecoration(this, DividerItemDecoration.VERTICAL))

        findViewById<Button>(R.id.btnGrantRecents).setOnClickListener {
            requestMissingPermissions()
        }
    }

    private fun refreshRecents() {
        if (PhoneRepository.hasCallLogPermission(this)) {
            recentsPermissionBox.visibility = View.GONE
            rvRecents.visibility = View.VISIBLE
            recentsAdapter.submitList(PhoneRepository.loadRecentCalls(this))
        } else {
            recentsPermissionBox.visibility = View.VISIBLE
            rvRecents.visibility = View.GONE
        }
    }

    private fun setupContacts() {
        rvContacts = findViewById(R.id.rvContacts)
        contactsPermissionBox = findViewById(R.id.contactsPermissionBox)
        contactsAdapter = ContactsAdapter { item -> initiateCall(item.number) }

        rvContacts.layoutManager = LinearLayoutManager(this)
        rvContacts.adapter = contactsAdapter
        rvContacts.addItemDecoration(DividerItemDecoration(this, DividerItemDecoration.VERTICAL))

        findViewById<EditText>(R.id.searchContacts).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                contactsAdapter.filter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        findViewById<Button>(R.id.btnGrantContacts).setOnClickListener {
            requestMissingPermissions()
        }
    }

    private fun refreshContacts() {
        if (PhoneRepository.hasContactsPermission(this)) {
            contactsPermissionBox.visibility = View.GONE
            rvContacts.visibility = View.VISIBLE
            contactsAdapter.submitList(PhoneRepository.loadContacts(this))
        } else {
            contactsPermissionBox.visibility = View.VISIBLE
            rvContacts.visibility = View.GONE
        }
    }

    private fun setupCallOverlay() {
        callOverlay = findViewById(R.id.callOverlay)
        callCallerName = findViewById(R.id.callCallerName)
        callCallerNumber = findViewById(R.id.callCallerNumber)
        callStateLabel = findViewById(R.id.callStateLabel)
        dtmfGrid = findViewById(R.id.dtmfGrid)
        activeControlsRow = findViewById(R.id.activeControlsRow)
        btnCallMute = findViewById(R.id.btnCallMute)
        txtMuteLabel = findViewById(R.id.txtMuteLabel)
        btnCallSpeaker = findViewById(R.id.btnCallSpeaker)
        txtSpeakerLabel = findViewById(R.id.txtSpeakerLabel)
        btnCallAnswer = findViewById(R.id.btnCallAnswer)

        val dtmfDigits = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#')
        val btnSize = dpToPx(58)
        val margin = dpToPx(6)
        dtmfDigits.forEach { ch ->
            val btn = TextView(this).apply {
                text = ch.toString()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_call_control)
                setOnClickListener { SipManager.sendDtmf(ch) }
            }
            val p = GridLayout.LayoutParams().apply {
                width = btnSize
                height = btnSize
                setMargins(margin, margin, margin, margin)
            }
            dtmfGrid.addView(btn, p)
        }

        findViewById<ImageButton>(R.id.btnCallDtmf).setOnClickListener {
            dtmfGrid.visibility = if (dtmfGrid.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        btnCallMute.setOnClickListener {
            val muted = SipManager.toggleMute()
            btnCallMute.setImageResource(if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic)
            btnCallMute.setBackgroundResource(
                if (muted) R.drawable.bg_call_control_active else R.drawable.bg_call_control
            )
            txtMuteLabel.text = if (muted) "Unmute" else "Mute"
        }

        btnCallSpeaker.setOnClickListener {
            val speakerOn = SipManager.toggleSpeaker()
            btnCallSpeaker.setBackgroundResource(
                if (speakerOn) R.drawable.bg_call_control_active else R.drawable.bg_call_control
            )
            txtSpeakerLabel.text = if (speakerOn) "Speaker ON" else "Speaker"
        }

        btnCallAnswer.setOnClickListener { SipManager.acceptCall() }
        findViewById<ImageButton>(R.id.btnCallHangup).setOnClickListener { SipManager.hangUpAll() }
    }

    private fun initiateCall(rawNumber: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestMissingPermissions()
            Toast.makeText(this, "Microphone permission is required for calls", Toast.LENGTH_SHORT).show()
            return
        }

        val domain = SipManager.getPrefs(this).getString("domain", "").orEmpty()
        if (domain.isEmpty()) {
            Toast.makeText(this, "Configure SIP settings first (gear icon)", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, SettingsActivity::class.java))
            return
        }

        val dialed = SipManager.placeCall(this, rawNumber)
        if (dialed == null) {
            Toast.makeText(this, "Unable to place call. Check SIP settings.", Toast.LENGTH_SHORT).show()
        } else {
            dialDisplay.setText("")
            updateDialPreview()
        }
    }

    override fun onRegistrationChanged(state: RegistrationState, message: String) {
        updateRegistrationUi(state, message)
    }

    override fun onCallChanged(call: Call?, state: Call.State?, message: String) {
        refreshCallOverlay(call, state)
        if (state == Call.State.Released || state == Call.State.End) {
            refreshRecents()
        }
    }

    private fun updateRegistrationUi(state: RegistrationState, message: String) {
        val (dotColor, label) = when (state) {
            RegistrationState.Ok -> ContextCompat.getColor(this, R.color.status_ok) to "SIP: Registered"
            RegistrationState.Progress -> ContextCompat.getColor(this, R.color.status_pending) to "SIP: Connecting..."
            RegistrationState.Failed -> ContextCompat.getColor(this, R.color.status_err) to "SIP: Failed ($message)"
            RegistrationState.Cleared -> ContextCompat.getColor(this, R.color.status_err) to "SIP: Disconnected"
            else -> ContextCompat.getColor(this, R.color.status_err) to "SIP: Not Configured (Tap Gear)"
        }
        statusText.text = label
        (statusDot.background as? GradientDrawable)?.setColor(dotColor)
    }

    private fun refreshCallOverlay(call: Call?, state: Call.State?) {
        if (call == null || state == null || state == Call.State.Released || state == Call.State.End || state == Call.State.Error) {
            callOverlay.visibility = View.GONE
            dtmfGrid.visibility = View.GONE
            callConnectedAtMs = 0L
            timerHandler.removeCallbacks(callTimerRunnable)
            return
        }

        callOverlay.visibility = View.VISIBLE
        val remoteNum = call.remoteAddress.username ?: call.remoteAddress.asStringUriOnly()
        val contactName = PhoneRepository.lookupContactName(this, remoteNum)
            ?: PhoneRepository.lookupContactName(this, remoteNum.removePrefix("0"))
        callCallerName.text = contactName ?: remoteNum
        callCallerNumber.text = if (contactName != null) remoteNum else ""

        if (state == Call.State.IncomingReceived) {
            btnCallAnswer.visibility = View.VISIBLE
            activeControlsRow.visibility = View.INVISIBLE
            callStateLabel.text = "Incoming Call..."
        } else {
            btnCallAnswer.visibility = View.GONE
            activeControlsRow.visibility = View.VISIBLE
            when (state) {
                Call.State.OutgoingInit, Call.State.OutgoingProgress -> callStateLabel.text = "Dialing..."
                Call.State.OutgoingRinging -> callStateLabel.text = "Ringing..."
                Call.State.Connected, Call.State.StreamsRunning -> {
                    if (callConnectedAtMs == 0L) {
                        callConnectedAtMs = System.currentTimeMillis()
                        timerHandler.removeCallbacks(callTimerRunnable)
                        timerHandler.post(callTimerRunnable)
                    }
                }
                else -> callStateLabel.text = state.name
            }
        }
    }

    private fun requestMissingPermissions() {
        val missing = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 200)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshRecents()
        refreshContacts()
    }

    private fun dpToPx(dp: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
}
