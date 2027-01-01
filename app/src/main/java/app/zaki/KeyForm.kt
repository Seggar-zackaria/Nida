package app.zaki

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.widget.doAfterTextChanged
import app.zaki.databinding.KeyFormBinding
import kotlin.concurrent.thread

internal class KeyForm private constructor(
    private val activity: AppCompatActivity,
    parent: ViewGroup,
    private val name: String,
    guide: Int,
    private val site: String,
    private val onSaved: () -> Unit
) {
    private val ui = KeyFormBinding.inflate(activity.layoutInflater, parent, true)
    val view: View get() = ui.root

    init {
        ui.field.tag = name
        ui.guide.setText(guide)
        ui.field.doAfterTextChanged { if (!it.isNullOrEmpty()) ui.box.error = null }
        ui.field.setOnEditorActionListener { _, _, _ -> check(); true }
        ui.box.setEndIconOnClickListener { paste() }
        ui.save.setOnClickListener { check() }
        ui.site.setOnClickListener { openSite() }
    }

    private fun paste() {
        val copied = activity.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(activity)
        if (!copied.isNullOrBlank()) ui.field.setText(copied.trim())
    }

    private fun check() {
        val value = ui.field.text.toString().trim()
        if (value.isEmpty()) {
            ui.box.error = activity.getString(R.string.key_missing)
            return
        }
        setChecking(true)
        thread(name = "key-validation") {
            val problem = validationProblem(name, value)
            val owner = if (problem == null) name else otherOwner(problem, value)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                setChecking(false)
                if (owner == null) ui.box.error = problem?.let(activity::getString) else save(owner, value)
            }
        }
    }

    private fun setChecking(checking: Boolean) {
        ui.save.isEnabled = !checking
        ui.save.setText(if (checking) R.string.checking else R.string.save)
    }

    private fun otherOwner(problem: Int, value: String): String? {
        val other = if (name == GEMINI) YOUTUBE else GEMINI
        return other.takeIf { problem != R.string.failed && validationProblem(other, value) == null }
    }

    private fun save(owner: String, value: String) {
        activity.settings.edit { putString(owner, value) }
        ui.field.text = null
        ui.box.error = if (owner == name) null else activity.getString(R.string.key_other, if (owner == GEMINI) "Gemini" else "YouTube")
        onSaved()
    }

    private fun openSite() {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, site.toUri()))
        } catch (_: ActivityNotFoundException) {
            ui.box.helperText = site
        }
    }

    private fun validationProblem(owner: String, value: String): Int? {
        try {
            tryKey(owner, value)
        } catch (e: Exception) {
            return when ((e as? ApiFailure)?.status) {
                400, 401 -> R.string.key_wrong
                403 -> R.string.key_blocked
                404 -> R.string.api_rejected
                429 -> null
                else -> R.string.failed
            }
        }
        return null
    }

    companion object {
        fun gemini(activity: AppCompatActivity, onSaved: () -> Unit) = { parent: ViewGroup ->
            KeyForm(activity, parent, GEMINI, R.string.gemini_guide, "https://aistudio.google.com/apikey", onSaved)
        }

        fun youtube(activity: AppCompatActivity, onSaved: () -> Unit) = { parent: ViewGroup ->
            KeyForm(activity, parent, YOUTUBE, R.string.youtube_guide,
                "https://console.cloud.google.com/apis/library/youtube.googleapis.com", onSaved)
        }
    }
}
