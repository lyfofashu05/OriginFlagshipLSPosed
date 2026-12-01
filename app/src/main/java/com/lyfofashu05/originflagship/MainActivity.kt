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
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var toggleSwitch: MaterialSwitch
    private lateinit var logTextView: TextView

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
            text = "Enable Flagship Blur, Liquid Glass & Tier"
            textSize = 16f
            setPadding(0, 32, 0, 24)
            isChecked = readEnabledState()
            setOnCheckedChangeListener { _, checked ->
                writeEnabledState(checked)
                refreshLogs()
            }
        }

        val btnRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 12)
        }

        val restartScopeBtn = Button(this).apply {
            text = "Restart Scope (Root)"
            setOnClickListener { restartScopeWithRoot() }
        }

        val refreshBtn = Button(this).apply {
            text = "Refresh Logs"
            setOnClickListener { refreshLogs() }
        }

        btnRow1.addView(restartScopeBtn)
        btnRow1.addView(refreshBtn)

        val copyBtn = Button(this).apply {
            text = "Copy Logs"
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("OriginFlagshipLogs", logTextView.text))
                Toast.makeText(this@MainActivity, "Logs copied to clipboard", Toast.LENGTH_SHORT).show()
            }
        }

        logTextView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(24, 24, 24, 24)
            setBackgroundColor(0x18808080)
            setTextIsSelectable(true)
            text = "Loading status..."
        }

        root.addView(titleView)
        root.addView(toggleSwitch)
        root.addView(btnRow1)
        root.addView(copyBtn)
        root.addView(logTextView)
        scroll.addView(root)
        setContentView(scroll)

        refreshLogs()
    }

    private fun restartScopeWithRoot() {
        Thread {
            val cmd = """
                LAUNCHER=${'$'}(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -n 1 | cut -d/ -f1)
                pkill -f "com\.android\.systemui" || am force-stop com.android.systemui
                [ -n "${'$'}LAUNCHER" ] && { pkill -f "${'$'}LAUNCHER" || am force-stop "${'$'}LAUNCHER"; }
                pkill -f "com\.android\.launcher3|com\.bbk\.launcher2" || true
            """.trimIndent()
            try {
                val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
                val finished = proc.waitFor(4, TimeUnit.SECONDS)
                val code = if (finished) proc.exitValue() else -1
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (code == 0) "SystemUI & Launcher restarted" else "Root restart exit=$code",
                        Toast.LENGTH_SHORT
                    ).show()
                    logTextView.postDelayed({ refreshLogs() }, 2000)
                }
            } catch (t: Throwable) {
                runOnUiThread {
                    Toast.makeText(this, "Root error: ${t.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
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

        logTextView.text = buildString {
            appendLine("enabled=$enabled")
            appendLine("applied_at=$appliedAt")
            appendLine("last_hook_log=$lastLog")
            appendLine("---")
            append("Reading logcat in background...")
        }

        Thread {
            val recentLogcat = try {
                val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "logcat -d | grep -iE 'OriginFlagshipHook|LSPosed' | tail -n 20"))
                val reader = BufferedReader(InputStreamReader(proc.inputStream))
                val lines = reader.readLines()
                proc.waitFor(2, TimeUnit.SECONDS)
                if (lines.isEmpty()) "No OriginFlagshipHook lines in logcat yet" else lines.joinToString("\n")
            } catch (t: Throwable) {
                "logcat read: ${t.message}"
            }

            runOnUiThread {
                logTextView.text = buildString {
                    appendLine("enabled=$enabled")
                    appendLine("applied_at=$appliedAt")
                    appendLine("last_hook_log=$lastLog")
                    appendLine("---")
                    append(recentLogcat)
                }
            }
        }.start()
    }
}
