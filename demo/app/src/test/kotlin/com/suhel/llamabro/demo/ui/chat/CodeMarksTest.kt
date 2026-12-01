package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.designsystem.patterns.chat.CodeMark.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What in a code block is coloured. */
class CodeMarksTest {
    private fun parts(code: String, language: String = "kotlin"): List<Pair<String, Kind>> =
        CodeMarks.marks(code, language).map { code.substring(it.start, it.end).trim() to it.kind }

    @Test fun keywordsTextNumbersAndCommentsAreEachFound() {
        val parts = parts("val name = \"Ada\" // who\nreturn 42")
        assertTrue("$parts", ("val" to Kind.Keyword) in parts && ("return" to Kind.Keyword) in parts)
        assertTrue("$parts", ("\"Ada\"" to Kind.Text) in parts)
        assertTrue("$parts", ("42" to Kind.Number) in parts)
        assertTrue("$parts", parts.any { (text, kind) -> kind == Kind.Comment && "who" in text })
    }

    @Test fun anAddressInQuotesIsTextAndQuotesInACommentAreAComment() {
        val address = parts("val site = \"https://example.com\"")
        assertTrue("$address", ("\"https://example.com\"" to Kind.Text) in address)
        assertFalse("$address", address.any { it.second == Kind.Comment })
        val comment = parts("// say \"val 42\"\nval x = 1")
        assertFalse("$comment", comment.any { it.second == Kind.Text })
        assertEquals("$comment", 1, comment.count { it.second == Kind.Keyword })
    }

    @Test fun noPartOverlapsAnotherOrReachesPastTheCodeHoweverMuchOfItIsWritten() {
        val code =
            "/* a \"note\" */\nfun main(args: Array<String>) {\n    val url = \"http://a.b/*c\" // \"x\" 1\n" +
                "    println('c' + 0x1F + 2.5f)\n}\n"
        for (language in listOf("kotlin", "python", "js", "sh", "c++")) {
            for (end in 0..code.length) {
                val written = code.substring(0, end)
                val marks = CodeMarks.marks(written, language)
                assertTrue(marks.all { it.start in 0 until it.end && it.end <= written.length })
                assertTrue("$language at $end: $marks", marks.zipWithNext().all { (a, b) -> a.end <= b.start })
            }
        }
    }

    @Test fun everyNameForALanguageItKnowsColoursAndAnyOtherIsPlain() {
        val names =
            "c h cpp c++ cc hpp cxx kotlin kt kts rust rs csharp c# cs coffeescript coffee javascript js jsx mjs " +
                "typescript ts tsx perl pl python py python3 ruby rb shell sh bash zsh go golang dart java swift php"
        for (name in names.split(' ') + "Kotlin") {
            assertTrue(name, CodeMarks.marks("x = \"text\"", name).isNotEmpty())
        }
        for (name in listOf(null, "", "text", "json", "default")) {
            assertTrue("$name", CodeMarks.marks("val x = \"text\"", name).isEmpty())
        }
    }

    @Test fun veryLongCodeIsPlain() {
        assertTrue(CodeMarks.marks("val x = 1\n".repeat(2_001), "kotlin").isEmpty())
    }
}
