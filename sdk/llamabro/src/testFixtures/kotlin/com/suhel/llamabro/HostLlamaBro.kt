package com.suhel.llamabro

import com.suhel.llamabro.internal.JniEngine
import com.suhel.llamabro.internal.LlamaBroRuntime
import org.junit.AssumptionViolatedException
import java.io.File

/**
 * A [LlamaBro] over the real native core built for this machine, for other modules' host end-to-end tests
 * (`llamabro-typed`'s `HostTypedTest`). [libDir] holds the host build's libraries, which must also be on
 * `java.library.path`. A test fixture, kept out of the release AAR.
 */
@InternalLlamaBroApi
public fun hostLlamaBro(libDir: String, filesDir: File, config: LlamaBroConfig = LlamaBroConfig.Default): LlamaBro =
    LlamaBro(LlamaBroRuntime(JniEngine, filesDir, libDir, config))

/**
 * The system property [name] that `sdk/scripts/check.sh` gives the host end-to-end tests; without it (any other run) the
 * test is skipped, saying [why].
 */
@InternalLlamaBroApi
public fun hostProperty(name: String, why: String = "host end-to-end runs from sdk/scripts/check.sh"): String =
    System.getProperty(name) ?: throw AssumptionViolatedException("$why ($name is not set)")
