package app.zaki

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.graphics.Rect
import android.view.View
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.drawerlayout.widget.DrawerLayout
import app.zaki.databinding.MainBinding
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var ui: MainBinding
    private lateinit var geminiForm: KeyForm
    private lateinit var youtubeForm: KeyForm
    private lateinit var permissions: Permissions
    private lateinit var keySteps: StepRows
    private lateinit var permissionSteps: StepRows
    private var enabled = false
    private var unfolded: View? = null
    private val refresh = object : Runnable {
        override fun run() {
            if (listeningDisabled) return finishAndRemoveTask()
            renderStatus()
            ui.status.postDelayed(this, 250)
        }
    }
    private val goBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = if (ui.page.isVisible) show(null) else ui.drawer.closeDrawer(GravityCompat.START)
    }

    private fun renderStatus() {
        val phase = if (enabled) WakeService.status.takeIf { it != R.string.inactive } ?: R.string.starting else R.string.setup
        ui.status.accessibilityLiveRegion = if (phase == R.string.mic_failed)
            View.ACCESSIBILITY_LIVE_REGION_POLITE else View.ACCESSIBILITY_LIVE_REGION_NONE
        ui.status.show(getString(phase, wakeName))
        offerRename(phase == R.string.waiting)
        ui.example.show(if (enabled) getString(R.string.example, wakeName) else ui.voice.contentDescription.toString())
        ui.voice.mood = mood(phase)
    }

    private fun offerRename(offered: Boolean) {
        if (ui.status.isClickable == offered) return
        ui.status.isClickable = offered
        ui.status.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (offered) R.drawable.ic_edit else 0, 0)
    }

    private fun mood(phase: Int) = when (phase) {
        R.string.waiting -> VoiceView.Mood.WAITING
        R.string.listening -> VoiceView.Mood.LISTENING
        R.string.thinking, R.string.starting, R.string.opening -> VoiceView.Mood.THINKING
        R.string.speaking -> VoiceView.Mood.SPEAKING
        else -> VoiceView.Mood.ASLEEP
    }

    private fun TextView.show(value: String) { if (text.toString() != value) text = value }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (BuildConfig.DEBUG) importKeys()
        if (!welcomed || !hasWakeName) {
            startActivity(Intent(this, WelcomeActivity::class.java))
            finish()
            return
        }
        ui = MainBinding.inflate(layoutInflater)
        setContentView(ui.root)
        configurePanel()
        configurePages()
        ui.voice.loudness = { ((WakeService.loudness - 2) / 30).coerceIn(0.0, 1.0).toFloat() }
        if (state == null && !canListen()) ui.drawer.openDrawer(GravityCompat.START, false)
    }

    private fun configurePanel() {
        onBackPressedDispatcher.addCallback(this, goBack)
        ui.drawer.setDrawerTitle(GravityCompat.START, getString(R.string.access))
        ui.drawer.setScrimColor(getColor(R.color.scrim))
        ui.drawer.drawerElevation = 0f
        ui.drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(view: View) { goBack.isEnabled = true }
            override fun onDrawerClosed(view: View) { goBack.isEnabled = ui.page.isVisible }
        })
        ui.menu.setOnClickListener { ui.drawer.openDrawer(GravityCompat.START) }
        ui.keysLine.setOnClickListener { show(ui.keysPage, R.string.keys) }
        ui.permissionsLine.setOnClickListener { show(ui.permissionsPage, R.string.step_access) }
        ui.privacyLine.setOnClickListener { show(ui.privacyPage, R.string.privacy_title) }
        ui.status.setOnClickListener { show(ui.namePage, R.string.wake_name) }
        ui.status.isClickable = false
        ViewCompat.replaceAccessibilityAction(ui.status, AccessibilityActionCompat.ACTION_CLICK, getString(R.string.wake_name), null)
        ui.bar.setNavigationOnClickListener { show(null) }
    }

    private fun show(page: View?, title: Int = R.string.title) {
        unfold(null)
        listOf(ui.namePage, ui.keysPage, ui.permissionsPage, ui.privacyPage).forEach { it.isVisible = it === page }
        ui.bar.setTitle(title)
        ui.page.accessibilityPaneTitle = getString(title)
        ui.scroll.scrollTo(0, 0)
        ui.page.isVisible = page != null
        ui.drawer.isInvisible = page != null
        goBack.isEnabled = page != null || ui.drawer.isDrawerOpen(GravityCompat.START)
        if (page == null) WindowCompat.getInsetsController(window, ui.root).hide(WindowInsetsCompat.Type.ime())
    }

    private fun unfold(detail: View?) {
        unfolded?.isVisible = false
        unfolded = detail
        if (detail == null) return window.clearFlags(FLAG_SECURE)
        window.addFlags(FLAG_SECURE)
        detail.isVisible = true
        detail.post { detail.requestRectangleOnScreen(Rect(0, 0, detail.width, detail.height)) }
    }

    private fun toggle(detail: View) = unfold(detail.takeIf { it !== unfolded })

    private fun configurePages() {
        NameForm(this, ui.namePage) {
            show(null)
            configure()
        }.view.standAlone()
        keySteps = StepRows(ui.keysPage, R.string.add, canRepeat = true)
        keySteps.add(R.drawable.ic_key, R.string.gemini_label, { key(GEMINI).isNotEmpty() }) { toggle(geminiForm.view) }
        geminiForm = KeyForm.gemini(this, ::showNextKey)(ui.keysPage)
        keySteps.add(R.drawable.ic_search, R.string.youtube_label, { key(YOUTUBE).isNotEmpty() }) { toggle(youtubeForm.view) }
        youtubeForm = KeyForm.youtube(this, ::showNextKey)(ui.keysPage)
        permissions = Permissions(this, ::configure)
        permissionSteps = StepRows(ui.permissionsPage, R.string.allow)
        permissions.addTo(permissionSteps)
        permissions.addUpdates(permissionSteps)
    }

    private fun showNextKey() {
        configure()
        unfold(when {
            key(GEMINI).isEmpty() -> geminiForm.view
            key(YOUTUBE).isEmpty() -> youtubeForm.view
            else -> null
        })
    }

    private fun askForKeys() {
        show(ui.keysPage, R.string.keys)
        showNextKey()
    }

    private fun listen(action: String? = null) {
        startForegroundService(Intent(this, WakeService::class.java).setAction(action))
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        listeningDisabled = false
        goBack.isEnabled = ui.page.isVisible || ui.drawer.isDrawerOpen(GravityCompat.START)
        configure()
        refresh.run()
    }

    override fun onPause() {
        if (::ui.isInitialized) ui.status.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (enabled && !ui.page.isVisible && keySteps.allDone && permissionSteps.allDone && !isChangingConfigurations) finish()
    }

    private fun canListen() = key(GEMINI).isNotEmpty() && permissions.hasRequired

    private fun configure() {
        keySteps.refresh()
        permissionSteps.refresh()
        permissions.refresh()
        ui.keysLeft.showLeft(keySteps.left)
        ui.permissionsLeft.showLeft(permissionSteps.left)
        val (text, act) = when {
            key(GEMINI).isEmpty() -> R.string.need_keys to ::askForKeys
            !permissions.hasMicrophone -> R.string.need_mic to permissions::askMicrophone
            !permissions.hasOverlay -> R.string.need_overlay to permissions::askOverlay
            else -> R.string.talk to { listen(WakeService.TALK) }
        }
        enabled = canListen()
        if (enabled) listen()
        ui.voice.contentDescription = getString(text)
        ui.voice.setOnClickListener { act() }
    }

    private fun TextView.showLeft(left: Int) {
        text = if (left == 0) "" else getString(R.string.left, left)
        contentDescription = if (left == 0) getString(R.string.complete) else null
        setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (left == 0) R.drawable.ic_tick else 0, 0)
    }

    private fun importKeys() {
        val file = File(dataDir, "nida.keys")
        if (!file.isFile) return
        try {
            val values = file.readLines()
            settings.edit(commit = true) {
                listOf(GEMINI, YOUTUBE).zip(values).forEach { (name, value) ->
                    if (value.isNotBlank() && key(name).isEmpty()) putString(name, value.trim())
                }
            }
        } finally { file.delete() }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (context.listeningDisabled) return
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
