package com.suhel.llamabro.demo.text

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources

/**
 * A line of the app's own words, held as its string resource and arguments rather than as English, so the layers below
 * the screens (a limit, a problem, a format) say what to show and the screen says it in the phone's language (D264).
 * An argument that is itself a [UiText] is resolved first; any other argument is formatted as it is.
 */
@Immutable
sealed interface UiText {
    fun resolve(resources: Resources): String

    /** A string resource [id] with its format [args]. */
    data class Res(
        @param:StringRes val id: Int,
        val args: List<Any> = emptyList(),
    ) : UiText {
        override fun resolve(resources: Resources): String =
            if (args.isEmpty()) resources.getString(id) else resources.getString(id, *resolved(args, resources))
    }

    /** A plurals resource [id] chosen by [count], with its format [args] (by default the count itself). */
    data class Plural(
        @param:PluralsRes val id: Int,
        val count: Int,
        val args: List<Any> = listOf(count),
    ) : UiText {
        override fun resolve(resources: Resources): String =
            resources.getQuantityString(id, count, *resolved(args, resources))
    }

    /** [parts] on one line, the design's middle dot between them; a part that resolves blank is left out. */
    data class Dotted(val parts: List<UiText>) : UiText {
        override fun resolve(resources: Resources): String =
            parts.map { it.resolve(resources) }.filter(String::isNotBlank).joinToString(DOT)
    }

    /** Words that aren't the app's to translate: a model's name, the person's own words, a number already formatted. */
    data class Raw(val value: String) : UiText {
        override fun resolve(resources: Resources): String = value
    }
}

/** The string resource [id], with [args]. */
fun uiText(
    @StringRes id: Int,
    vararg args: Any,
): UiText = UiText.Res(id, args.toList())

/** The plurals resource [id] for [count], with [args] (by default the count). */
fun uiPlural(
    @PluralsRes id: Int,
    count: Int,
    vararg args: Any,
): UiText = UiText.Plural(id, count, if (args.isEmpty()) listOf(count) else args.toList())

/** This text as it is: not the app's words. */
fun String.asUiText(): UiText = UiText.Raw(this)

/** The text in the current configuration's language. */
@Composable
@ReadOnlyComposable
fun UiText.resolve(): String = resolve(LocalResources.current)

/** The design's separator between parts of one line: a middle dot, held to the part before it. */
const val DOT = "\u00A0· "

private fun resolved(args: List<Any>, resources: Resources): Array<Any> =
    args.map { if (it is UiText) it.resolve(resources) else it }.toTypedArray()
