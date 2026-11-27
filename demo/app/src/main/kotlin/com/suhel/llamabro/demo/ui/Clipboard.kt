package com.suhel.llamabro.demo.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

internal fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Llama Bro", text))
}
