package com.suhel.llamabro.demo.text

/**
 * Text in this declaration is not the app's to translate (D264), for the [reason] given: a prompt the model reads, an
 * API term, a licence. The demo's lint check (`DemoHardcodedText`) lets its literals through.
 */
@Retention(AnnotationRetention.SOURCE)
@Target(
    AnnotationTarget.FILE,
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
    AnnotationTarget.EXPRESSION,
    AnnotationTarget.LOCAL_VARIABLE,
)
annotation class Untranslated(val reason: String)
