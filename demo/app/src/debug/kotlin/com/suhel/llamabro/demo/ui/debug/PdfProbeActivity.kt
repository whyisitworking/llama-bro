package com.suhel.llamabro.demo.ui.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.suhel.llamabro.demo.designsystem.foundation.DemoTheme

/**
 * A debug-only screen that reads the text of PDFs with the platform's renderer and measures it, so the reader can be
 * judged on real files before it ships. Started from adb; it has no launcher entry.
 */
class PdfProbeActivity : ComponentActivity() {
    private val viewModel by viewModels<PdfProbeViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { DemoTheme { PdfProbeScreen(viewModel, onClose = ::finish) } }
    }
}
