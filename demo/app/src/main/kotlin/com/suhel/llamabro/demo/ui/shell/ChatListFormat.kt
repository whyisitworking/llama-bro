package com.suhel.llamabro.demo.ui.shell

import android.text.format.DateFormat
import androidx.annotation.StringRes
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.ChatSummary
import com.suhel.llamabro.demo.models.Names
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiText
import com.suhel.llamabro.hub.HfModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The drawer's groups (demo design §4.2). */
enum class DayGroup(
    @param:StringRes val label: Int,
) {
    Today(R.string.common_today),
    ThisWeek(R.string.shell_this_week),
    Earlier(R.string.shell_earlier),
}

/** A group of chats, newest first inside. */
data class ChatGroup(val group: DayGroup, val chats: List<ChatSummary>)

/** What a chat list shows for chats: grouping by day, the row's time and the "Model: last text" preview. */
object ChatListFormat {
    private const val WEEK_DAYS = 6L

    fun dayGroup(updatedAt: Long, now: Long, zone: ZoneId): DayGroup {
        val day = Instant.ofEpochMilli(updatedAt).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when {
            day >= today -> DayGroup.Today
            !day.isBefore(today.minusDays(WEEK_DAYS)) -> DayGroup.ThisWeek
            else -> DayGroup.Earlier
        }
    }

    /** [chats] must already be newest first; empty groups are left out. */
    fun group(chats: List<ChatSummary>, now: Long, zone: ZoneId): List<ChatGroup> =
        chats
            .groupBy { dayGroup(it.updatedAt, now, zone) }
            .map { (group, list) -> ChatGroup(group, list) }
            .sortedBy { it.group.ordinal }

    /** The time of a row: the time today, the weekday within the last week, else the date. */
    fun rowTime(updatedAt: Long, now: Long, zone: ZoneId, locale: Locale = Locale.getDefault()): String {
        val at = Instant.ofEpochMilli(updatedAt).atZone(zone)
        return when (dayGroup(updatedAt, now, zone)) {
            DayGroup.Today -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(at)
            DayGroup.ThisWeek -> DateTimeFormatter.ofPattern("EEE", locale).format(at)
            DayGroup.Earlier -> dayMonth(locale).format(at)
        }
    }

    /**
     * A day and its month as [locale] writes them, "5 Dec" or "Dec 5" (D264). A plain JVM test's Android stub gives no
     * pattern, so it falls back to the design's "5 Dec".
     */
    fun dayMonth(locale: Locale): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM") ?: "d MMM", locale)

    /** "Gemma 3 4B: Here's a tighter…" for a reply, "You: what about…" for the user's last message. */
    fun preview(chat: ChatSummary): UiText {
        if (chat.isEmpty) return "".asUiText()
        // a reply with no answer text that the user stopped (while it was still thinking) says so, not a blank
        val text =
            chat.lastText
                .replace('\n', ' ')
                .trim()
        val last =
            when {
                text.isNotEmpty() -> text.asUiText()
                chat.lastStopped -> uiText(R.string.common_stopped)
                else -> "".asUiText()
            }
        val who =
            when {
                chat.lastFromUser -> uiText(R.string.common_you)
                else -> modelName(chat.modelKey)?.asUiText() ?: uiText(R.string.common_model)
            }
        return uiText(R.string.shell_preview, who, last)
    }

    /** The model's name for [modelKey]; null for a key that doesn't parse. */
    fun modelName(modelKey: String): String? = runCatching { Names.of(HfModel.parse(modelKey)) }.getOrNull()

    /** The first letter of the model's name, or of [unnamed] for a key that doesn't parse. */
    fun avatarLetter(modelKey: String, unnamed: String = "?"): String =
        (modelName(modelKey) ?: unnamed).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
}
