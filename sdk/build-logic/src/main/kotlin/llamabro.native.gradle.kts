// What a module with native code shares: the one NDK the native build uses (one file for the scripts, the workflows and
// this), arm64-v8a only by design, and lint's ChromeOS note for that choice switched off.
import com.android.build.api.dsl.LibraryExtension

plugins.withId("com.android.library") {
    extensions.configure<LibraryExtension> {
        ndkVersion = projectDir.resolve("../native/ndk.version").readText().trim()
        defaultConfig {
            ndk { abiFilters += "arm64-v8a" }
        }
        lint {
            disable += "ChromeOsAbiSupport"
        }
    }
}
