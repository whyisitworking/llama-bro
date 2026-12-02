import org.gradle.api.attributes.Bundling
import java.time.Duration

// The repository's root build: the SDK's modules, its acceptance apps and the demo app (see settings.gradle.kts).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.detekt) apply false
}

apply(from = "sdk/build-backends.gradle.kts")

// Style and structure checks, run from here (the SDK's modules are in this build too):
//   ktlint: formatting and style, configured by .editorconfig (the command-line tool, pinned in the version catalog;
//           the Gradle plugin finds no Kotlin sources under AGP 9's built-in Kotlin)
//   detekt: smells, complexity, naming and structure, configured by config/detekt/detekt.yml
// `./gradlew qualityCheck` runs both and the unused-import check; `./gradlew ktlintFormat` fixes what ktlint can.
val ktlint: Configuration =
    configurations.create("ktlint") {
        // the tool's self-contained jar, not its dozens of modules
        attributes.attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.SHADOWED))
    }
dependencies { ktlint(libs.ktlint.cli) }

val ktlintSources =
    listOf(
        "**/src/**/*.kt",
        "**/*.gradle.kts",
        "!**/build/**",
        "!sdk/native/**",
        "!research/**",
        "!**/generated/**",
        // data files for a test to read (the bench edit prompt is Kotlin text), not source
        "!**/src/*/assets/**",
    )

fun registerKtlint(name: String, description: String, vararg extra: String) =
    tasks.register<JavaExec>(name) {
        group = "verification"
        this.description = description
        classpath = ktlint
        mainClass.set("com.pinterest.ktlint.Main")
        args(ktlintSources + extra)
    }

val ktlintCheck = registerKtlint("ktlintCheck", "Checks the style of every Kotlin file.")
registerKtlint("ktlintFormat", "Fixes the style of every Kotlin file where ktlint can.", "--format")

subprojects {
    apply(plugin = "dev.detekt")

    extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
        buildUponDefaultConfig.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        parallel.set(true)
    }
    // generated code (Room, KSP) is not ours to style
    val buildDir = layout.buildDirectory.get().asFile
    tasks.withType<dev.detekt.gradle.Detekt>().configureEach { exclude { it.file.startsWith(buildDir) } }
    // A hung test fails its task, and Gradle stops the test's process, which outlives a gradlew that is killed.
    // The longest task takes about a minute. The SDK's modules get a longer limit from their convention
    // (llamabro.library), since their host tests can run real models.
    if (path.startsWith(":demo:")) {
        tasks.withType<Test>().configureEach { timeout.set(Duration.ofMinutes(10)) }
    }
    // The type-resolving tasks' classpath holds R.jar and dependency jars only, so BuildConfig, which javac generates
    // into the variant's classes directory, is unresolved (F200). The SDK's projects get it here; the demo's get it in
    // the demo's own stage. The classpath is a convention the plugin sets (the variant's Kotlin output and libraries),
    // which `from` would replace, so the same convention is set again with javac's output added. The flatMap does not
    // carry javac's task dependency (without the dependsOn, javac did not run), so it is declared.
    if (projectDir.toPath().startsWith(rootDir.toPath().resolve("sdk"))) {
        val androidProject =
            listOf(
                "com.android.library",
                "com.android.application",
            ).any { pluginManager.hasPlugin(it) }

        fun addJavacOutput(task: Task, classpath: ConfigurableFileCollection, prefix: String) {
            val variant = task.name.removePrefix(prefix) // detektDebug -> Debug
            if (variant.isEmpty()) return
            val javac = "compile${variant}JavaWithJavac"
            val kotlin = "compile${variant}Kotlin"
            if (javac !in task.project.tasks.names || kotlin !in task.project.tasks.names) {
                if (androidProject) {
                    logger.warn(
                        "${task.path}: no $javac sibling, so BuildConfig stays unresolved (F200)",
                    )
                }
                return
            }
            val kotlinTask = task.project.tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>(kotlin)
            val javacTask = task.project.tasks.named<JavaCompile>(javac)
            classpath.convention(
                kotlinTask.flatMap { it.destinationDirectory },
                kotlinTask.map { it.libraries },
                javacTask.flatMap { it.destinationDirectory },
            )
            task.dependsOn(javacTask)
        }
        tasks.withType<dev.detekt.gradle.Detekt>().configureEach { addJavacOutput(this, classpath, "detekt") }
        tasks.withType<dev.detekt.gradle.DetektCreateBaselineTask>().configureEach {
            addJavacOutput(this, classpath, "detektBaseline")
        }
    }
}

// neither ktlint 1.x nor detekt without type resolution reports an unused import
val importCheck =
    tasks.register<Exec>("importCheck") {
        group = "verification"
        description = "Fails on an unused Kotlin import."
        commandLine("python3", rootProject.file("config/check-imports.py").path, rootProject.projectDir.path)
    }

tasks.register("qualityCheck") {
    group = "verification"
    description = "ktlint, detekt (with type resolution on main code) and the unused-import check on every module."
    dependsOn(ktlintCheck, importCheck, subprojects.map { "${it.path}:detekt" })
    // the rules that need types (unused code, ignored results, unsafe calls) run only with the compiled main code
    dependsOn(provider { subprojects.mapNotNull { it.tasks.findByName("detektMain") } })
}
