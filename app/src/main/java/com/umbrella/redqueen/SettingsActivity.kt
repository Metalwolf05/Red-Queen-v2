package com.umbrella.redqueen

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

/**
 * SettingsActivity — Configure Hermes server IP, port, and Telegram credentials.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var hermesClient: HermesClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildSettingsLayout())
        hermesClient = HermesClient(this)
    }

    private fun buildSettingsLayout(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
            setBackgroundColor(Color.parseColor("#0A0A0A"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Title
        root.addView(TextView(this).apply {
            text = "// HIVE SETTINGS"
            setTextColor(Color.parseColor("#CC0000"))
            textSize = 18f
            setTypeface(null, android.graphics.Typeface.BOLD)
            letterSpacing = 0.15f
            setPadding(0, 0, 0, 24)
        })

        // Hermes Server section
        root.addView(sectionLabel("HERMES DESKTOP BRIDGE"))

        val ipField = settingsField("Server IP Address", hermesClient.getSavedIp())
        val portField = settingsField("Port", hermesClient.getSavedPort())

        root.addView(ipField)
        root.addView(space(8))
        root.addView(portField)
        root.addView(space(16))

        // Test connection button
        val testBtn = styledButton("TEST CONNECTION", "#660000", "#CC0000")
        val statusLabel = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#666666"))
            textSize = 11f
            letterSpacing = 0.1f
            setPadding(0, 8, 0, 0)
            gravity = Gravity.CENTER
        }

        testBtn.setOnClickListener {
            statusLabel.text = "Testing..."
            statusLabel.setTextColor(Color.parseColor("#FFAA00"))
            val ip = (ipField.getChildAt(0) as? EditText)?.text?.toString() ?: ""
            val port = (portField.getChildAt(0) as? EditText)?.text?.toString() ?: "5000"
            // Use a temporary client with the entered values without saving
            val testClient = HermesClient(this@SettingsActivity)
            testClient.saveServerConfig(ip, port)
            testClient.ping { success, msg ->
                runOnUiThread {
                    if (success) {
                        statusLabel.text = "✓ $msg"
                        statusLabel.setTextColor(Color.parseColor("#00FF41"))
                    } else {
                        statusLabel.text = "✗ $msg"
                        statusLabel.setTextColor(Color.parseColor("#FF4444"))
                    }
                }
            }
        }
        root.addView(testBtn)
        root.addView(statusLabel)
        root.addView(space(32))

        // Save button
        val saveBtn = styledButton("SAVE CONFIGURATION", "#CC0000", "#FF1111")
        saveBtn.setOnClickListener {
            val ip = (ipField.getChildAt(0) as? EditText)?.text?.toString() ?: ""
            val port = (portField.getChildAt(0) as? EditText)?.text?.toString() ?: "5000"
            hermesClient.saveServerConfig(ip, port)
            Toast.makeText(this, "Configuration saved to Hive mainframe.", Toast.LENGTH_SHORT).show()
            finish()
        }
        root.addView(saveBtn)

        root.addView(space(16))

        // Audio & Haptics section
        root.addView(divider())
        root.addView(space(16))
        root.addView(sectionLabel("AUDIO + HAPTICS"))

        val soundSlider = volumeRow("Sound Volume", hermesClient.getSoundVolume()) { vol ->
            hermesClient.setSoundVolume(vol)
        }
        val hapticToggle = toggleRow("Haptic Feedback", hermesClient.isHapticEnabled()) { enabled ->
            hermesClient.setHapticEnabled(enabled)
        }
        val notifDropdown = dropdownRow("Notification Level",
            listOf("Silent (Low)", "Normal (Default)"),
            hermesClient.getNotificationImportance() - 2
        ) { idx -> hermesClient.setNotificationImportance(idx + 2) }
        root.addView(soundSlider)
        root.addView(space(4))
        root.addView(hapticToggle)
        root.addView(space(4))
        root.addView(notifDropdown)

        root.addView(space(16))

        // Telegram section
        root.addView(divider())
        root.addView(space(16))
        root.addView(sectionLabel("TELEGRAM BRIDGE"))
        root.addView(infoText("Configure your Telegram bot token and chat ID for remote access. Set these in hermes_server.py on your desktop."))

        val tgInfo = TextView(this).apply {
            text = "Run 'python hermes_server.py' on desktop\nThen set TELEGRAM_BOT_TOKEN and TELEGRAM_CHAT_ID\nin the environment or .env file."
            setTextColor(Color.parseColor("#666666"))
            textSize = 10f
            letterSpacing = 0.05f
            setPadding(0, 8, 0, 0)
        }
        root.addView(tgInfo)

        return root
    }

    // --- Layout helpers ---

    private fun sectionLabel(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#660000"))
            textSize = 10f
            letterSpacing = 0.2f
            setPadding(0, 0, 0, 10)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
    }

    private fun infoText(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#666666"))
            textSize = 11f
            setPadding(0, 4, 0, 0)
        }
    }

    private fun settingsField(label: String, value: String): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#999999"))
            textSize = 11f
            letterSpacing = 0.08f
            setPadding(0, 0, 0, 4)
        })
        container.addView(EditText(this).apply {
            setText(value)
            setTextColor(Color.parseColor("#CCCCCC"))
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            setHintTextColor(Color.parseColor("#444444"))
            inputType = InputType.TYPE_CLASS_TEXT
            textSize = 14f
            setPadding(16, 12, 16, 12)
            setSingleLine(true)
        })
        return container
    }

    private fun styledButton(text: String, bgColor: String, textColor: String): Button {
        return Button(this).apply {
            this.text = text
            setBackgroundColor(Color.parseColor(bgColor))
            setTextColor(Color.parseColor(textColor))
            textSize = 12f
            letterSpacing = 0.12f
            setPadding(24, 14, 24, 14)
            setTypeface(null, android.graphics.Typeface.BOLD)
            isAllCaps = true
        }
    }

    private fun space(dp: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp2px(dp)
            )
        }
    }

    private fun divider(): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1
            )
            setBackgroundColor(Color.parseColor("#1A0000"))
        }
    }

    private fun toggleRow(label: String, initial: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 6)
        }
        row.addView(TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#CCCCCC"))
            textSize = 12f
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val sw = SwitchCompat(this).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }
        row.addView(sw)
        return row
    }

    private fun volumeRow(label: String, initial: Int, onChange: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 4, 0, 8)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#CCCCCC"))
            textSize = 12f
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val valLabel = TextView(this).apply {
            text = initial.toString() + "%"
            setTextColor(Color.parseColor("#CC0000"))
            textSize = 11f
            letterSpacing = 0.08f
        }
        header.addView(valLabel)
        row.addView(header)

        val seek = SeekBar(this).apply {
            max = 100
            progress = initial
            setPadding(0, 4, 0, 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    valLabel.text = p.toString() + "%"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    onChange(sb?.progress ?: initial)
                }
            })
        }
        row.addView(seek)
        return row
    }

    private fun dp2px(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun dropdownRow(label: String, options: List<String>, selectedIndex: Int, onChange: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 6, 0, 6)
        }
        row.addView(TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#CCCCCC"))
            textSize = 12f
            letterSpacing = 0.08f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        var initDone = false
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, options).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(selectedIndex)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                    if (!initDone) return
                    onChange(pos)
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            setPadding(16, 8, 16, 8)
        }
        initDone = true
        row.addView(spinner)
        return row
    }
}
