package com.lyfofashu05.originflagship

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.BufferedReader
import java.io.InputStreamReader

class MainActivity : AppCompatActivity() {

    private lateinit var toggleSwitch: MaterialSwitch
    private lateinit var logTextView: TextView
    private lateinit var copyButton: Button
    private lateinit var refreshButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(48, 64, 48, 64)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val titleView = TextView(this).apply {
            text = "OriginFlagship Hook"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
        }

        toggleSwitch = MaterialSwitch(this).apply {
            text = "Enable Flagship Blur & Tier Hook"
            textSize = 16f
            setPadding(0, 32, 0, 24)
            isChecked = readEnabledState()
            setOnCheckedChangeListener { _, checked ->
                writeEnabledState(checked)
                refreshLogs()
            }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 24)
        }

        copyButton = Button(this).apply {
            text = "Copy Logs"
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("OriginFlagshipLogs", logTextView.text))
                Toast.makeText(this@MainActivity, "Logs copied to clipboard", Toast.LENGTH_SHORT).show()
            }
        }

        refreshButton = Button(this).apply {
            text = "Refresh"
            setOnClickListener { refreshLogs() }
        }

        btnRow.addView(copyButton)
        btnRow.addView(refreshButton)

        logTextView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(24, 24, 24, 24)
            setBackgroundColor(0x18808080)
            setTextIsSelectable(true)
        }

        root.addView(titleView)
        root.addView(toggleSwitch)
        root.addView(btnRow)
        root.addView(logTextView)
        scroll.addView(root)
        setContentView(scroll)

        refreshLogs()
    }

    private fun readEnabledState(): Boolean {
        return try {
            val v = Settings.Global.getString(contentResolver, OriginFlagshipHook.KEY_ENABLED)
            v == null || v != "0"
        } catch (_: Throwable) {
            true
        }
    }

    private fun writeEnabledState(enabled: Boolean) {
        try {
            Settings.Global.putString(
                contentResolver,
                OriginFlagshipHook.KEY_ENABLED,
                if (enabled) "1" else "0"
            )
        } catch (t: Throwable) {
            Toast.makeText(this, "Write failed: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshLogs() {
        val enabled = readEnabledState()
        val appliedAt = try {
            Settings.Global.getString(contentResolver, OriginFlagshipHook.KEY_APPLIED_AT) ?: "null"
        } catch (_: Throwable) { "err" }
        val lastLog = try {
            Settings.Global.getString(contentResolver, OriginFlagshipHook.KEY_LAST_LOG) ?: "none"
        } catch (_: Throwable) { "err" }

        val recentLogcat = try {
            val proc = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "35"))
            val lines = BufferedReader(InputStreamReader(proc.inputStream)).readLines()
                .filter { it.contains("OriginFlagshipHook", true) || it.contains("LSPosed", true) }
                .takeLast(15)
            proc.waitFor()
            if (lines.isEmpty()) "No OriginFlagshipHook/LSPosed lines in recent logcat" else lines.joinToString("\n")
        } catch (t: Throwable) {
            "logcat read: ${t.message}"
        }

        logTextView.text = buildString {
            appendLine("enabled=$enabled")
            appendLine("applied_at=$appliedAt")
            appendLine("last_hook_log=$lastLog")
            appendLine("---")
            append(recentLogcat)
        }
    }
}
