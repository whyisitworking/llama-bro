plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    // llamabro-typed-ksp is a JVM module, and llamabro-typed runs it in its tests; declared here, as in the root build,
    // so both builds compile with the catalog's Kotlin (AGP alone brings an older one, which can't read the KSP API's)
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
    // the publish plugin's upload service is shared by every published module; loaded here once, it has one class for
    // all of them. Left to each module, llamabro-typed (whose own plugins give it a class loader of its own) loaded a
    // second copy and publishToMavenCentral failed before uploading anything
    id("llamabro.publish") apply false
}

apply(from = "build-backends.gradle.kts")

// The module list is sdk/modules.gradle.kts and nothing else: these tasks pick their modules by the conventions a
// module applies (llamabro.library, .native, .backend, .api-check, .publish), so a new module joins them by applying
// its conventions. The lists are lazy: they are read when the task graph is built, after every module is configured.
fun Project.applies(id: String) = pluginManager.hasPlugin(id)

fun libraries(include: (Project) -> Boolean = { true }) =
    subprojects.filter { it.applies("llamabro.library") && include(it) }

fun Project.isBackend() = applies("llamabro.backend")

fun Project.isNative() = applies("llamabro.native")

fun aggregate(name: String, description: String, paths: () -> List<String>) =
    tasks.register(name) {
        group = "verification"
        this.description = description
        dependsOn(provider(paths))
    }

aggregate("sdkApiCheck", "apiCheck of every module with a public API dump") {
    subprojects.filter { it.applies("llamabro.api-check") }.map { "${it.path}:apiCheck" }
}
aggregate("sdkApiDump", "apiDump of every module with a public API dump") {
    subprojects.filter { it.applies("llamabro.api-check") }.map { "${it.path}:apiDump" }
}
aggregate("sdkLint", "Android lint (warnings are errors) of every library but the backends") {
    libraries { !it.isBackend() }.map { "${it.path}:lintRelease" }
}
aggregate("backendsLint", "Android lint of the backends, which need buildBackends first") {
    libraries { it.isBackend() }.map { "${it.path}:lintRelease" }
}
aggregate("sdkUnitTest", "Unit tests of every library but the backends, and what the instrumented tests compile") {
    libraries { !it.isBackend() }.map { "${it.path}:testDebugUnitTest" } +
        // the published JVM modules (the KSP processor)
        subprojects
            .filter { it.applies("org.jetbrains.kotlin.jvm") && it.applies("llamabro.publish") }
            .map { "${it.path}:test" } +
        libraries { !it.isBackend() && it.file("src/androidTest").exists() }
            .map { "${it.path}:compileDebugAndroidTestKotlin" }
}
aggregate("backendsUnitTest", "Unit tests of the backends that have any") {
    libraries { it.isBackend() && it.file("src/test").exists() }.map { "${it.path}:testDebugUnitTest" }
}
aggregate("sdkAssembleRelease", "The release AAR of every library but the backends") {
    libraries { !it.isBackend() }.map { "${it.path}:assembleRelease" }
}

// A library that is neither native nor a backend carries no native code: its AAR has no jni/ entry. (The core's and the
// backends' AARs are checked in depth by scripts/check-aar.sh.)
tasks.register("checkPureAars") {
    group = "verification"
    description = "Fails if the AAR of a library without native code has a jni/ entry"
    // resolved when the task is configured, after every module is: the AAR files are inputs, and the task reads only them
    val modules = provider { libraries { !it.isNative() && !it.isBackend() } }
    val aars =
        modules.map { list ->
            list.map { it.layout.buildDirectory.file("outputs/aar/${it.name}-release.aar") }
        }
    dependsOn(modules.map { list -> list.map { "${it.path}:assembleRelease" } })
    inputs.files(aars)
    doLast {
        val bad =
            aars.get().map { it.get().asFile }.filter { aar ->
                java.util.zip
                    .ZipFile(aar)
                    .use { zip -> zip.entries().asSequence().any { it.name.startsWith("jni/") } }
            }
        check(bad.isEmpty()) { "native code in ${bad.joinToString { it.name }}" }
    }
}
