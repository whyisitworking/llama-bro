package com.suhel.llamabro.demo.ui.debug

import android.net.Uri
import android.os.Build
import android.os.Debug
import android.util.AtomicFile
import com.suhel.llamabro.demo.library.PdfReadPath
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The phone a probe ran on, written into the results so a number is never read without its API level. */
@Serializable
data class PdfProbeDevice(
    val release: String,
    val sdkInt: Int,
    val sExtension: Int?,
    val reader: String,
    /** Why there is no reader, when there is none. */
    val unsupportedReason: String? = null,
) {
    companion object {
        internal fun of(path: PdfReadPath, sExtension: Int?) =
            PdfProbeDevice(
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT,
                sExtension,
                path.label,
                (path as? PdfReadPath.Unsupported)?.reason,
            )
    }
}

/** What [label] says for a phone with no reader. */
const val UNSUPPORTED_LABEL = "Unsupported"

/** The reader as a person reads it in the header and in the results. */
val PdfReadPath.label: String
    get() =
        when (this) {
            PdfReadPath.Renderer -> "PdfRenderer"
            PdfReadPath.PreV -> "PdfRendererPreV"
            is PdfReadPath.Unsupported -> UNSUPPORTED_LABEL
        }

/**
 * The process's memory at one moment, two ways: [getPss] is `Debug.getPss()` as returned (its unit is not documented in
 * the framework's source), and [totalPssKb] is `Debug.MemoryInfo.totalPss`, documented in kB.
 */
@Serializable
data class PssSample(val getPss: Long, val totalPssKb: Int) {
    companion object {
        fun now(): PssSample {
            val info = Debug.MemoryInfo().also(Debug::getMemoryInfo)
            return PssSample(Debug.getPss(), info.totalPss)
        }
    }
}

/** Hands out "this is the process's first file" once, however many view models ask. */
internal class ColdClaim {
    private val claimed = AtomicBoolean(false)

    /** True for the first caller only. */
    fun claim(): Boolean = !claimed.getAndSet(true)
}

/** The claim every probe in this process shares. */
internal val processColdClaim = ColdClaim()

/**
 * What one file measured. Times are milliseconds of the first ("cold") run unless named otherwise, and
 * [PdfTextResult.Extracted] says exactly what each covers. Cold means cold for this process (its first file, with the
 * platform renderer loaded for the first time), not for the disk cache: the file may already be in memory.
 * [warmMillis] is the second run, right after the first, and [firstInProcess] says whether this was the process's
 * first file.
 *
 * Memory: [pssBefore] after a garbage collection and before the run, [pssOpen] after the last page with the document
 * still open (the cost of reading it), [pssAfter] once it is closed (what is left behind).
 *
 * A file that failed carries [error], one sentence for the screen, and [errorDetail], the exception's message for the
 * logs; its measurements are zero. [textFile] is the file in the results folder that holds the text, when there is one.
 */
@Serializable
data class PdfProbeRecord(
    val name: String,
    val bytes: Long,
    val pages: Int = 0,
    val items: Int = 0,
    val characters: Int = 0,
    val openMillis: Long = 0,
    val firstPageMillis: Long = 0,
    val coldMillis: Long = 0,
    val warmMillis: Long = 0,
    val firstInProcess: Boolean = false,
    val pssBefore: PssSample = PssSample(0, 0),
    val pssOpen: PssSample = PssSample(0, 0),
    val pssAfter: PssSample = PssSample(0, 0),
    val noText: Boolean = false,
    val textFile: String? = null,
    val error: String? = null,
    val errorDetail: String? = null,
) {
    /** What reading the file cost while it was open, in kB. */
    val openCostKb: Int get() = pssOpen.totalPssKb - pssBefore.totalPssKb

    /** What was left after it closed, in kB. */
    val retainedKb: Int get() = pssAfter.totalPssKb - pssBefore.totalPssKb

    /** One line for logcat, the same fields in the same order for every file. */
    fun logLine(): String =
        if (error != null) {
            "name=$name bytes=$bytes error=$error detail=$errorDetail"
        } else {
            "name=$name bytes=$bytes pages=$pages items=$items chars=$characters openMs=$openMillis " +
                "firstPageMs=$firstPageMillis coldMs=$coldMillis warmMs=$warmMillis firstInProcess=$firstInProcess " +
                "pssKb=${pssBefore.totalPssKb}/${pssOpen.totalPssKb}/${pssAfter.totalPssKb} noText=$noText " +
                "textFile=$textFile"
        }
}

/** The file `results.json` holds: the device and every record so far. */
@Serializable
data class PdfProbeResults(val device: PdfProbeDevice, val files: List<PdfProbeRecord>)

/** A PDF the person picked: what the document provider says it is, and where to read it. */
data class PdfProbeFile(val uri: Uri, val name: String, val bytes: Long)

/** The size of a file whose provider doesn't give one. */
const val UNKNOWN_SIZE = -1L

/** What measuring a file left: its record, and the text to keep when it had any pages to read. */
data class PdfProbeOutcome(val record: PdfProbeRecord, val text: String? = null)

/** One lock for the results folder, for every store and every activity instance in the process. */
private val folderLock = Mutex()

/**
 * Where a probe's output lands: `filesDir/pdf-probe`, pulled over adb with `run-as`. Each call adds to what the folder
 * already holds, so results survive a new launch and a killed process. A text file is numbered after the highest
 * number already in the folder and is created, never overwritten, so a gap in the numbering cannot reuse a name.
 */
class PdfProbeStore(private val folder: File) {
    private val json =
        Json {
            prettyPrint = true
            // an earlier build's file, with fields this one doesn't know, still merges
            ignoreUnknownKeys = true
        }

    /**
     * Writes [text] (when there is any) and adds [record] to `results.json`, replacing the device with [device].
     * Returns the record as saved, with its [PdfProbeRecord.textFile]. A results file that can't be read is moved to
     * the next free `results.unreadable-N.json` first, and the move failing is a failure here.
     */
    suspend fun append(record: PdfProbeRecord, text: String?, device: PdfProbeDevice): PdfProbeRecord =
        folderLock.withLock {
            folder.mkdirs()
            val earlier = readResults().orEmpty()
            val saved = record.copy(textFile = text?.let { createTextFile(record.name, it) })
            val results = AtomicFile(File(folder, RESULTS_FILE))
            val output = results.startWrite()
            try {
                output.write(
                    json
                        .encodeToString(PdfProbeResults.serializer(), PdfProbeResults(device, earlier + saved))
                        .encodeToByteArray(),
                )
                results.finishWrite(output)
            } catch (e: IOException) {
                results.failWrite(output)
                throw e
            }
            saved
        }

    private fun readResults(): List<PdfProbeRecord>? {
        val file = File(folder, RESULTS_FILE)
        if (!file.exists()) return null
        return runCatching {
            json.decodeFromString(PdfProbeResults.serializer(), AtomicFile(file).readFully().decodeToString())
        }.map { it.files }
            .getOrElse {
                // kept aside, never overwritten: it may hold an earlier run's only copy of the numbers
                val aside = generateSequence(1) { n -> n + 1 }.map { n -> File(folder, "results.unreadable-$n.json") }
                if (!file.renameTo(aside.first { free -> !free.exists() })) {
                    throw IOException("Couldn't move aside $RESULTS_FILE")
                }
                null
            }
    }

    private fun createTextFile(name: String, text: String): String {
        val highest =
            folder.list().orEmpty().mapNotNull {
                NUMBERED_TEXT
                    .find(it)
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull()
            }
        val file =
            generateSequence(highest.maxOrNull().let { (it ?: 0) + 1 }) { it + 1 }
                .map { place -> File(folder, textFileName(place, name)) }
                .first { it.createNewFile() }
        file.writeText(text)
        return file.name
    }

    companion object {
        const val RESULTS_FILE = "results.json"
        const val FOLDER = "pdf-probe"
        private val NUMBERED_TEXT = Regex("^(\\d+)-.*\\.txt$")
    }
}

/** The text file for the [place]th result: its number, then [displayName] made safe for a file system. */
fun textFileName(place: Int, displayName: String): String =
    "${place.toString().padStart(PLACE_DIGITS, '0')}-${sanitisedStem(displayName)}.txt"

/**
 * [displayName] without its extension and with anything outside letters, digits, dot, dash and underscore made `_`, so
 * a provider's name can never name a path outside the folder. A name with nothing left to read (all of it in a script
 * the filter removes) becomes "document".
 */
fun sanitisedStem(displayName: String): String {
    val stem =
        displayName
            .removeSuffix(".pdf")
            .removeSuffix(".PDF")
            .replace(UNSAFE, "_")
            .trimStart('.')
            .take(MAX_STEM)
    return if (stem.all { it == '_' }) "document" else stem
}

private val UNSAFE = Regex("[^A-Za-z0-9._-]")

/** Long enough to tell files apart, short enough for every file system. */
private const val MAX_STEM = 100

private const val PLACE_DIGITS = 3
