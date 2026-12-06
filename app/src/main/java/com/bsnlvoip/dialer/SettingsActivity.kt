package com.bsnlvoip.dialer

import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import org.linphone.core.Call
import org.linphone.core.RegistrationState

class SettingsActivity : AppCompatActivity(), SipManager.Listener {

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val toolbar = findViewById<MaterialToolbar>(R.id.settingsToolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        statusText = findViewById(R.id.settingsStatusText)
        val etUser = findViewById<TextInputEditText>(R.id.etSipUser)
        val etPass = findViewById<TextInputEditText>(R.id.etSipPass)
        val etDomain = findViewById<TextInputEditText>(R.id.etSipDomain)
        val etProxy = findViewById<TextInputEditText>(R.id.etSipProxy)
        val switchAutoZero = findViewById<MaterialSwitch>(R.id.switchAutoZero)
        val switchConfirmCall = findViewById<MaterialSwitch>(R.id.switchConfirmCall)
        val switchKeypadTones = findViewById<MaterialSwitch>(R.id.switchKeypadTones)
        val btnSave = findViewById<MaterialButton>(R.id.btnSaveRegister)
        val btnUnregister = findViewById<MaterialButton>(R.id.btnUnregister)

        val prefs = SipManager.getPrefs(this)
        etUser.setText(prefs.getString("user", ""))
        etPass.setText(prefs.getString("pass", ""))
        etDomain.setText(prefs.getString("domain", ""))
        etProxy.setText(prefs.getString("proxy", ""))
        switchAutoZero.isChecked = SipManager.isAutoZeroEnabled(this)
        switchConfirmCall.isChecked = SipManager.isConfirmCallEnabled(this)
        switchKeypadTones.isChecked = SipManager.isKeypadTonesEnabled(this)

        switchAutoZero.setOnCheckedChangeListener { _, checked ->
            SipManager.setAutoZeroEnabled(this, checked)
        }
        switchConfirmCall.setOnCheckedChangeListener { _, checked ->
            SipManager.setConfirmCallEnabled(this, checked)
        }
        switchKeypadTones.setOnCheckedChangeListener { _, checked ->
            SipManager.setKeypadTonesEnabled(this, checked)
        }

        btnSave.setOnClickListener {
            val user = etUser.text?.toString()?.trim().orEmpty()
            val pass = etPass.text?.toString()?.trim().orEmpty()
            val domain = etDomain.text?.toString()?.trim().orEmpty()
            val proxy = etProxy.text?.toString()?.trim().orEmpty()

            if (user.isEmpty() || pass.isEmpty() || domain.isEmpty()) {
                Toast.makeText(this, "Enter SIP Username, Password, and Domain", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            SipManager.registerSip(this, user, pass, domain, proxy)
            Toast.makeText(this, "Registering SIP...", Toast.LENGTH_SHORT).show()
        }

        btnUnregister.setOnClickListener {
            SipManager.unregister()
            Toast.makeText(this, "Disconnected", Toast.LENGTH_SHORT).show()
        }

        updateStatus(SipManager.lastRegState, SipManager.lastRegMessage)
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
