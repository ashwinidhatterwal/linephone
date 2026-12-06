package com.bsnlvoip.dialer

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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

    private lateinit var bottomNav: BottomNavigationView
    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var autoZeroBadge: TextView

    private lateinit var tabKeypad: View
    private lateinit var tabRecents: View
    private lateinit var tabContacts: View

    private lateinit var dialDisplay: EditText
    private lateinit var dialPreviewText: TextView
    private lateinit var suggestionsAdapter: SuggestionsAdapter

    private lateinit var rvRecents: RecyclerView
    private lateinit var recentsPermissionBox: View
    private lateinit var recentsAdapter: RecentsAdapter

    private lateinit var rvContacts: RecyclerView
    private lateinit var searchContacts: EditText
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
    private lateinit var btnCallHold: ImageButton
    private lateinit var txtHoldLabel: TextView
    private lateinit var btnCallSpeaker: ImageButton
    private lateinit var txtSpeakerLabel: TextView
    private lateinit var btnCallAnswer: ImageButton

    private var toneGenerator: ToneGenerator? = null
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

        bottomNav = findViewById(R.id.bottomNav)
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
        updateDialPreviewAndSuggestions()
        refreshCallOverlay(SipManager.currentCall(), SipManager.currentCall()?.state)
        refreshRecents()
        refreshContacts()
    }

    override fun onStop() {
        SipManager.removeListener(this)
        timerHandler.removeCallbacks(callTimerRunnable)
        super.onStop()
    }

    override fun onDestroy() {
        try {
            toneGenerator?.release()
            toneGenerator = null
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun setupBottomNav() {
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
        val rvSuggestions = findViewById<RecyclerView>(R.id.rvSuggestions)
        suggestionsAdapter = SuggestionsAdapter { contact ->
            dialDisplay.setText(contact.number)
            updateDialPreviewAndSuggestions()
        }
        rvSuggestions.layoutManager = LinearLayoutManager(this)
        rvSuggestions.adapter = suggestionsAdapter

        val grid = findViewById<GridLayout>(R.id.dialpadGrid)
        val keys = listOf(
            "1" to "", "2" to "ABC", "3" to "DEF",
            "4" to "GHI", "5" to "JKL", "6" to "MNO",
            "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
            "*" to "", "0" to "+", "#" to ""
        )

        val keySizePx = dpToPx(70)
        val keyMarginPx = dpToPx(7)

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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f)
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
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                playKeyTone(digit[0])
                dialDisplay.append(digit)
                updateDialPreviewAndSuggestions()
            }

            if (digit == "0") {
                keyLayout.setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    dialDisplay.append("+")
                    updateDialPreviewAndSuggestions()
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
                updateDialPreviewAndSuggestions()
            }
        }
        btnBackspace.setOnLongClickListener {
            dialDisplay.setText("")
            updateDialPreviewAndSuggestions()
            true
        }

        findViewById<ImageButton>(R.id.btnDialCall).setOnClickListener {
            val raw = dialDisplay.text.toString().trim()
            if (raw.isNotEmpty()) {
                requestCall(raw, null)
            }
        }
    }

    private fun playKeyTone(digit: Char) {
        if (!SipManager.isKeypadTonesEnabled(this)) return
        try {
            if (toneGenerator == null) {
                toneGenerator = ToneGenerator(AudioManager.STREAM_DTMF, 65)
            }
            val tone = when (digit) {
                '0' -> ToneGenerator.TONE_DTMF_0
                '1' -> ToneGenerator.TONE_DTMF_1
                '2' -> ToneGenerator.TONE_DTMF_2
                '3' -> ToneGenerator.TONE_DTMF_3
                '4' -> ToneGenerator.TONE_DTMF_4
                '5' -> ToneGenerator.TONE_DTMF_5
                '6' -> ToneGenerator.TONE_DTMF_6
                '7' -> ToneGenerator.TONE_DTMF_7
                '8' -> ToneGenerator.TONE_DTMF_8
                '9' -> ToneGenerator.TONE_DTMF_9
                '*' -> ToneGenerator.TONE_DTMF_S
                '#' -> ToneGenerator.TONE_DTMF_P
                else -> return
            }
            toneGenerator?.startTone(tone, 80)
        } catch (_: Exception) {
        }
    }

    private fun updateDialPreviewAndSuggestions() {
        val raw = dialDisplay.text.toString().trim()
        if (raw.isEmpty()) {
            dialPreviewText.text = ""
            suggestionsAdapter.submitList(emptyList())
            return
        }
        val formatted = SipManager.formatForBsnl(raw, SipManager.isAutoZeroEnabled(this))
        dialPreviewText.text = if (formatted != raw) "Will dial: $formatted" else ""
        suggestionsAdapter.submitList(PhoneRepository.searchT9(raw))
    }

    private fun loadNumberIntoKeypad(number: String) {
        dialDisplay.setText(number)
        updateDialPreviewAndSuggestions()
        bottomNav.selectedItemId = R.id.nav_keypad
    }

    private fun copyNumber(number: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Phone Number", number))
        Toast.makeText(this, "Copied $number", Toast.LENGTH_SHORT).show()
    }

    private fun setupRecents() {
        rvRecents = findViewById(R.id.rvRecents)
        recentsPermissionBox = findViewById(R.id.recentsPermissionBox)
        recentsAdapter = RecentsAdapter(
            onCallClick = { item -> requestCall(item.number, item.name) },
            onEditClick = { item -> loadNumberIntoKeypad(item.number) },
            onCopyClick = { item -> copyNumber(item.number) }
        )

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
            PhoneRepository.loadRecentCallsAsync(this) { list ->
                recentsAdapter.submitList(list)
            }
        } else {
            recentsPermissionBox.visibility = View.VISIBLE
            rvRecents.visibility = View.GONE
        }
    }

    private fun setupContacts() {
        rvContacts = findViewById(R.id.rvContacts)
        searchContacts = findViewById(R.id.searchContacts)
        contactsPermissionBox = findViewById(R.id.contactsPermissionBox)
        contactsAdapter = ContactsAdapter(
            onCallClick = { item -> requestCall(item.number, item.name) },
            onEditClick = { item -> loadNumberIntoKeypad(item.number) },
            onCopyClick = { item -> copyNumber(item.number) }
        )

        rvContacts.layoutManager = LinearLayoutManager(this)
        rvContacts.adapter = contactsAdapter
        rvContacts.addItemDecoration(DividerItemDecoration(this, DividerItemDecoration.VERTICAL))

        searchContacts.addTextChangedListener(object : TextWatcher {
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
            PhoneRepository.loadContactsAsync(this) { list ->
                contactsAdapter.setFullList(list, searchContacts.text?.toString().orEmpty())
                updateDialPreviewAndSuggestions()
            }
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
        btnCallHold = findViewById(R.id.btnCallHold)
        txtHoldLabel = findViewById(R.id.txtHoldLabel)
        btnCallSpeaker = findViewById(R.id.btnCallSpeaker)
        txtSpeakerLabel = findViewById(R.id.txtSpeakerLabel)
        btnCallAnswer = findViewById(R.id.btnCallAnswer)

        val dtmfDigits = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#')
        val btnSize = dpToPx(56)
        val margin = dpToPx(6)
        dtmfDigits.forEach { ch ->
            val btn = TextView(this).apply {
                text = ch.toString()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_call_control)
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    SipManager.sendDtmf(ch)
                }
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

        btnCallHold.setOnClickListener {
            val held = SipManager.toggleHold()
            btnCallHold.setBackgroundResource(
                if (held) R.drawable.bg_call_control_active else R.drawable.bg_call_control
            )
            txtHoldLabel.text = if (held) "Resume" else "Hold"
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

    private fun resetCallControlButtons() {
        btnCallMute.setImageResource(R.drawable.ic_mic)
        btnCallMute.setBackgroundResource(R.drawable.bg_call_control)
        txtMuteLabel.text = "Mute"
        btnCallHold.setBackgroundResource(R.drawable.bg_call_control)
        txtHoldLabel.text = "Hold"
        btnCallSpeaker.setBackgroundResource(R.drawable.bg_call_control)
        txtSpeakerLabel.text = "Speaker"
    }

    private fun requestCall(rawNumber: String, displayName: String?) {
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

        val formatted = SipManager.formatForBsnl(rawNumber, SipManager.isAutoZeroEnabled(this))
        if (formatted.isEmpty()) return

        if (SipManager.isConfirmCallEnabled(this)) {
            val label = if (!displayName.isNullOrBlank() && displayName != rawNumber) {
                "$displayName\n$formatted"
            } else {
                formatted
            }
            AlertDialog.Builder(this)
                .setTitle("Call via LandlineFi?")
                .setMessage(label)
                .setPositiveButton("Call") { _, _ -> executeCall(rawNumber) }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            executeCall(rawNumber)
        }
    }

    private fun executeCall(rawNumber: String) {
        val dialed = SipManager.placeCall(this, rawNumber)
        if (dialed == null) {
            Toast.makeText(this, "Unable to place call. Check SIP settings.", Toast.LENGTH_SHORT).show()
        } else {
            dialDisplay.setText("")
            updateDialPreviewAndSuggestions()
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
            RegistrationState.Ok -> ContextCompat.getColor(this, R.color.status_ok) to "SIP: Ready"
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
            resetCallControlButtons()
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
                Call.State.Paused, Call.State.Pausing -> {
                    timerHandler.removeCallbacks(callTimerRunnable)
                    callStateLabel.text = "On Hold"
                }
                Call.State.Connected, Call.State.StreamsRunning -> {
                    if (callConnectedAtMs == 0L) {
                        callConnectedAtMs = System.currentTimeMillis()
                    }
                    timerHandler.removeCallbacks(callTimerRunnable)
                    timerHandler.post(callTimerRunnable)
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
