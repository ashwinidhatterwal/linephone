package com.bsnlvoip.dialer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import org.linphone.core.Call
import org.linphone.core.RegistrationState

class SettingsActivity : AppCompatActivity(), SipManager.Listener {

    private lateinit var statusText: TextView
    private lateinit var etHomeWifi: TextInputEditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        // Android 15/16 Edge-to-Edge inset handling
        val toolbar = findViewById<MaterialToolbar>(R.id.settingsToolbar)
        val scroll = findViewById<View>(R.id.settingsScroll)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.settingsRoot)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            toolbar.setPadding(toolbar.paddingLeft, bars.top, toolbar.paddingRight, toolbar.paddingBottom)
            scroll.setPadding(scroll.paddingLeft, scroll.paddingTop, scroll.paddingRight, bars.bottom)
            insets
        }

        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        statusText = findViewById(R.id.settingsStatusText)
        val dropdownPreset = findViewById<AutoCompleteTextView>(R.id.dropdownPreset)
        val etUser = findViewById<TextInputEditText>(R.id.etSipUser)
        val etPass = findViewById<TextInputEditText>(R.id.etSipPass)
        val etDomain = findViewById<TextInputEditText>(R.id.etSipDomain)
        val etProxy = findViewById<TextInputEditText>(R.id.etSipProxy)
        val switchBg = findViewById<MaterialSwitch>(R.id.switchBackgroundService)
        val switchWifiOnly = findViewById<MaterialSwitch>(R.id.switchWifiOnly)
        etHomeWifi = findViewById(R.id.etHomeWifi)
        val btnCurrentWifi = findViewById<MaterialButton>(R.id.btnUseCurrentWifi)
        val switchAutoZero = findViewById<MaterialSwitch>(R.id.switchAutoZero)
        val switchConfirmCall = findViewById<MaterialSwitch>(R.id.switchConfirmCall)
        val switchKeypadTones = findViewById<MaterialSwitch>(R.id.switchKeypadTones)
        val dropdownTheme = findViewById<AutoCompleteTextView>(R.id.dropdownTheme)
        val btnSave = findViewById<MaterialButton>(R.id.btnSaveRegister)
        val btnUnregister = findViewById<MaterialButton>(R.id.btnUnregister)

        // ISP Presets
        val presets = listOf("BSNL FTTH (India)", "Custom SIP")
        dropdownPreset.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, presets))
        dropdownPreset.setText(SipManager.getPreset(this), false)
        dropdownPreset.setOnItemClickListener { _, _, pos, _ ->
            val selected = presets[pos]
            SipManager.setPreset(this, selected)
            if (selected.startsWith("BSNL")) {
                switchAutoZero.isChecked = true
                SipManager.setAutoZeroEnabled(this, true)
                Toast.makeText(this, "BSNL FTTH preset applied (Auto-0 ON)", Toast.LENGTH_SHORT).show()
            } else {
                switchAutoZero.isChecked = false
                SipManager.setAutoZeroEnabled(this, false)
                Toast.makeText(this, "Custom SIP preset applied (Auto-0 OFF)", Toast.LENGTH_SHORT).show()
            }
        }

        // Theme selector
        val themeLabels = listOf("System Default", "Light", "Dark")
        val themeKeys = listOf("system", "light", "dark")
        dropdownTheme.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, themeLabels))
        val savedThemeIdx = themeKeys.indexOf(SipManager.getThemeMode(this)).coerceAtLeast(0)
        dropdownTheme.setText(themeLabels[savedThemeIdx], false)
        dropdownTheme.setOnItemClickListener { _, _, pos, _ ->
            val key = themeKeys[pos]
            SipManager.setThemeMode(this, key)
            val nightMode = when (key) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }

        val prefs = SipManager.getPrefs(this)
        etUser.setText(prefs.getString("user", ""))
        etPass.setText(prefs.getString("pass", ""))
        etDomain.setText(prefs.getString("domain", ""))
        etProxy.setText(prefs.getString("proxy", ""))
        etHomeWifi.setText(SipManager.getHomeWifiSsid(this))

        switchBg.isChecked = SipManager.isBackgroundServiceEnabled(this)
        switchWifiOnly.isChecked = SipManager.isWifiOnlyEnabled(this)
        switchAutoZero.isChecked = SipManager.isAutoZeroEnabled(this)
        switchConfirmCall.isChecked = SipManager.isConfirmCallEnabled(this)
        switchKeypadTones.isChecked = SipManager.isKeypadTonesEnabled(this)

        switchBg.setOnCheckedChangeListener { _, checked ->
            SipManager.setBackgroundServiceEnabled(this, checked)
            SipForegroundService.sync(this)
        }
        switchWifiOnly.setOnCheckedChangeListener { _, checked ->
            SipManager.setWifiOnlyEnabled(this, checked)
            SipManager.evaluateNetworkAndRegister()
        }
        switchAutoZero.setOnCheckedChangeListener { _, checked ->
            SipManager.setAutoZeroEnabled(this, checked)
        }
        switchConfirmCall.setOnCheckedChangeListener { _, checked ->
            SipManager.setConfirmCallEnabled(this, checked)
        }
        switchKeypadTones.setOnCheckedChangeListener { _, checked ->
            SipManager.setKeypadTonesEnabled(this, checked)
        }

        btnCurrentWifi.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 301)
                return@setOnClickListener
            }
            fillCurrentWifiSsid()
        }

        btnSave.setOnClickListener {
            val user = etUser.text?.toString()?.trim().orEmpty()
            val pass = etPass.text?.toString()?.trim().orEmpty()
            val domain = etDomain.text?.toString()?.trim().orEmpty()
            val proxy = etProxy.text?.toString()?.trim().orEmpty()
            val homeWifi = etHomeWifi.text?.toString()?.trim().orEmpty()

            if (user.isEmpty() || pass.isEmpty() || domain.isEmpty()) {
                Toast.makeText(this, "Enter SIP Username, Password, and Domain", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            SipManager.setHomeWifiSsid(this, homeWifi)
            SipManager.registerSip(this, user, pass, domain, proxy)
            Toast.makeText(this, "Saved & registering SIP...", Toast.LENGTH_SHORT).show()
        }

        btnUnregister.setOnClickListener {
            SipManager.unregister()
            Toast.makeText(this, "Disconnected", Toast.LENGTH_SHORT).show()
        }

        updateStatus(SipManager.lastRegState, SipManager.lastRegMessage)
    }

    private fun fillCurrentWifiSsid() {
        val ssid = SipManager.getCurrentWifiSsid(this)
        if (ssid != null) {
            etHomeWifi.setText(ssid)
            SipManager.setHomeWifiSsid(this, ssid)
            Toast.makeText(this, "Home Wi-Fi set to $ssid", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Connect to Wi-Fi and enable Location to read SSID", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 301 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            fillCurrentWifiSsid()
        }
    }

    override fun onStart() {
        super.onStart()
        SipManager.addListener(this)
        updateStatus(SipManager.lastRegState, SipManager.lastRegMessage)
    }

    override fun onStop() {
        SipManager.removeListener(this)
        super.onStop()
    }

    override fun onRegistrationChanged(state: RegistrationState, message: String) {
        updateStatus(state, message)
    }

    override fun onCallChanged(call: Call?, state: Call.State?, message: String) {}

    private fun updateStatus(state: RegistrationState, message: String) {
        statusText.text = "Status: $state ($message)"
    }
}
