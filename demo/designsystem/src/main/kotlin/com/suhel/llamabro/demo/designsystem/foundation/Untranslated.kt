package com.suhel.llamabro.demo.designsystem.foundation

/**
 * Text in this declaration is not the person's to read (D264), for the [reason] given: an icon's internal name, an
 * animation's label for the tools, a shader's source. The demo's lint check (`DemoHardcodedText`) matches it by name,
 * as it does the app's own.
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
