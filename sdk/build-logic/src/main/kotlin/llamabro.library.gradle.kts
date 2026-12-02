// What every SDK library module shares: Android 37 to compile, Android 10 (API 29) as the floor, Java 17, and lint with
// warnings as errors, the explicit-API rule and the copy flag (D102), the instrumentation runner, consumer rules, the
// host tests' `llamabro.*` properties and the device tests' StrictMode rule. A module adds its namespace and what is
// its own.
import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

plugins.withId("com.android.library") {
    extensions.configure<LibraryExtension> {
        compileSdk = 37
        defaultConfig {
            minSdk = 29
            testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            if (file("consumer-rules.pro").exists()) consumerProguardFiles("consumer-rules.pro")
        }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
        lint {
            abortOnError = true
            warningsAsErrors = true
            checkDependencies = false
        }
        // every device test runs under every StrictMode guard (D240) through the one shared rule; a module with no
        // device tests has no test libraries to compile it against
        if (file("src/androidTest").exists()) {
            sourceSets
                .getByName("androidTest")
                .kotlin.directories
                .add(projectDir.resolve("../device-testing/kotlin").path)
        }
    }
    extensions.configure<KotlinAndroidProjectExtension> {
        explicitApi()
        compilerOptions {
            // a data class's copy is as visible as its constructor, so only the SDK makes the values it reports (D102)
            freeCompilerArgs.add("-Xconsistent-data-class-copy-visibility")
        }
    }
    // Every `-Pllamabro.*` Gradle property reaches the host tests' JVM as a system property; which test reads which is
    // documented in the test. The native library's directory also goes on the library path.
    val forwarded = providers.gradlePropertiesPrefixedBy("llamabro.")
    tasks.withType<Test>().configureEach {
        // A hung test fails its task, and Gradle stops the test's process. The longest SDK test task is the retrieval
        // evaluation, 455 s on a Mac's CPU (F191); check.sh's host tests with real models took 158 s together
        // (2026-12-02). About three times the longest; llamabro-typed-ksp, a JVM module without this convention, has
        // the same.
        timeout.set(java.time.Duration.ofMinutes(25))
        systemProperties(forwarded.get())
        forwarded.get()["llamabro.host.lib"]?.let { jvmArgs("-Djava.library.path=$it") }
    }
}
