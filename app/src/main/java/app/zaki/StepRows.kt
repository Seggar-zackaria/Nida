package app.zaki

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import app.zaki.databinding.StepBinding

internal fun View.standAlone() {
    isVisible = true
    background = null
}

internal class StepRows(private val parent: ViewGroup, private val action: Int, private val canRepeat: Boolean = false) {
    private val rows = ArrayList<Pair<StepBinding, () -> Boolean>>()
    val left get() = rows.count { (_, done) -> !done() }
    val allDone get() = left == 0

    fun add(icon: Int, label: Int, done: () -> Boolean, open: () -> Unit) {
        val row = StepBinding.inflate(LayoutInflater.from(parent.context), parent, true)
        row.label.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        row.label.setText(label)
        row.action.setText(action)
        row.root.setOnClickListener { open() }
        rows += row to done
    }

    fun addNote(label: Int, open: () -> Unit): TextView {
        val note = LayoutInflater.from(parent.context).inflate(R.layout.blocked, parent, false) as TextView
        note.setText(label)
        note.setOnClickListener { open() }
        parent.addView(note)
        return note
    }

    fun refresh() = rows.forEach { (row, done) ->
        val finished = done()
        row.action.isVisible = !finished
        row.tick.isVisible = finished
        row.root.isClickable = canRepeat || !finished
    }
}
