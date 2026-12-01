package com.suhel.llamabro.demo.ui.settings

import android.content.Context
import android.content.res.Resources
import androidx.annotation.RawRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.DemoSheet
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.components.SheetHeader
import com.suhel.llamabro.demo.designsystem.foundation.DemoType
import com.suhel.llamabro.demo.designsystem.foundation.LocalDemoColors
import com.suhel.llamabro.demo.designsystem.layout.Section
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.suhel.llamabro.demo.designsystem.R as DesignR

/** The pinned llama.cpp build (design: the submodule at b12653). */
private const val LLAMA_CPP_BUILD = "b12653"

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember { appVersion(context) }
    var reading by rememberSaveable { mutableStateOf<Licence?>(null) }
    AboutContent(version, { reading = it }, onBack)
    reading?.let { LicenceSheet(it, onDismiss = { reading = null }) }
}

/** What the app is made of and its licence's whole text, kept in the app so it opens offline. */
enum class Licence(
    val of: String,
    val kind: String,
    @param:RawRes val text: Int,
) {
    LlamaCpp("llama.cpp", "MIT licence", R.raw.llama_cpp_mit),
    Figtree("Figtree", "SIL Open Font Licence 1.1", DesignR.raw.figtree_ofl),
    SourceSerif("Source Serif 4", "SIL Open Font Licence 1.1", DesignR.raw.source_serif_4_ofl),
    CommonMark("commonmark-java", "BSD 2-Clause licence", R.raw.commonmark_java_bsd),
    Highlights("Highlights", "Apache licence 2.0", R.raw.apache_2_0),
    Jetpack("Jetpack Compose, Room, WorkManager", "Apache licence 2.0", R.raw.apache_2_0),
}

@Composable
private fun LicenceSheet(licence: Licence, onDismiss: () -> Unit) {
    val resources = LocalResources.current
    val text by produceState<String?>(null, licence) {
        value = withContext(Dispatchers.IO) { licenceText(resources, licence) }
    }
    DemoSheet(onDismissRequest = onDismiss, expandable = true) { text?.let { LicenceContent(licence, it) } }
}

/**
 * [licence]'s text, word for word. The files break their lines at about 75 characters, which would break every second
 * line on a phone, so a full line is joined to the one after it; a short one (a heading, a rule, the last of a
 * paragraph) ends where it ends.
 */
internal fun licenceText(resources: Resources, licence: Licence): String =
    resources.openRawResource(licence.text).bufferedReader().useLines { lines ->
        val text = StringBuilder()
        var full = false
        for (line in lines.map(String::trim)) {
            if (text.isNotEmpty()) text.append(if (full && line.isNotEmpty()) ' ' else '\n')
            text.append(line)
            full = line.length >= FULL_LINE
        }
        text.trim().toString()
    }

/** The shortest a line broken for its length is in these files. */
private const val FULL_LINE = 60

/** The sheet's contents, without the window: whose licence it is, then its text as written. */
@Composable
internal fun ColumnScope.LicenceContent(licence: Licence, text: String) {
    val colors = LocalDemoColors.current
    // the header's row is taller than its title, which is gap enough over the line under it
    Column(Modifier.testTag("licence_sheet")) {
        SheetHeader(licence.of)
        Text(licence.kind, color = colors.muted, style = DemoType.bodyMedium)
    }
    Text(text, Modifier.testTag("licence_text"), color = colors.ink, style = DemoType.bodyMedium)
}

/** The app's version, the llama.cpp build it carries, and what it is made of, each row opening its licence. */
@Composable
fun AboutContent(version: String, onLicence: (Licence) -> Unit, onBack: () -> Unit) {
    SettingsPage("About", onBack, Modifier.testTag("about")) {
        Section("Versions") {
            GroupedList {
                row { ListRow("Version", trailing = version) }
                row { ListRow("llama.cpp", trailing = LLAMA_CPP_BUILD) }
            }
        }
        Section("Licences") {
            GroupedList {
                for (licence in Licence.entries) {
                    row {
                        ListRow(
                            licence.of,
                            subtitle = licence.kind,
                            chevron = true,
                            onClick = { onLicence(licence) },
                            modifier = Modifier.testTag("licence_${licence.name}"),
                        )
                    }
                }
            }
        }
    }
}

private fun appVersion(context: Context): String =
    runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "dev"
    }.getOrDefault("dev")
