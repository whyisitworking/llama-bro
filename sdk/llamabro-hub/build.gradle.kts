import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.library)
    id("llamabro.library")
    id("llamabro.api-check")
    id("llamabro.publish")
}

// The build the User-Agent names (D207): the one sdk/native/llama.build holds.
val llamaBuild: Provider<String> =
    providers.fileContents(layout.projectDirectory.file("../native/llama.build")).asText.map { text ->
        text.trim().also {
            check(Regex("b[0-9]+").matches(it)) {
                "sdk/native/llama.build must hold one llama.cpp build tag like b12653, not '$it'"
            }
        }
    }

/** Writes build.properties into a generated resources directory, where the transport reads the versions it names. */
abstract class WriteBuildProperties : DefaultTask() {
    @get:Input abstract val sdkVersion: Property<String>

    @get:Input abstract val llamaCpp: Property<String>

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun write() {
        val file = outputDir.get().asFile.resolve("com/suhel/llamabro/hub/build.properties")
        file.parentFile.mkdirs()
        file.writeText("version=${sdkVersion.get()}\nllamaCpp=${llamaCpp.get()}\n")
    }
}

description = "Model search and resumable downloads from the Hugging Face Hub for Llama Bro."

android {
    namespace = "com.suhel.llamabro.hub"
}

androidComponents {
    onVariants { variant ->
        val task =
            tasks.register<WriteBuildProperties>(
                "write${variant.name.replaceFirstChar { it.uppercase() }}BuildProperties",
            ) {
                sdkVersion.set(provider { project.version.toString() })
                llamaCpp.set(llamaBuild)
            }
        variant.sources.resources?.addGeneratedSourceDirectory(task, WriteBuildProperties::outputDir)
    }
}

kotlin {
    // the transport and storage seam is public only for llamabro-hub-testing (InternalLlamaBroApi, D27, D75)
    compilerOptions {
        optIn.add("com.suhel.llamabro.InternalLlamaBroApi")
    }
}

dependencies {
    api(project(":llamabro"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

tasks.withType<Test>().configureEach {
    systemProperty("llamabro.hub.fake", projectDir.resolve("../scripts/hub-fake/fake_hub.py").canonicalPath)
    // the User-Agent test compares with the same two values the resource is made from (D207)
    systemProperty("llamabro.hub.version", project.version.toString())
    systemProperty("llamabro.hub.llama.build", llamaBuild.get())
}
