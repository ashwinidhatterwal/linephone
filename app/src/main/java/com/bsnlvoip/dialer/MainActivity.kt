package com.bsnlvoip.dialer

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import org.linphone.core.AudioDevice
import org.linphone.core.Call
import org.linphone.core.RegistrationState
import java.util.Locale

class MainActivity : AppCompatActivity(), SipManager.Listener {

    private var activeTab = 0 // 0=Dial, 1=Contacts, 2=Favorites

    private lateinit var tvHeaderTitle: TextView
    private lateinit var statusDot: View
    private lateinit var statusText: TextView

    private lateinit var navIconDial: ImageView
    private lateinit var navLabelDial: TextView
    private lateinit var navIconContacts: ImageView
    private lateinit var navLabelContacts: TextView
    private lateinit var navIconFavorites: ImageView
    private lateinit var navLabelFavorites: TextView

    private lateinit var tabDial: View
    private lateinit var tabContacts: View
    private lateinit var tabFavorites: View

    private lateinit var keypadSheet: View
    private lateinit var btnShowKeypadFab: ImageButton
    private lateinit var dialNumberStrip: View
    private lateinit var dialDisplay: TextView
    private lateinit var dialPreviewText: TextView
    private lateinit var btnBackspace: ImageButton

    private lateinit var rvRecents: RecyclerView
    private lateinit var rvSuggestions: RecyclerView
    private lateinit var recentsPermissionBox: View
    private lateinit var recentsEmptyText: TextView
    private lateinit var recentsAdapter: RecentsAdapter
    private lateinit var suggestionsAdapter: SuggestionsAdapter

    private lateinit var rvContacts: RecyclerView
    private lateinit var searchContacts: EditText
    private lateinit var contactsPermissionBox: View
    private lateinit var contactsEmptyText: TextView
    private lateinit var contactsAdapter: ContactsAdapter

    private lateinit var rvFavorites: RecyclerView
    private lateinit var favoritesEmptyText: TextView
    private lateinit var tvSpeedDialSummary: TextView
    private lateinit var favoritesAdapter: FavoritesAdapter

    private lateinit var callOverlay: View
    private lateinit var callCallerAvatar: TextView
    private lateinit var callCallerName: TextView
    private lateinit var callCallerNumber: TextView
    private lateinit var callStateLabel: TextView
    private lateinit var dtmfPreviewText: TextView
    private lateinit var dtmfGrid: GridLayout
    private lateinit var activeControlsRow: View
    private lateinit var btnCallMute: ImageButton
    private lateinit var txtMuteLabel: TextView
    private lateinit var btnCallHold: ImageButton
    private lateinit var txtHoldLabel: TextView
    private lateinit var btnCallDtmf: ImageButton
    private lateinit var btnCallAudio: ImageButton
    private lateinit var txtAudioLabel: TextView
    private lateinit var answerBtnContainer: View
    private lateinit var txtHangupLabel: TextView

    private var toneGenerator: ToneGenerator? = null
    private val timerHandler = Handler(Looper.getMainLooper())
    private var callConnectedAtMs: Long = 0L
    private var isNightMode = false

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        updateStatusBarIcons(darkOverlayVisible = false)

        SipManager.init(this)

        val topBarContainer = findViewById<View>(R.id.topBarContainer)
        val bottomNavContainer = findViewById<View>(R.id.bottomNavContainer)
        callOverlay = findViewById(R.id.callOverlay)

        // Single clean inset application so bottom bar sits flush above the gesture bar
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootContainer)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topBarContainer.setPadding(0, bars.top, 0, 0)
            bottomNavContainer.setPadding(0, 0, 0, bars.bottom)
            callOverlay.setPadding(dpToPx(24), bars.top + dpToPx(16), dpToPx(24), bars.bottom + dpToPx(16))
            insets
        }

        tvHeaderTitle = findViewById(R.id.tvHeaderTitle)
        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)

        navIconDial = findViewById(R.id.navIconDial)
        navLabelDial = findViewById(R.id.navLabelDial)
        navIconContacts = findViewById(R.id.navIconContacts)
        navLabelContacts = findViewById(R.id.navLabelContacts)
        navIconFavorites = findViewById(R.id.navIconFavorites)
        navLabelFavorites = findViewById(R.id.navLabelFavorites)

        findViewById<View>(R.id.statusPill).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<View>(R.id.btnTopSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<View>(R.id.btnTopSearch).setOnClickListener {
            selectTab(1)
            searchContacts.requestFocus()
        }

        tabDial = findViewById(R.id.tabDial)
        tabContacts = findViewById(R.id.tabContacts)
        tabFavorites = findViewById(R.id.tabFavorites)

        keypadSheet = findViewById(R.id.keypadSheet)
        btnShowKeypadFab = findViewById(R.id.btnShowKeypadFab)
        dialNumberStrip = findViewById(R.id.dialNumberStrip)
        dialDisplay = findViewById(R.id.dialDisplay)
        dialPreviewText = findViewById(R.id.dialPreviewText)
        btnBackspace = findViewById(R.id.btnBackspace)

        setupDialTab()
        setupContactsTab()
        setupFavoritesTab()
        setupCallOverlay()
        setupBottomBar()
        setupBackHandler()

        selectTab(0)
        requestMissingPermissions()
    }

    // Pressing Volume Up / Down / Mute immediately silences an incoming call ringtone
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && SipManager.isIncomingRinging()) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_VOLUME_MUTE -> {
                    SipManager.silenceRingtone()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun updateStatusBarIcons(darkOverlayVisible: Boolean) {
        val lightIcons = darkOverlayVisible || isNightMode
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !lightIcons
    }

    private fun setupBottomBar() {
        findViewById<View>(R.id.navBtnDial).setOnClickListener { selectTab(0) }
        findViewById<View>(R.id.navBtnContacts).setOnClickListener { selectTab(1) }
        findViewById<View>(R.id.navBtnFavorites).setOnClickListener { selectTab(2) }
    }

    private fun selectTab(index: Int) {
        activeTab = index
        tabDial.visibility = if (index == 0) View.VISIBLE else View.GONE
        tabContacts.visibility = if (index == 1) View.VISIBLE else View.GONE
        tabFavorites.visibility = if (index == 2) View.VISIBLE else View.GONE

        val activeColor = ContextCompat.getColor(this, R.color.nav_active)
        val inactiveColor = ContextCompat.getColor(this, R.color.nav_inactive)

        fun styleTab(icon: ImageView, label: TextView, selected: Boolean) {
            val c = if (selected) activeColor else inactiveColor
            icon.imageTintList = ColorStateList.valueOf(c)
            label.setTextColor(c)
            label.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }

        styleTab(navIconDial, navLabelDial, index == 0)
        styleTab(navIconContacts, navLabelContacts, index == 1)
        styleTab(navIconFavorites, navLabelFavorites, index == 2)

        when (index) {
            0 -> {
                tvHeaderTitle.text = "Dial"
                refreshRecents()
            }
            1 -> {
                tvHeaderTitle.text = "Contacts"
                refreshContacts()
            }
            2 -> {
                tvHeaderTitle.text = "Favorites"
                refreshFavoritesList()
                refreshSpeedDialSummary()
            }
        }
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (callOverlay.visibility == View.VISIBLE) {
                    if (dtmfGrid.visibility == View.VISIBLE) {
                        toggleDtmfPanel(false)
                    } else {
                        moveTaskToBack(true)
                    }
                    return
                }
                if (activeTab != 0) {
                    selectTab(0)
                    return
                }
                if (dialDisplay.text.isNotEmpty()) {
                    dialDisplay.text = ""
                    updateDialState()
                    return
                }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        })
    }

    override fun onStart() {
        super.onStart()
        SipManager.addListener(this)
        SipKeepAliveService.startOrSync(this)
        updateRegistrationUi(SipManager.lastRegState, SipManager.lastRegMessage)
        updateDialState()
        refreshCallOverlay(SipManager.currentCall(), SipManager.currentCall()?.state)
        refreshRecents()
        refreshContacts()
        refreshSpeedDialSummary()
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

    private fun setupDialTab() {
        rvRecents = findViewById(R.id.rvRecents)
        recentsPermissionBox = findViewById(R.id.recentsPermissionBox)
        recentsEmptyText = findViewById(R.id.recentsEmptyText)
        recentsAdapter = RecentsAdapter(
            onCallClick = { item -> requestCall(item.number, item.name) },
            onEditClick = { item -> loadNumberIntoKeypad(item.number) },
            onCopyClick = { item -> copyNumber(item.number) }
        )
        rvRecents.layoutManager = LinearLayoutManager(this)
        rvRecents.adapter = recentsAdapter
        rvRecents.addItemDecoration(DividerItemDecoration(this, DividerItemDecoration.VERTICAL))

        findViewById<MaterialButton>(R.id.btnGrantRecents).setOnClickListener {
            requestMissingPermissions()
        }

        rvSuggestions = findViewById(R.id.rvSuggestions)
        suggestionsAdapter = SuggestionsAdapter { contact ->
            dialDisplay.text = contact.number
            updateDialState()
        }
        rvSuggestions.layoutManager = LinearLayoutManager(this)
        rvSuggestions.adapter = suggestionsAdapter
        rvSuggestions.addItemDecoration(DividerItemDecoration(this, DividerItemDecoration.VERTICAL))

        // Authentic iPhone Circular Frosted Keypad
        val grid = findViewById<GridLayout>(R.id.dialpadGrid)
        val keys = listOf(
            "1" to "", "2" to "ABC", "3" to "DEF",
            "4" to "GHI", "5" to "JKL", "6" to "MNO",
            "7" to "PQRS", "8" to "TUV", "9" to "WXYZ",
            "*" to "", "0" to "+", "#" to ""
        )

        val keySizePx = dpToPx(64)
        val keyMarginH = dpToPx(12)
        val keyMarginV = dpToPx(5)

        keys.forEach { (digit, letters) ->
            val keyLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_ios_key)
                isClickable = true
                isFocusable = true
            }

            val tvDigit = TextView(this).apply {
                text = digit
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            keyLayout.addView(tvDigit)

            if (letters.isNotEmpty()) {
                val tvSub = TextView(this).apply {
                    text = letters
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                    letterSpacing = 0.1f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                }
                keyLayout.addView(tvSub)
            }

            keyLayout.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                playKeyTone(digit[0])
                dialDisplay.append(digit)
                updateDialState()
            }

            val ch = digit[0]
            if (ch == '0') {
                keyLayout.setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    dialDisplay.append("+")
                    updateDialState()
                    true
                }
            } else if (ch in '2'..'9') {
                keyLayout.setOnLongClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    val assigned = FavoritesStore.getSpeedDial(this, ch)
                    if (assigned != null) {
                        requestCall(assigned.second, assigned.first)
                    } else {
                        Toast.makeText(
                            this,
                            "Speed dial $ch is empty. Assign from Contacts → Key.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    true
                }
            }

            val params = GridLayout.LayoutParams().apply {
                width = keySizePx
                height = keySizePx
                setMargins(keyMarginH, keyMarginV, keyMarginH, keyMarginV)
            }
            grid.addView(keyLayout, params)
        }

        findViewById<ImageButton>(R.id.btnHideKeypad).setOnClickListener {
            setKeypadVisible(false)
        }
        btnShowKeypadFab.setOnClickListener {
            setKeypadVisible(true)
        }

        btnBackspace.setOnClickListener {
            val current = dialDisplay.text.toString()
            if (current.isNotEmpty()) {
                dialDisplay.text = current.dropLast(1)
                updateDialState()
            }
        }
        btnBackspace.setOnLongClickListener {
            if (dialDisplay.text.isNotEmpty()) {
                dialDisplay.text = ""
                updateDialState()
            }
            true
        }

        findViewById<ImageButton>(R.id.btnDialCall).setOnClickListener {
            val raw = dialDisplay.text.toString().trim()
            if (raw.isNotEmpty()) {
                requestCall(raw, null)
            } else {
                val last = recentsAdapter.currentList.firstOrNull()?.number
                if (!last.isNullOrBlank()) {
                    dialDisplay.text = last
                    updateDialState()
                }
            }
        }
    }

    private fun setKeypadVisible(visible: Boolean) {
        keypadSheet.visibility = if (visible) View.VISIBLE else View.GONE
        btnShowKeypadFab.visibility = if (visible) View.GONE else View.VISIBLE
    }

    private fun updateDialState() {
        val raw = dialDisplay.text.toString().trim()
        val hasDigits = raw.isNotEmpty()
        dialNumberStrip.visibility = if (hasDigits) View.VISIBLE else View.GONE
        btnBackspace.alpha = if (hasDigits) 1.0f else 0.35f

        if (!hasDigits) {
            dialPreviewText.text = ""
            dialPreviewText.visibility = View.GONE
            rvSuggestions.visibility = View.GONE
            suggestionsAdapter.submitList(emptyList())
            updateRecentsVisibility()
            return
        }

        val formatted = SipManager.formatForBsnl(raw, SipManager.isAutoZeroEnabled(this))
        if (formatted != raw) {
            dialPreviewText.text = "BSNL dials: $formatted"
            dialPreviewText.visibility = View.VISIBLE
        } else {
            dialPreviewText.visibility = View.GONE
        }

        val matches = PhoneRepository.searchT9(raw)
        if (matches.isNotEmpty()) {
            suggestionsAdapter.submitList(matches)
            rvSuggestions.visibility = View.VISIBLE
            rvRecents.visibility = View.GONE
            recentsEmptyText.visibility = View.GONE
            recentsPermissionBox.visibility = View.GONE
        } else {
            rvSuggestions.visibility = View.GONE
            updateRecentsVisibility()
        }
    }

    private fun updateRecentsVisibility() {
        if (rvSuggestions.visibility == View.VISIBLE) return
        if (!PhoneRepository.hasCallLogPermission(this)) {
            recentsPermissionBox.visibility = View.VISIBLE
            recentsEmptyText.visibility = View.GONE
            rvRecents.visibility = View.GONE
        } else {
            recentsPermissionBox.visibility = View.GONE
            val empty = recentsAdapter.currentList.isEmpty()
            recentsEmptyText.visibility = if (empty) View.VISIBLE else View.GONE
            rvRecents.visibility = if (empty) View.GONE else View.VISIBLE
        }
    }

    private fun loadNumberIntoKeypad(number: String) {
        dialDisplay.text = number
        selectTab(0)
        setKeypadVisible(true)
        updateDialState()
    }

    private fun copyNumber(number: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Phone Number", number))
        Toast.makeText(this, "Copied $number", Toast.LENGTH_SHORT).show()
    }

    private fun refreshRecents() {
        if (PhoneRepository.hasCallLogPermission(this)) {
            PhoneRepository.loadRecentCallsAsync(this) { list ->
                recentsAdapter.submitList(list) {
                    updateRecentsVisibility()
                }
            }
        } else {
            updateRecentsVisibility()
        }
    }

    private fun setupContactsTab() {
        rvContacts = findViewById(R.id.rvContacts)
        searchContacts = findViewById(R.id.searchContacts)
        contactsPermissionBox = findViewById(R.id.contactsPermissionBox)
        contactsEmptyText = findViewById(R.id.contactsEmptyText)

        contactsAdapter = ContactsAdapter(
            isFavCheck = { FavoritesStore.isFavorite(this, it.id) },
            onCallClick = { item -> requestCall(item.number, item.name) },
            onEditClick = { item -> loadNumberIntoKeypad(item.number) },
            onFavClick = { item ->
                val pinned = FavoritesStore.toggleFavorite(this, item.id)
                refreshFavoritesList()
                Toast.makeText(
                    this,
                    if (pinned) "Pinned ${item.name} to Favorites" else "Removed from Favorites",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onSpeedDialClick = { item -> showSpeedDialPicker(item) }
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

        findViewById<MaterialButton>(R.id.btnGrantContacts).setOnClickListener {
            requestMissingPermissions()
        }
    }

    private fun setupFavoritesTab() {
        rvFavorites = findViewById(R.id.rvFavorites)
        favoritesEmptyText = findViewById(R.id.favoritesEmptyText)
        tvSpeedDialSummary = findViewById(R.id.tvSpeedDialSummary)

        favoritesAdapter = FavoritesAdapter { contact ->
            val options = arrayOf("Call ${contact.number}", "Open in Keypad", "Unpin Favorite")
            AlertDialog.Builder(this)
                .setTitle(contact.name)
                .setItems(options) { _, which ->
                    when (which) {
                        0 -> requestCall(contact.number, contact.name)
                        1 -> loadNumberIntoKeypad(contact.number)
                        2 -> {
                            FavoritesStore.toggleFavorite(this, contact.id)
                            refreshFavoritesList()
                            contactsAdapter.notifyDataSetChanged()
                        }
                    }
                }
                .show()
        }

        rvFavorites.layoutManager = LinearLayoutManager(this)
        rvFavorites.adapter = favoritesAdapter
    }

    private fun refreshFavoritesList() {
        val favIds = FavoritesStore.getFavoriteIds(this)
        val favContacts = PhoneRepository.cachedContacts.filter { favIds.contains(it.id) }
        favoritesAdapter.submitList(favContacts)
        val empty = favContacts.isEmpty()
        favoritesEmptyText.visibility = if (empty) View.VISIBLE else View.GONE
        rvFavorites.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private fun refreshSpeedDialSummary() {
        val all = FavoritesStore.getAllSpeedDials(this)
        tvSpeedDialSummary.text = if (all.isEmpty()) {
            "No speed dials assigned yet. Assign from Contacts → Key."
        } else {
            all.joinToString("  •  ") { (key, pair) -> "$key: ${pair.first}" }
        }
    }

    private fun showSpeedDialPicker(contact: ContactItem) {
        val digits = ('2'..'9').toList()
        val labels = digits.map { d ->
            val existing = FavoritesStore.getSpeedDial(this, d)
            if (existing != null) "Key $d — ${existing.first}" else "Key $d — (Empty)"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Assign Speed Dial for ${contact.name}")
            .setItems(labels) { _, which ->
                val key = digits[which]
                FavoritesStore.setSpeedDial(this, key, contact.name, contact.number)
                refreshSpeedDialSummary()
                Toast.makeText(
                    this,
                    "Long-press $key on Keypad to call ${contact.name}",
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshContacts() {
        if (PhoneRepository.hasContactsPermission(this)) {
            contactsPermissionBox.visibility = View.GONE
            PhoneRepository.loadContactsAsync(this) { list ->
                contactsAdapter.setFullList(list, searchContacts.text?.toString().orEmpty())
                contactsEmptyText.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                rvContacts.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
                refreshFavoritesList()
                updateDialState()
            }
        } else {
            contactsPermissionBox.visibility = View.VISIBLE
            contactsEmptyText.visibility = View.GONE
            rvContacts.visibility = View.GONE
        }
    }

    private fun setupCallOverlay() {
        callCallerAvatar = findViewById(R.id.callCallerAvatar)
        callCallerName = findViewById(R.id.callCallerName)
        callCallerNumber = findViewById(R.id.callCallerNumber)
        callStateLabel = findViewById(R.id.callStateLabel)
        dtmfPreviewText = findViewById(R.id.dtmfPreviewText)
        dtmfGrid = findViewById(R.id.dtmfGrid)
        activeControlsRow = findViewById(R.id.activeControlsRow)
        btnCallMute = findViewById(R.id.btnCallMute)
        txtMuteLabel = findViewById(R.id.txtMuteLabel)
        btnCallHold = findViewById(R.id.btnCallHold)
        txtHoldLabel = findViewById(R.id.txtHoldLabel)
        btnCallDtmf = findViewById(R.id.btnCallDtmf)
        btnCallAudio = findViewById(R.id.btnCallAudio)
        txtAudioLabel = findViewById(R.id.txtAudioLabel)
        answerBtnContainer = findViewById(R.id.answerBtnContainer)
        txtHangupLabel = findViewById(R.id.txtHangupLabel)

        val dtmfDigits = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#')
        val btnSize = dpToPx(54)
        val margin = dpToPx(6)
        dtmfDigits.forEach { ch ->
            val btn = TextView(this).apply {
                text = ch.toString()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_call_control)
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    playKeyTone(ch)
                    SipManager.sendDtmf(ch)
                    dtmfPreviewText.append(ch.toString())
                    dtmfPreviewText.visibility = View.VISIBLE
                }
            }
            val p = GridLayout.LayoutParams().apply {
                width = btnSize
                height = btnSize
                setMargins(margin, margin, margin, margin)
            }
            dtmfGrid.addView(btn, p)
        }

        btnCallDtmf.setOnClickListener {
            toggleDtmfPanel(dtmfGrid.visibility != View.VISIBLE)
        }

        btnCallMute.setOnClickListener {
            val muted = SipManager.toggleMute()
            btnCallMute.setImageResource(if (muted) R.drawable.ic_mic_off else R.drawable.ic_mic)
            styleCallControl(btnCallMute, muted)
            txtMuteLabel.text = if (muted) "Unmute" else "Mute"
        }

        btnCallHold.setOnClickListener {
            val held = SipManager.toggleHold()
            styleCallControl(btnCallHold, held)
            txtHoldLabel.text = if (held) "Resume" else "Hold"
        }

        btnCallAudio.setOnClickListener { handleAudioRouteButton() }
        findViewById<ImageButton>(R.id.btnCallAnswer).setOnClickListener { SipManager.acceptCall() }
        findViewById<ImageButton>(R.id.btnCallHangup).setOnClickListener { SipManager.hangUpAll() }
    }

    private fun styleCallControl(btn: ImageButton, active: Boolean) {
        btn.setBackgroundResource(if (active) R.drawable.bg_call_control_active else R.drawable.bg_call_control)
        btn.imageTintList = ColorStateList.valueOf(if (active) Color.BLACK else Color.WHITE)
    }

    private fun toggleDtmfPanel(show: Boolean) {
        dtmfGrid.visibility = if (show) View.VISIBLE else View.GONE
        callCallerAvatar.visibility = if (show) View.GONE else View.VISIBLE
        styleCallControl(btnCallDtmf, show)
    }

    private fun handleAudioRouteButton() {
        val outputs = SipManager.getAvailableAudioOutputs()
        if (outputs.isEmpty()) return

        val hasExtraDevice = outputs.any {
            it.type == AudioDevice.Type.Bluetooth ||
                it.type == AudioDevice.Type.Headset ||
                it.type == AudioDevice.Type.Headphones
        }

        if (!hasExtraDevice) {
            val current = SipManager.currentAudioOutputType()
            val targetType = if (current == AudioDevice.Type.Speaker) AudioDevice.Type.Earpiece else AudioDevice.Type.Speaker
            val target = outputs.firstOrNull { it.type == targetType } ?: return
            SipManager.selectAudioOutput(target)
            refreshAudioButtonUi()
        } else {
            val labels = outputs.map { device ->
                when (device.type) {
                    AudioDevice.Type.Speaker -> "Speaker"
                    AudioDevice.Type.Bluetooth -> "Bluetooth (${device.deviceName})"
                    AudioDevice.Type.Headset, AudioDevice.Type.Headphones -> "Wired Headset"
                    else -> "Phone Earpiece"
                }
            }.toTypedArray()

            AlertDialog.Builder(this)
                .setTitle("Audio Output")
                .setItems(labels) { _, which ->
                    SipManager.selectAudioOutput(outputs[which])
                    refreshAudioButtonUi()
                }
                .show()
        }
    }

    private fun refreshAudioButtonUi() {
        when (SipManager.currentAudioOutputType()) {
            AudioDevice.Type.Speaker -> {
                btnCallAudio.setImageResource(R.drawable.ic_speaker)
                styleCallControl(btnCallAudio, true)
                txtAudioLabel.text = "Speaker"
            }
            AudioDevice.Type.Bluetooth -> {
                btnCallAudio.setImageResource(R.drawable.ic_bluetooth)
                styleCallControl(btnCallAudio, true)
                txtAudioLabel.text = "Bluetooth"
            }
            else -> {
                btnCallAudio.setImageResource(R.drawable.ic_speaker)
                styleCallControl(btnCallAudio, false)
                txtAudioLabel.text = "Speaker"
            }
        }
    }

    private fun resetCallControlButtons() {
        btnCallMute.setImageResource(R.drawable.ic_mic)
        styleCallControl(btnCallMute, false)
        txtMuteLabel.text = "Mute"
        styleCallControl(btnCallHold, false)
        txtHoldLabel.text = "Hold"
        styleCallControl(btnCallDtmf, false)
        btnCallAudio.setImageResource(R.drawable.ic_speaker)
        styleCallControl(btnCallAudio, false)
        txtAudioLabel.text = "Speaker"
        dtmfPreviewText.text = ""
        dtmfPreviewText.visibility = View.GONE
        callCallerAvatar.visibility = View.VISIBLE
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
            toneGenerator?.startTone(tone, 70)
        } catch (_: Exception) {
        }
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
            Toast.makeText(this, "Configure SIP settings first", Toast.LENGTH_LONG).show()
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
                .setPositiveButton("Call") { _, _ -> executeCall(rawNumber, displayName) }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            executeCall(rawNumber, displayName)
        }
    }

    private fun executeCall(rawNumber: String, displayName: String?) {
        val dialed = SipManager.placeCall(this, rawNumber)
        if (dialed == null) {
            Toast.makeText(this, "Unable to place call. Check SIP settings.", Toast.LENGTH_SHORT).show()
        } else {
            val resolvedName = displayName ?: PhoneRepository.lookupContactNameFast(dialed)
            showOutgoingCallScreen(resolvedName, dialed)
            dialDisplay.text = ""
            updateDialState()
        }
    }

    private fun showOutgoingCallScreen(name: String?, number: String) {
        resetCallControlButtons()
        dtmfGrid.visibility = View.GONE
        callOverlay.visibility = View.VISIBLE
        updateStatusBarIcons(darkOverlayVisible = true)
        val title = name?.takeIf { it.isNotBlank() } ?: number
        callCallerName.text = title
        callCallerNumber.text = if (title != number) number else ""
        callCallerAvatar.text = title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#"
        answerBtnContainer.visibility = View.GONE
        activeControlsRow.visibility = View.VISIBLE
        txtHangupLabel.text = "End Call"
        callStateLabel.text = "Dialing..."
    }

    override fun onRegistrationChanged(state: RegistrationState, message: String) {
        updateRegistrationUi(state, message)
    }

    override fun onCallChanged(call: Call?, state: Call.State?, message: String) {
        if (state == Call.State.Error && message.isNotBlank()) {
            Toast.makeText(this, "Call failed: $message", Toast.LENGTH_LONG).show()
        }
        refreshCallOverlay(call, state)
        if (state == Call.State.Released || state == Call.State.End) {
            refreshRecents()
        }
    }

    private fun updateRegistrationUi(state: RegistrationState, message: String) {
        val (dotColor, label) = when (state) {
            RegistrationState.Ok -> ContextCompat.getColor(this, R.color.status_ok) to "Ready"
            RegistrationState.Progress -> ContextCompat.getColor(this, R.color.status_pending) to "Connecting"
            RegistrationState.Failed -> ContextCompat.getColor(this, R.color.status_err) to "Offline"
            RegistrationState.Cleared -> ContextCompat.getColor(this, R.color.status_pending) to message.ifBlank { "Standby" }
            else -> ContextCompat.getColor(this, R.color.status_err) to "Setup SIP"
        }
        statusText.text = label
        (statusDot.background as? GradientDrawable)?.setColor(dotColor)
    }

    private fun refreshCallOverlay(call: Call?, state: Call.State?) {
        if (call == null || state == null || state == Call.State.Released || state == Call.State.End || state == Call.State.Error) {
            callOverlay.visibility = View.GONE
            dtmfGrid.visibility = View.GONE
            updateStatusBarIcons(darkOverlayVisible = false)
            resetCallControlButtons()
            callConnectedAtMs = 0L
            timerHandler.removeCallbacks(callTimerRunnable)
            return
        }

        callOverlay.visibility = View.VISIBLE
        updateStatusBarIcons(darkOverlayVisible = true)
        val remoteNum = call.remoteAddress.username ?: call.remoteAddress.asStringUriOnly()
        val contactName = PhoneRepository.lookupContactNameFast(remoteNum)
            ?: PhoneRepository.lookupContactNameFast(remoteNum.removePrefix("0"))
        val title = contactName ?: remoteNum
        callCallerName.text = title
        callCallerNumber.text = if (contactName != null) remoteNum else ""
        callCallerAvatar.text = title.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#"
        refreshAudioButtonUi()

        if (state == Call.State.IncomingReceived) {
            answerBtnContainer.visibility = View.VISIBLE
            activeControlsRow.visibility = View.INVISIBLE
            txtHangupLabel.text = "Decline"
            callStateLabel.text = "Incoming Call..."
        } else {
            answerBtnContainer.visibility = View.GONE
            activeControlsRow.visibility = View.VISIBLE
            txtHangupLabel.text = "End Call"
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
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        val missing = perms.filter {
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
        SipKeepAliveService.startOrSync(this)
    }

    private fun dpToPx(dp: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
}
