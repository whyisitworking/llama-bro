package com.suhel.llamabro.demo.data.db

/**
 * A document attached to a message: its text's [file] name in the `DocumentStore`, its own [name], its [pages] when it
 * is a PDF, and whether the model reads it [whole] or searches it: null until that is decided, once, and kept then.
 */
data class MessageDocument(val file: String, val name: String, val pages: Int? = null, val whole: Boolean? = null)
