package com.suhel.llamabro.demo.ui.chat

import com.suhel.llamabro.demo.designsystem.patterns.chat.CodeMark
import com.suhel.llamabro.demo.designsystem.patterns.chat.CodeMarker
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.PhraseLocation
import dev.snipme.highlights.model.SyntaxLanguage

/**
 * The parts of code to colour, as dev.snipme:highlights finds them; the colours are the theme's. Its parts overlap: the
 * "//" of an address in quotes is a comment too. Read from the start, whichever of a text and a comment comes first
 * holds the rest of it, and a keyword or a number counts only outside both. Code in a language it doesn't know, or
 * longer than [LONGEST], has none.
 */
object CodeMarks : CodeMarker {
    override fun marks(code: String, language: String?): List<CodeMark> {
        val known = languageOf(language) ?: return emptyList()
        if (code.isBlank() || code.length > LONGEST) return emptyList()
        val found =
            try {
                Highlights
                    .Builder()
                    .code(code)
                    .language(known)
                    .build()
                    .getCodeStructure()
            } catch (
                @Suppress("TooGenericExceptionCaught") ignored: RuntimeException,
            ) {
                // colour is only a help: half-written code its patterns trip over is shown plain
                return emptyList()
            }
        val outer =
            found.strings.marks(CodeMark.Kind.Text) +
                (found.comments + found.multilineComments).marks(CodeMark.Kind.Comment)
        val inner = found.keywords.marks(CodeMark.Kind.Keyword) + found.literals.marks(CodeMark.Kind.Number)
        val kept = apart(outer.inside(code))
        return apart(inner.inside(code), kept).sortedBy { it.start }
    }

    private fun Iterable<PhraseLocation>.marks(kind: CodeMark.Kind) = map { CodeMark(it.start, it.end, kind) }

    private fun List<CodeMark>.inside(code: String) = filter { it.start in 0 until it.end && it.end <= code.length }

    /**
     * [kept] with those of [marks] that start outside every one before them, in order; the longer of two at one start.
     */
    private fun apart(marks: List<CodeMark>, kept: List<CodeMark> = emptyList()): List<CodeMark> {
        val taken = kept.toMutableList()
        var end = 0
        for (mark in marks.sortedWith(compareBy<CodeMark> { it.start }.thenByDescending { it.end })) {
            if (mark.start < end || kept.any { mark.start < it.end && it.start < mark.end }) continue
            taken += mark
            end = mark.end
        }
        return taken
    }

    private fun languageOf(name: String?): SyntaxLanguage? =
        when (val lower = name?.lowercase()) {
            "c", "h" -> SyntaxLanguage.C
            "cpp", "c++", "cc", "hpp", "cxx" -> SyntaxLanguage.CPP
            "kotlin", "kt", "kts" -> SyntaxLanguage.KOTLIN
            "rust", "rs" -> SyntaxLanguage.RUST
            "csharp", "c#", "cs" -> SyntaxLanguage.CSHARP
            "coffeescript", "coffee" -> SyntaxLanguage.COFFEESCRIPT
            "javascript", "js", "jsx", "mjs" -> SyntaxLanguage.JAVASCRIPT
            "typescript", "ts", "tsx" -> SyntaxLanguage.TYPESCRIPT
            "perl", "pl" -> SyntaxLanguage.PERL
            "python", "py", "python3" -> SyntaxLanguage.PYTHON
            "ruby", "rb" -> SyntaxLanguage.RUBY
            "shell", "sh", "bash", "zsh" -> SyntaxLanguage.SHELL
            "go", "golang" -> SyntaxLanguage.GO
            "dart", "java", "swift", "php" -> SyntaxLanguage.valueOf(lower.uppercase())
            else -> null
        }

    /** Longer code isn't worth the time its patterns take. */
    private const val LONGEST = 20_000
}
