package com.suhel.llamabro.demo.designsystem.samples

import androidx.compose.runtime.Composable
import com.suhel.llamabro.demo.designsystem.effects.glass.GlassBackground

/**
 * A group of the design system's patterns, as the gallery titles it, and its screenshots' name: light, dark and large
 * text are recorded for it. Voice mode has none of its own here, as each of its states has one (SampleSnapshotsTest).
 */
internal class SampleGroup(val title: String, val golden: String?, val content: @Composable () -> Unit)

/**
 * Every pattern there is: what the gallery shows and the screenshot tests record, from one list so that neither lacks
 * what the other has. A test fails when a part of the design system is in none (docs/design/design-system.md).
 */
internal val SampleGroups: List<SampleGroup> =
    listOf(
        SampleGroup("Theme", "Theme") { ThemeSamples() },
        SampleGroup("Brand", "Brand") { BrandSamples() },
        SampleGroup("Surfaces", "Surfaces") { SurfacesSamples() },
        SampleGroup("Behind the glass", "GlassBackground") { GlassBackground() },
        SampleGroup("Sheet", "Sheet") { SheetSamples() },
        SampleGroup("Fit", "Fit") { FitSamples() },
        SampleGroup("Fit symbols", "FitSymbols") { FitSymbolSamples() },
        SampleGroup("Model rows", "ModelRows") { ModelRowSamples() },
        SampleGroup("Download panel", "DownloadPanel") { DownloadPanelSamples() },
        SampleGroup("Quant table", "QuantTable") { QuantTableSamples() },
        SampleGroup("Actions", "Actions") { ActionsSamples() },
        SampleGroup("Input", "Input") { InputSamples() },
        SampleGroup("Message bar voice", "ComposerVoice") { ComposerVoiceSamples() },
        SampleGroup("Message bar held", "ComposerVoice-Held") { ComposerHeldSamples() },
        SampleGroup("Lists", "Lists") { ListsSamples() },
        SampleGroup("Places in a menu", "NavRow") { NavRowSamples() },
        SampleGroup("Lists on a sheet", "ListsSheet") { ListsSheetSamples() },
        SampleGroup("Removal", "Removal") { RemovalSamples() },
        SampleGroup("Chat, open page", "ChatOpen") { ChatOpenSamples() },
        SampleGroup("Chat, bubbles", "ChatBubbles") { ChatBubbleSamples() },
        SampleGroup("Photo viewer", "PhotoViewer") { PhotoViewerSamples() },
        SampleGroup("Progress", "Progress") { ProgressSamples() },
        SampleGroup("Layout", "Layout") { LayoutSamples() },
        SampleGroup("Drawer", "Drawer") { DrawerSamples() },
        SampleGroup("Gaps", "Gaps") { GapSamples() },
        SampleGroup("Rows", "Rows") { RowsSamples() },
        SampleGroup("Rows on a sheet", "RowsSheet") { RowsSheetSamples() },
        SampleGroup("Screen", "Screen") { ScreenSamples() },
        SampleGroup("Library", "Library") { LibrarySamples() },
        SampleGroup("Library bar", "Library-Bar") { LibraryBarSamples() },
        SampleGroup("Voice mode", null) { VoiceModeSamples() },
        SampleGroup("Row kinds", "RowKinds") { RowKindSamples() },
        SampleGroup("Messages", "Messages") { MessageSamples() },
        SampleGroup("Chat parts", "ChatParts") { ChatPartSamples() },
        SampleGroup("Sheet kinds", "SheetKinds") { SheetKindSamples() },
        SampleGroup("Details and reading sheets", "ReadingSheets") { ReadingSheetSamples() },
    )
