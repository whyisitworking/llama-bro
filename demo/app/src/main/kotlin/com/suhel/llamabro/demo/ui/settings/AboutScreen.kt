package com.suhel.llamabro.demo.ui.settings

import android.content.Context
import android.content.res.Resources
import androidx.annotation.RawRes
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.res.stringResource
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.designsystem.components.GroupedList
import com.suhel.llamabro.demo.designsystem.components.ListRow
import com.suhel.llamabro.demo.designsystem.layout.Section
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingBody
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingPart
import com.suhel.llamabro.demo.designsystem.patterns.sheets.ReadingSheet
import com.suhel.llamabro.demo.text.Untranslated
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.suhel.llamabro.demo.designsystem.R as DesignR

/** The pinned llama.cpp build (design: the submodule at b12979). */
private const val LLAMA_CPP_BUILD = "b12979"

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember { appVersion(context) }
    var reading by rememberSaveable { mutableStateOf<Licence?>(null) }
    AboutContent(version, { reading = it }, onBack)
    reading?.let { LicenceSheet(it, onDismiss = { reading = null }) }
}

/**
 * What the app is made of and its licence's whole text, kept in the app so it opens offline: one row for each notice
 * the release build must show (NOTICE lists where each part is). First the native code, then the Kotlin and Java
 * libraries, then the fonts.
 */
@Untranslated("the parts' and licences' own names, as the licence texts name them")
enum class Licence(
    val of: String,
    val kind: String,
    @param:RawRes val text: Int,
) {
    LlamaCpp("llama.cpp", "MIT licence", R.raw.llama_cpp_mit),
    CppHttplib("cpp-httplib", "MIT licence", R.raw.cpp_httplib_mit),
    NlohmannJson("nlohmann/json", "MIT licence", R.raw.nlohmann_json_mit),
    RotateBits("rotate-bits", "MIT licence", R.raw.rotate_bits_mit),
    PublicDomain("stb_image, miniaudio, SHA-256, subprocess.h", "Public domain", R.raw.public_domain),
    LibCxx("libc++", "Apache licence 2.0 with LLVM exceptions", R.raw.llvm_apache_exceptions),
    Libraries("Kotlin, Jetpack, Ktor, Okio, Highlights and others", "Apache licence 2.0", R.raw.apache_2_0),
    CommonMark("commonmark-java", "BSD 2-Clause licence", R.raw.commonmark_java_bsd),
    Autolink("autolink-java", "MIT licence", R.raw.autolink_java_mit),
    Slf4j("SLF4J", "MIT licence", R.raw.slf4j_mit),
    Figtree("Figtree", "SIL Open Font Licence 1.1", DesignR.raw.figtree_ofl),
    SourceSerif("Source Serif 4", "SIL Open Font Licence 1.1", DesignR.raw.source_serif_4_ofl),
}

@Composable
private fun LicenceSheet(licence: Licence, onDismiss: () -> Unit) {
    val resources = LocalResources.current
    val text by produceState<String?>(null, licence) {
        value = withContext(Dispatchers.IO) { licenceText(resources, licence) }
    }
    ReadingSheet(licence.of, licence.kind, licenceParts(text), {}, onDismiss, LICENCE)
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
internal fun ColumnScope.LicenceContent(licence: Licence, text: String) =
    ReadingBody(licence.of, licence.kind, licenceParts(text), {}, LICENCE)

/** A licence's [text] as it is written, once it is read. */
private fun licenceParts(text: String?): List<ReadingPart> = listOfNotNull(text?.let { ReadingPart.Plain(it) })

private const val LICENCE = "licence"

/** The app's version, the llama.cpp build it carries, and what it is made of, each row opening its licence. */
@Composable
fun AboutContent(version: String, onLicence: (Licence) -> Unit, onBack: () -> Unit) {
    SettingsPage(stringResource(R.string.settings_about), onBack, Modifier.testTag("about")) {
        Section(stringResource(R.string.settings_versions)) {
            GroupedList {
                row { ListRow(stringResource(R.string.settings_version), trailing = version) }
                row { ListRow("llama.cpp", trailing = LLAMA_CPP_BUILD) }
            }
        }
        Section(stringResource(R.string.settings_licences)) {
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
