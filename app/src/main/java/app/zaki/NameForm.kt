package app.zaki

import android.content.pm.ActivityInfo
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import app.zaki.databinding.NameFormBinding
import kotlin.concurrent.thread

internal class NameForm(
    private val activity: AppCompatActivity,
    parent: ViewGroup,
    private val onLearning: (Boolean) -> Unit = {},
    private val onSaved: () -> Unit
) {
    private val ui = NameFormBinding.inflate(activity.layoutInflater, parent, true)
    val view: View get() = ui.root

    init {
        ui.name.setText(activity.wakeName)
        ui.name.doAfterTextChanged { ui.nameBox.error = null }
        ui.name.setOnEditorActionListener { _, _, _ -> learn(); true }
        ui.useName.setOnClickListener { learn() }
    }

    private fun learn() {
        val name = ui.name.text.toString().trim()
        if (Pronunciation.variants(name).isEmpty()) {
            ui.nameBox.error = activity.getString(R.string.name_short)
            return
        }
        setLearning(true)
        thread(name = "name-learning") {
            val phones = runCatching { NameTeacher(activity.applicationContext).learn(name) }.getOrNull()
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                setLearning(false)
                if (phones == null) ui.nameBox.error = activity.getString(R.string.name_hard) else {
                    activity.saveWakeName(name, phones)
                    onSaved()
                }
            }
        }
    }

    private fun setLearning(learning: Boolean) {
        activity.requestedOrientation =
            if (learning) ActivityInfo.SCREEN_ORIENTATION_LOCKED else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        ui.root.keepScreenOn = learning
        ui.name.isEnabled = !learning
        ui.useName.isEnabled = !learning
        ui.useName.setText(if (learning) R.string.name_learning else R.string.name_use)
        onLearning(learning)
    }
}
