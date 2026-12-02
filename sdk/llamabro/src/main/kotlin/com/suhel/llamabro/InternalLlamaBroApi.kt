package com.suhel.llamabro

/**
 * Marks the seams the SDK's sibling modules are built on: the engine seam under `llamabro-testing`'s `FakeLlamaBro`
 * ([D27](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d27)), the hub's transport seam under
 * `llamabro-hub-testing`'s `FakeLlamaBroHub`
 * ([D75](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d75)), the raw tool registration
 * under `llamabro-typed`'s typed tools
 * ([D61](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d61)), and the raw exchange
 * (`spi.exchange`) that `llamabro-server` forwards requests through
 * ([D163](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d163)). Apps don't opt in: test
 * against the fakes instead. Anything marked can change in any release.
 */
@RequiresOptIn(
    message =
        "These seams are for the SDK's own sibling modules (llamabro-testing, llamabro-hub-testing, " +
            "llamabro-typed, llamabro-server); in tests use FakeLlamaBro or FakeLlamaBroHub. " +
            "They change without notice.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY)
public annotation class InternalLlamaBroApi
