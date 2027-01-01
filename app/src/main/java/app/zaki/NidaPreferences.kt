package app.zaki

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

internal const val GEMINI = "gemini"
internal const val YOUTUBE = "youtube"
private const val LISTENING_DISABLED = "off"
private const val WAKE_PHONES = "wake_sounds"
private const val WAKE_LABEL = "wake_name"
private const val WELCOMED = "welcomed"
private const val SUGGESTED = "suggested"
private const val MAX_SUGGESTED = 90

internal val Context.settings: SharedPreferences
    get() = getSharedPreferences("zaki", Context.MODE_PRIVATE)

internal fun Context.key(name: String) = settings.getString(name, "").orEmpty()

internal var Context.listeningDisabled: Boolean
    get() = settings.getBoolean(LISTENING_DISABLED, false)
    set(value) = settings.edit { putBoolean(LISTENING_DISABLED, value) }

internal var Context.suggestedVideos: List<String>
    get() = settings.getString(SUGGESTED, "").orEmpty().split(",").filter(String::isNotEmpty)
    set(value) = settings.edit { putString(SUGGESTED, value.takeLast(MAX_SUGGESTED).joinToString(",")) }

internal val Context.wakePhones: String
    get() = settings.getString(WAKE_PHONES, "").orEmpty()

internal val Context.hasWakeName get() = wakePhones.isNotEmpty()

internal val Context.wakeName: String
    get() = settings.getString(WAKE_LABEL, "").orEmpty()

internal fun Context.saveWakeName(name: String, phones: String) = settings.edit {
    putString(WAKE_PHONES, phones)
    putString(WAKE_LABEL, name)
}

internal var Context.welcomed: Boolean
    get() = settings.getBoolean(WELCOMED, false)
    set(value) = settings.edit { putBoolean(WELCOMED, value) }
