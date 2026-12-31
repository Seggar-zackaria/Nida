package app.zaki

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import androidx.appcompat.app.AppCompatActivity
import app.zaki.databinding.MainBinding
import app.zaki.databinding.TileBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import app.zaki.WakeService.Companion.GEMINI
import app.zaki.WakeService.Companion.NAME
import app.zaki.WakeService.Companion.YOUTUBE
import app.zaki.WakeService.Companion.key
import app.zaki.WakeService.Companion.settings
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var ui: MainBinding
    private var enabled = false
    private var shown = 0
    private val tiles = ArrayList<() -> Unit>()
    private val pkg by lazy { Uri.parse("package:$packageName") }
    private val refresh = object : Runnable {
        override fun run() {
            val label = settings.getString(WakeNames.LABEL,
                if (settings.getString(NAME, "").isNullOrEmpty()) WakeNames.DEFAULT else WakeNames.CUSTOM)
            val custom = label == WakeNames.CUSTOM
            ui.wake.show(if (custom) getString(R.string.custom) else label.orEmpty())
            ui.example.show(if (custom) getString(R.string.custom_example) else getString(R.string.example, label))
            val phase = when {
                enabled -> WakeService.status.takeIf { it != R.string.inactive } ?: R.string.starting
                settings.getBoolean("off", false) -> R.string.inactive
                else -> R.string.setup
            }
            // Live announcements during capture would feed TalkBack into the microphone.
            ui.status.accessibilityLiveRegion = if (phase == R.string.mic_failed)
                View.ACCESSIBILITY_LIVE_REGION_POLITE else View.ACCESSIBILITY_LIVE_REGION_NONE
            ui.status.show(getString(if (custom && phase == R.string.waiting) R.string.waiting_custom else phase, label))
            if (shown != phase) ui.emblem.setImageResource(picture(phase))
            shown = phase
            // One beat every half second while someone may speak, and stillness otherwise.
            val size = if (phase == R.string.listening && ui.emblem.scaleX == 1f) 1.12f else 1f
            if (ui.emblem.scaleX != size) ui.emblem.animate().scaleX(size).scaleY(size).setDuration(400)
            ui.status.postDelayed(this, 500)
        }
    }

    private fun picture(phase: Int) = when (phase) {
        R.string.waiting -> R.drawable.ic_ear
        R.string.listening, R.string.learn -> R.drawable.ic_mic
        R.string.speaking -> R.drawable.ic_speak
        R.string.opening -> R.drawable.ic_play
        R.string.thinking, R.string.starting -> R.drawable.ic_dots
        else -> R.drawable.ic_mic_off
    }

    private fun TextView.show(value: String) { if (text.toString() != value) text = value }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (BuildConfig.DEBUG) importKeys()
        ui = MainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.toggle.setOnClickListener {
            settings.edit().putBoolean("off", true).apply()
            stopService(Intent(this, WakeService::class.java))
            configure()
        }
        ui.wake.setOnClickListener { chooseName() }
        ui.privacy.setOnClickListener { explain(R.drawable.ic_shield, R.string.privacy_title, R.string.privacy).show() }
        tile(R.drawable.ic_spark, R.string.gemini_label, { key(GEMINI).isNotEmpty() }, ::openKeys)
        tile(R.drawable.ic_search, R.string.youtube_label, { key(YOUTUBE).isNotEmpty() }, ::openKeys)
        tile(R.drawable.ic_mic, R.string.mic, ::hears) { if (hears()) details() else allowMic() }
        tile(R.drawable.ic_layers, R.string.overlay, { Settings.canDrawOverlays(this) }, ::allowOverlay)
        tile(R.drawable.ic_bolt, R.string.always, ::unlimited) {
            if (unlimited()) details() else system(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
        }
        tile(R.drawable.ic_resume, R.string.media, { YouTube(this).hasAccess }) {
            explain(R.drawable.ic_resume, R.string.media, R.string.media_info).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    system(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, MediaAccess::class.java).flattenToString()))
                }.show()
        }
        if (BuildConfig.UPDATE_URL.isNotEmpty()) tile(R.drawable.ic_download, R.string.updates, packageManager::canRequestPackageInstalls) {
            system(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg))
        }
    }

    private fun tile(icon: Int, label: Int, done: () -> Boolean, open: () -> Unit) {
        val tile = TileBinding.inflate(layoutInflater, ui.tiles, true)
        tile.icon.setImageResource(icon)
        tile.label.setText(label)
        tile.root.setOnClickListener { open() }
        tiles += { tile.root.isChecked = done() }
    }

    private fun explain(icon: Int, title: Int, text: Int) = MaterialAlertDialogBuilder(this).setIcon(icon).setTitle(title)
        .setMessage(text).setPositiveButton(android.R.string.ok, null)

    private fun hears() = checkSelfPermission(RECORD_AUDIO) == PERMISSION_GRANTED
    private fun unlimited() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    private fun details() = system(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
    private fun allowMic() = requestPermissions(
        if (Build.VERSION.SDK_INT >= 33) arrayOf(RECORD_AUDIO, POST_NOTIFICATIONS) else arrayOf(RECORD_AUDIO), 0)

    /** Android opens a list of every app here, not Nida's own switch: say what to look for on top of it. */
    private fun allowOverlay() {
        system(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        Toast.makeText(this, R.string.overlay_hint, Toast.LENGTH_LONG).show()
    }

    private fun system(intent: Intent) {
        try { startActivity(intent) }
        catch (_: RuntimeException) { Toast.makeText(this, R.string.setup_error, Toast.LENGTH_LONG).show() }
    }

    private fun openKeys() = startActivity(Intent(this, KeysActivity::class.java))
    private fun listen(action: String? = null) {
        startForegroundService(Intent(this, WakeService::class.java).setAction(action))
    }

    override fun onResume() {
        super.onResume()
        configure()
        refresh.run()
    }

    override fun onPause() {
        ui.status.removeCallbacks(refresh)
        super.onPause()
    }

    private fun configure() {
        tiles.forEach { it() }
        val (icon, text, fix) = when {
            key(GEMINI).isEmpty() -> Triple(R.drawable.ic_key, R.string.need_keys, ::openKeys)
            !hears() -> Triple(R.drawable.ic_mic, R.string.need_mic, ::allowMic)
            !Settings.canDrawOverlays(this) -> Triple(R.drawable.ic_layers, R.string.need_overlay, ::allowOverlay)
            settings.getBoolean("off", false) -> Triple(R.drawable.ic_power, R.string.turn_on) {
                settings.edit().putBoolean("off", false).apply()
                configure()
            }
            else -> {
                listen()
                Triple(R.drawable.ic_mic, R.string.talk) { listen(WakeService.TALK) }
            }
        }
        enabled = text == R.string.talk
        ui.controls.visibility = if (enabled) View.VISIBLE else View.GONE
        ui.example.visibility = if (enabled) View.VISIBLE else View.GONE
        ui.primary.setText(text)
        ui.primary.setIconResource(icon)
        ui.primary.setOnClickListener { fix() }
    }

    private fun chooseName() {
        val labels = WakeNames.presets.keys.toList() + getString(R.string.learn)
        MaterialAlertDialogBuilder(this).setTitle(R.string.name_title).setItems(labels.toTypedArray()) { _, index ->
            val label = labels[index]
            val phones = WakeNames.presets[label]
            if (phones == null) listen(WakeService.RENAME)
            else settings.edit().putString(NAME, phones).putString(WakeNames.LABEL, label).apply()
        }.setNegativeButton(android.R.string.cancel, null).show()
    }

    /** Optional USB provisioning. Never replace a key saved by the user. */
    private fun importKeys() {
        val file = File(dataDir, "nida.keys")
        if (!file.isFile) return
        try {
            val values = file.readLines()
            val edit = settings.edit()
            listOf(GEMINI, YOUTUBE).zip(values).forEach { (name, value) ->
                if (value.isNotBlank() && key(name).isEmpty()) edit.putString(name, value.trim())
            }
            edit.commit()
        } finally { file.delete() }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (!hears() && !shouldShowRequestPermissionRationale(RECORD_AUDIO)) details()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!context.settings.getBoolean("off", false) && (intent.action == Intent.ACTION_BOOT_COMPLETED ||
                intent.action == Intent.ACTION_MY_PACKAGE_REPLACED)) context.startActivity(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
