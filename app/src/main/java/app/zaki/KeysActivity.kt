package app.zaki

import androidx.appcompat.app.AppCompatActivity
import app.zaki.databinding.KeysBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import com.google.android.material.textfield.TextInputLayout
import app.zaki.WakeService.Companion.GEMINI
import app.zaki.WakeService.Companion.YOUTUBE
import app.zaki.WakeService.Companion.key
import app.zaki.WakeService.Companion.settings
import android.view.WindowManager
import kotlin.concurrent.thread

/** Where a helper enters the two Google keys. Everyone uses their own, so the app itself can be shared. */
class KeysActivity : AppCompatActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val ui = KeysBinding.inflate(layoutInflater)
        setContentView(ui.root)
        ui.toolbar.setNavigationOnClickListener { finish() }
        guide(ui.geminiHelp, ui.geminiBox, R.drawable.ic_spark, R.string.gemini_help, R.string.gemini_guide, "https://aistudio.google.com/apikey")
        guide(ui.youtubeHelp, ui.youtubeBox, R.drawable.ic_search, R.string.youtube_help, R.string.youtube_guide,
            "https://console.cloud.google.com/apis/library/youtube.googleapis.com")
        val boxes = listOf(GEMINI to ui.geminiBox, YOUTUBE to ui.youtubeBox)
        boxes.forEach { (name, box) -> box.mark(key(name).isNotEmpty()) }
        ui.save.setOnClickListener {
            ui.save.isEnabled = false
            ui.save.setText(R.string.checking)
            val typed = boxes.map { (name, box) -> name to box.editText!!.text.toString().trim().ifEmpty { key(name) } }
            thread {
                var verified = typed
                var problems = typed.map { (name, key) -> check(name, key) }
                // Both refused: they may be in each other's boxes, which Google's messages do not say.
                if (problems.none { it == null || it == R.string.failed } && typed.all { it.second.isNotBlank() } &&
                    check(GEMINI, typed[1].second) == null && check(YOUTUBE, typed[0].second) == null) {
                    verified = listOf(GEMINI to typed[1].second, YOUTUBE to typed[0].second)
                    problems = listOf(null, null)
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    ui.save.isEnabled = true
                    ui.save.setText(R.string.save)
                    // A good key is kept even when the other one is not.
                    val edit = settings.edit()
                    verified.forEachIndexed { i, (name, value) ->
                        val good = problems[i] == null && value.isNotEmpty()
                        if (good) edit.putString(name, value)
                        boxes[i].second.mark(good, problems[i])
                    }
                    edit.apply()
                    if (problems.all { it == null }) {
                        startActivity(Intent(this, MainActivity::class.java))
                        finish()
                    }
                }
            }
        }
    }

    private fun TextInputLayout.mark(saved: Boolean, problem: Int? = null) {
        error = problem?.let(::getString)
        if (problem == null) helperText = if (saved) getString(R.string.saved) else null
        isEndIconVisible = saved
    }

    /** What is wrong with a key, if anything. */
    private fun check(name: String, key: String): Int? {
        if (key.isEmpty()) return if (name == YOUTUBE) null else R.string.key_missing
        try {
            tryKey(name, key)
        } catch (e: Exception) {
            return when ((e as? ApiFailure)?.status) {
                400, 401 -> R.string.key_wrong
                403 -> R.string.key_blocked
                404 -> R.string.api_rejected
                429 -> null // a good key, used too much for now
                else -> R.string.failed
            }
        }
        return null
    }

    private fun guide(button: View, box: TextInputLayout, icon: Int, title: Int, text: Int, site: String) = button.setOnClickListener {
        MaterialAlertDialogBuilder(this).setIcon(icon).setTitle(title).setMessage(text).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.open_site) { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(site)))
                } catch (_: ActivityNotFoundException) {
                    box.helperText = site
                }
            }.show()
    }
}
