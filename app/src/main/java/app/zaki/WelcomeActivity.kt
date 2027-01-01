package app.zaki

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import app.zaki.databinding.WelcomeBinding
import app.zaki.databinding.WelcomePageBinding
import kotlin.math.abs
import kotlin.math.sin

class WelcomeActivity : AppCompatActivity() {
    private class Page(val view: View, val mood: VoiceView.Mood, val isStep: Boolean, val showsNext: Boolean, val ready: () -> Boolean) {
        val holdsKey get() = isStep && !showsNext && view.tag != null
    }

    private lateinit var ui: WelcomeBinding
    private lateinit var permissions: Permissions
    private lateinit var permissionRows: StepRows
    private val pages = ArrayList<Page>()
    private var reachable = 0
    private val goBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { ui.pages.currentItem-- }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        ui = WelcomeBinding.inflate(layoutInflater)
        setContentView(ui.root)
        permissions = Permissions(this, ::refresh)
        addSlides()
        addSteps()
        permissionRows.refresh()
        reachable = countReachable()
        ui.pages.adapter = PageAdapter()
        ui.pages.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = showPage(position)
        })
        ui.progress.max = pages.size
        ui.voice.loudness = { abs(sin(SystemClock.uptimeMillis() / 380f) * sin(SystemClock.uptimeMillis() / 170f)) * 0.7f }
        ui.next.setOnClickListener { goOn() }
        onBackPressedDispatcher.addCallback(this, goBack)
        if (state != null || !hasWakeName) return
        if (pages.all { it.ready() }) finishWelcome() else ui.pages.setCurrentItem(reachable - 1, false)
    }

    private fun addSlides() {
        slide(R.string.slide_voice, R.array.slide_voice_points, VoiceView.Mood.WAITING)
        slide(R.string.slide_call, R.array.slide_call_points, VoiceView.Mood.LISTENING)
        slide(R.string.slide_rest, R.array.slide_rest_points, VoiceView.Mood.SPEAKING)
    }

    private fun slide(title: Int, points: Int, mood: VoiceView.Mood) {
        pages += Page(page(title, points).root, mood, isStep = false, showsNext = true) { true }
    }

    private fun addSteps() {
        val name = page(R.string.step_name, R.array.step_name_points)
        NameForm(this, name.content, ::showLearning, ::goOn).view.standAlone()
        pages += Page(name.root, VoiceView.Mood.WAITING, isStep = true, showsNext = false) { hasWakeName }

        val access = page(R.string.step_access, R.array.step_access_points)
        permissionRows = StepRows(access.content, R.string.allow).also(permissions::addTo)
        pages += Page(access.root, VoiceView.Mood.WAITING, isStep = true, showsNext = true, permissionRows::allDone)

        keyStep(R.string.gemini_label, R.array.step_gemini_points, KeyForm.gemini(this, ::goOn), GEMINI)
        keyStep(R.string.youtube_label, R.array.step_youtube_points, KeyForm.youtube(this, ::goOn), YOUTUBE)
    }

    private fun keyStep(title: Int, points: Int, form: (ViewGroup) -> KeyForm, key: String) {
        val page = page(title, points)
        form(page.content).view.standAlone()
        page.root.tag = key
        pages += Page(page.root, VoiceView.Mood.WAITING, isStep = true, showsNext = false) { key(key).isNotEmpty() }
    }

    private fun page(title: Int, points: Int): WelcomePageBinding {
        val page = WelcomePageBinding.inflate(layoutInflater)
        page.title.setText(title)
        for (point in resources.getStringArray(points)) {
            val line = layoutInflater.inflate(R.layout.point, page.points, false) as android.widget.TextView
            line.text = point
            page.points.addView(line)
        }
        return page
    }

    private fun countReachable() = pages.indexOfFirst { !it.ready() }.let { if (it < 0) pages.size else it + 1 }

    private fun refresh() {
        permissionRows.refresh()
        permissions.refresh()
        val now = countReachable()
        val before = reachable
        reachable = now
        if (now > before) ui.pages.adapter?.notifyItemRangeInserted(before, now - before)
        if (now < before) ui.pages.adapter?.notifyItemRangeRemoved(now, before - now)
        ui.next.isEnabled = pages[ui.pages.currentItem].ready()
    }

    private fun goOn() {
        refresh()
        val current = ui.pages.currentItem
        if (!pages[current].ready()) return
        val following = (current + 1 until pages.size).firstOrNull { !pages[it].isStep || !pages[it].ready() }
        if (following == null) finishWelcome() else ui.pages.currentItem = following
    }

    private fun showPage(position: Int) {
        val page = pages[position]
        goBack.isEnabled = position > 0
        ui.progress.setProgressCompat(position + 1, true)
        ui.voice.mood = page.mood
        ui.next.isVisible = page.showsNext
        ui.next.isEnabled = page.ready()
        if (page.holdsKey) window.addFlags(FLAG_SECURE) else window.clearFlags(FLAG_SECURE)
        if (ui.panes.orientation == LinearLayout.VERTICAL)
            ui.voice.updateLayoutParams<LinearLayout.LayoutParams> { weight = if (page.isStep) STEP_SHAPE else SLIDE_SHAPE }
    }

    private fun showLearning(learning: Boolean) {
        ui.voice.mood = if (learning) VoiceView.Mood.THINKING else VoiceView.Mood.WAITING
        ui.pages.isUserInputEnabled = !learning
    }

    private fun finishWelcome() {
        welcomed = true
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private inner class PageAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = reachable
        override fun getItemViewType(position: Int) = position
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}
        override fun onCreateViewHolder(parent: ViewGroup, position: Int): RecyclerView.ViewHolder {
            val view = pages[position].view
            (view.parent as? ViewGroup)?.removeView(view)
            view.layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            return object : RecyclerView.ViewHolder(view) {}
        }
    }

    private companion object {
        const val SLIDE_SHAPE = 0.9f
        const val STEP_SHAPE = 0.3f
    }
}
