package app.zaki

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.isVisible

internal class Permissions(private val activity: AppCompatActivity, private val onAnswer: () -> Unit) {
    private val pkg = "package:${activity.packageName}".toUri()
    private var asked = RECORD_AUDIO
    private val question = activity.registerForActivityResult(RequestPermission()) { granted ->
        if (!granted && !activity.shouldShowRequestPermissionRationale(asked)) openDetails()
        onAnswer()
    }

    val hasMicrophone get() = activity.checkSelfPermission(RECORD_AUDIO) == PERMISSION_GRANTED
    val hasOverlay get() = Settings.canDrawOverlays(activity)
    val hasRequired get() = hasMicrophone && hasOverlay
    private val hasMediaAccess get() = YouTube(activity).hasAccess
    private var restrictedAttempt: (() -> Boolean)? = null
    private var restrictedRow: TextView? = null

    fun addUpdates(rows: StepRows) {
        if (BuildConfig.UPDATE_URL.isNotEmpty()) rows.add(R.drawable.ic_download, R.string.updates,
            activity.packageManager::canRequestPackageInstalls) { open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg)) }
    }

    fun addTo(rows: StepRows) {
        rows.add(R.drawable.ic_mic, R.string.mic, ::hasMicrophone, ::askMicrophone)
        rows.add(R.drawable.ic_layers, R.string.overlay, ::hasOverlay, ::askOverlay)
        rows.add(R.drawable.ic_bolt, R.string.always, ::isAlwaysOn, ::askAlwaysOn)
        rows.add(R.drawable.ic_resume, R.string.media, ::hasMediaAccess, ::askMediaAccess)
        rows.add(R.drawable.ic_bell, R.string.notification, ::hasNotification, ::askNotification)
        restrictedRow = rows.addNote(R.string.restricted) {
            Toast.makeText(activity, R.string.restricted_hint, Toast.LENGTH_LONG).show()
            openDetails()
        }
    }

    fun refresh() {
        val blocked = Build.VERSION.SDK_INT >= 33 && restrictedAttempt?.invoke() == false
        restrictedRow?.isVisible = blocked
    }

    fun askMicrophone() = ask(RECORD_AUDIO)

    private fun ask(permission: String) {
        asked = permission
        question.launch(permission)
    }

    private val hasNotification
        get() = activity.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    private fun askNotification() = if (Build.VERSION.SDK_INT >= 33) ask(POST_NOTIFICATIONS) else openDetails()

    fun askOverlay() {
        restrictedAttempt = ::hasOverlay
        open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        Toast.makeText(activity, R.string.overlay_hint, Toast.LENGTH_LONG).show()
    }

    private val isAlwaysOn
        get() = activity.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(activity.packageName)

    private fun askAlwaysOn() = open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))

    private fun askMediaAccess() {
        restrictedAttempt = ::hasMediaAccess
        open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(activity, MediaAccess::class.java).flattenToString()))
    }

    private fun openDetails() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))

    private fun open(intent: Intent) {
        try { activity.startActivity(intent) }
        catch (_: RuntimeException) { Toast.makeText(activity, R.string.setup_error, Toast.LENGTH_LONG).show() }
    }
}
