<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/llama-bro-banner-dark.webp">
    <img src="assets/llama-bro-banner-light.webp" width="100%" alt="Llama Bro: a llama's head drawn in one violet-to-orange line, beside the name">
  </picture>
</p>

<h3 align="center">Run open models inside your Android app.</h3>

<p align="center">
  A Kotlin SDK built on llama.cpp. Any GGUF model, on the phone's NPU, GPU or CPU.<br>
  No server, no API key, nothing leaves the device.
</p>

<p align="center">
  <a href="https://central.sonatype.com/namespace/io.github.whyisitworking"><img src="https://img.shields.io/maven-central/v/io.github.whyisitworking/llamabro?color=7B44F6&label=Maven%20Central" alt="Maven Central"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-7B44F6" alt="License: Apache-2.0"></a>
  <a href="#installation"><img src="https://img.shields.io/badge/Android-10%2B%20%C2%B7%20arm64-7B44F6" alt="Android 10 and up, arm64"></a>
  <a href="docs/decisions.md#d256"><img src="https://img.shields.io/badge/llama.cpp-b12979-7B44F6" alt="llama.cpp build b12979"></a>
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.suhel.llamabro.demo"><img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" height="60" align="middle" alt="Get it on Google Play"></a>
  <a href="https://github.com/whyisitworking/llama-bro/releases/latest/download/llama-bro-demo.apk"><img src="https://img.shields.io/badge/Download-the%20demo%20APK-F7883F?style=for-the-badge&logo=android&logoColor=white" height="40" align="middle" alt="Download the demo APK"></a>
</p>

<p align="center">
  <picture>
    <source media="(max-width: 600px) and (prefers-color-scheme: dark)" srcset="assets/readme/stats-narrow-dark.svg">
    <source media="(max-width: 600px)" srcset="assets/readme/stats-narrow-light.svg">
    <source media="(prefers-color-scheme: dark)" srcset="assets/readme/stats-dark.svg">
    <img src="assets/readme/stats-light.svg" width="100%" alt="Four measured numbers: how fast the NPU reads a prompt, how fast a code edit is drafted, how soon a spoken reply starts, and how many test cases answer exactly as upstream's llama-server">
  </picture>
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#demo-app">Demo app</a> ·
  <a href="#installation">Installation</a> ·
  <a href="#usage">Usage</a> ·
  <a href="#performance">Performance</a> ·
  <a href="#story">Story</a>
</p>

## Features

Twelve things one Kotlin API does, each running inside your app's process.

<table>
<tr>
<td width="33%"><a href="#chat">Chat</a><br>Replies stream as they're written. It can think first, try again, and resume saved chats.</td>
<td width="33%"><a href="#tools">Tools</a><br>The model calls your Kotlin functions, and waits for approval when you say so.</td>
<td width="33%"><a href="#typed-output">Typed output</a><br>A reply shaped by your data class. JSON that doesn't match can't be written.</td>
</tr>
<tr>
<td><a href="#images">Images</a><br>Ask a question about a photo.</td>
<td><a href="#transcription">Transcription</a><br>Speech to text, from a file or live from the microphone.</td>
<td><a href="#voice">Voice</a><br>A spoken conversation. The reply starts <!-- bench:voice.extra.firstAudioMs/1000 -->0.33<!-- /bench --> s after it has your question.</td>
</tr>
<tr>
<td><a href="#models">Models</a><br>Any GGUF, by its Hugging Face name. Downloads resume, and every file is verified.</td>
<td><a href="#search">Search</a><br><!-- bench:embed-npu.extra.itemsPerSecond -->102<!-- /bench --> embeddings or <!-- bench:rerank-npu.extra.itemsPerSecond -->239<!-- /bench --> reranks a second on the NPU.</td>
<td><a href="#documents">Documents</a><br>Answers from your own files, searched on the phone.</td>
</tr>
<tr>
<td><a href="#speed">Speed</a><br>NPU, GPU or CPU, the first that works. Drafting: <!-- bench:edit-off.predictedTps -->17.4<!-- /bench --> to <!-- bench:edit-ngram-mtp.predictedTps -->156<!-- /bench --> tokens a second.</td>
<td><a href="#server">Server</a><br>llama-server's HTTP API for other devices on your Wi-Fi.</td>
<td><a href="#testing">Testing</a><br>Test your chat code on the JVM, with no phone and no model.</td>
</tr>
</table>

## Demo app

A real app on Google Play, built on nothing but the SDK's public API. Six things to try in it.

<p align="center">
  <b>6</b> suggested models · <b>4</b> thinking levels · <b>3</b> processors · <b>9</b> languages · <b>0</b> accounts
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.suhel.llamabro.demo"><img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" height="60" align="middle" alt="Get it on Google Play"></a>
  <a href="https://github.com/whyisitworking/llama-bro/releases/latest/download/llama-bro-demo.apk"><img src="https://img.shields.io/badge/Download-the%20demo%20APK-F7883F?style=for-the-badge&logo=android&logoColor=white" height="40" align="middle" alt="Download the demo APK"></a>
</p>

<table>
<tr>
<td width="180" valign="top"><img src="assets/readme/demo-chat.webp" width="160" alt="The demo app's chat with Gemma 3 4B: the question &quot;How do I reverse a list in Kotlin?&quot; answered with numbered methods and a Kotlin code block, under the glass message bar"></td>
<td>
<b>Turn on airplane mode. It still answers.</b><br>
Everything runs on the phone, so there is nothing to sign in to and nothing to pay per message.
<ul>
<li>No account, no analytics, no ads</li>
<li>Chats, voice, pictures and documents stay on the phone, out of cloud backups too</li>
<li>Online only when you ask: to fetch a model, serve other devices on your Wi-Fi, or send a report</li>
</ul>
Built with <code>llamabro</code>: the engine runs inside the app's process.
</td>
</tr>
<tr>
<td width="180" valign="top"><img src="assets/readme/demo-voice.webp" width="160" alt="The demo app's voice mode with LFM3 Omni 2B, listening: the glowing llama, &quot;Listening&quot;, and the microphone button"></td>
<td>
<b>Talk to it. Talk over it.</b><br>
A spoken conversation with a model on the phone, with no button to hold.
<ul>
<li>Hands-free: a pause sends what you said</li>
<li>Speak over a reply and it stops to listen</li>
<li>Captions as it speaks, and every turn kept in the chat to play again</li>
</ul>
Built with <code>model.voiceSession</code>.
</td>
</tr>
<tr>
<td width="180" valign="top"><picture><source media="(prefers-color-scheme: dark)" srcset="demo/app/src/test/snapshots/Library-Searching-dark.png"><img src="demo/app/src/test/snapshots/Library-Searching-light.png" width="160" alt="A render of the demo app's Library screen while searching your documents"></picture></td>
<td>
<b>Ask your own documents.</b><br>
The papers you wouldn't paste into a website: a contract, a CV, a handbook.
<ul>
<li>Attach a PDF, text or Markdown file to a chat</li>
<li>Or keep a library the model searches as it answers</li>
<li>Every answer shows the passages it used</li>
</ul>
Built with <code>llamabro-rag</code>.
</td>
</tr>
<tr>
<td width="180" valign="top"><picture><source media="(prefers-color-scheme: dark)" srcset="demo/app/src/test/snapshots/Docked-Tall-dark.png"><img src="demo/app/src/test/snapshots/Docked-Tall-light.png" width="160" alt="A render of the demo app's docked view while serving: tokens a second in large type, the server's address, active requests and the last request"></picture></td>
<td>
<b>Your phone, serving your laptop.</b><br>
One switch turns the phone into a model server for the machines on your Wi-Fi.
<ul>
<li>llama-server's API: curl, the OpenAI Python client and Claude Code work unchanged</li>
<li>Pair from the laptop's browser; the phone approves</li>
<li>A docked view for a phone on its charger: live speed and heat</li>
</ul>
Built with <code>llamabro-server</code>.
</td>
</tr>
<tr>
<td width="180" valign="top"><picture><source media="(prefers-color-scheme: dark)" srcset="demo/app/src/test/snapshots/Settings-Processor-dark.png"><img src="demo/app/src/test/snapshots/Settings-Processor-light.png" width="160" alt="A render of the demo app's Settings page for the processor: automatic, NPU, GPU or CPU"></picture></td>
<td>
<b>Pick the chip.</b><br>
The app runs a model on the phone's NPU, GPU or CPU, as you choose.
<ul>
<li>Automatic, NPU, GPU or CPU</li>
<li>It says where the model really runs, and why</li>
<li>Qwen3.5 4B reads a prompt at <!-- bench:qwen-npu.promptTps -->1,701<!-- /bench --> tokens a second on the NPU, against <!-- bench:qwen-cpu.promptTps -->47.4<!-- /bench --> on the CPU</li>
</ul>
Built with <code>DevicePolicy</code> and <code>loadReport</code>.
</td>
</tr>
<tr>
<td width="180" valign="top"><picture><source media="(prefers-color-scheme: dark)" srcset="demo/app/src/test/snapshots/Models-Pick-dark.png"><img src="demo/app/src/test/snapshots/Models-Pick-light.png" width="160" alt="A render of the demo app's Models page, suggesting models by what you want them for"></picture></td>
<td>
<b>It knows what your phone can run.</b><br>
No guessing at file names and sizes.
<ul>
<li>Models suggested by what you want them for</li>
<li>Size shown before you download; models too big for your phone are set apart</li>
<li>The chat opens before the download ends, and downloads survive the app closing</li>
</ul>
Built with <code>llamabro-hub</code>.
</td>
</tr>
</table>

**Also:** pictures · voice messages · dictation · edit and regenerate · frosted-glass bars · a sidebar or chat-list layout · light and dark.
The [demo app's guide](demo/README.md) lists all of it.

## What's new

| Version | Date | What you get |
|---|---|---|
| **2.3.0-alpha** | Dec 6 | The demo app in eight more languages, and a way to report a reply from inside it. |
| **2.2.1-alpha** | Dec 5 | llama.cpp b12979: the NPU reads prompts about 70% faster. |
| **2.1.1-alpha**, **2.1.0-alpha** | Nov 26 | The phone as a server, and answers from your own documents. |
| **2.0.0-alpha** | Nov 23 | Rebuilt on llama-server's own engine. On Maven Central. |

Every change is in the [release notes](docs/release-notes.md).

## Installation

On Maven Central. Android 10 or later on arm64-v8a, Kotlin 2.2 or later.

```toml
# gradle/libs.versions.toml
[versions]
llamabro = "2.3.0-alpha"

[libraries]
llamabro-bom        = { module = "io.github.whyisitworking:llamabro-bom", version.ref = "llamabro" }
llamabro-core       = { module = "io.github.whyisitworking:llamabro" }
llamabro-hexagon    = { module = "io.github.whyisitworking:llamabro-hexagon" }
llamabro-opencl     = { module = "io.github.whyisitworking:llamabro-opencl" }
llamabro-hub        = { module = "io.github.whyisitworking:llamabro-hub" }
llamabro-hubWork    = { module = "io.github.whyisitworking:llamabro-hub-work" }
llamabro-server     = { module = "io.github.whyisitworking:llamabro-server" }
llamabro-rag        = { module = "io.github.whyisitworking:llamabro-rag" }
llamabro-typed      = { module = "io.github.whyisitworking:llamabro-typed" }
llamabro-typedKsp   = { module = "io.github.whyisitworking:llamabro-typed-ksp" }
llamabro-testing    = { module = "io.github.whyisitworking:llamabro-testing" }
llamabro-hubTesting = { module = "io.github.whyisitworking:llamabro-hub-testing" }
```

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(platform(libs.llamabro.bom))
    implementation(libs.llamabro.core)   // the engine: enough to chat
    implementation(libs.llamabro.hub)    // models by their Hugging Face name
}
```

<details>
<summary>Without a version catalog</summary>

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(platform("io.github.whyisitworking:llamabro-bom:2.3.0-alpha"))
    implementation("io.github.whyisitworking:llamabro")       // the engine: enough to chat
    implementation("io.github.whyisitworking:llamabro-hub")   // models by their Hugging Face name
}
```

Or give every module the same version and leave out the BOM:
`implementation("io.github.whyisitworking:llamabro:2.3.0-alpha")`.

</details>

<details>
<summary>Annotated toolboxes with KSP</summary>

`ksp` is a configuration of its own, so the BOM on `implementation` doesn't reach it. Apply the KSP and
`org.jetbrains.kotlin.plugin.serialization` plugins, then:

```kotlin
ksp(platform(libs.llamabro.bom))
ksp(libs.llamabro.typedKsp)
```

</details>

Add the rest as you need it. Size is each module's own release AAR, in MB; it doesn't count the libraries a module
brings in ([F230](docs/research/findings.md#f230)).

| Dependency | Add it when | Size (MB) | As |
|---|---|--:|---|
| `llamabro-bom` | Always. It keeps every module on one version. | | `platform` |
| `llamabro` | Always. The engine, and every feature not listed below. | <!-- size:llamabro -->9.8<!-- /size --> | `implementation` |
| `llamabro-hexagon` | Your users have Snapdragon phones. Runs models on the NPU. | <!-- size:llamabro-hexagon -->5.8<!-- /size --> | `implementation` |
| `llamabro-opencl` | Your users have Snapdragon phones. Runs models on the Adreno GPU. | <!-- size:llamabro-opencl -->1.1<!-- /size --> | `implementation` |
| `llamabro-hub` | You download or search models on Hugging Face. | <!-- size:llamabro-hub -->0.41<!-- /size --> | `implementation` |
| `llamabro-hub-work` | Downloads must outlive your app's process. Brings WorkManager. | <!-- size:llamabro-hub-work -->0.04<!-- /size --> | `implementation` |
| `llamabro-typed` | You want replies or tools typed by your classes. | <!-- size:llamabro-typed -->0.05<!-- /size --> | `implementation` |
| `llamabro-typed-ksp` | You declare tools with annotations. | | `ksp` |
| `llamabro-rag` | The model answers from your documents. | <!-- size:llamabro-rag -->0.23<!-- /size --> | `implementation` |
| `llamabro-server` | Other devices call the model over HTTP. Brings Ktor. | <!-- size:llamabro-server -->0.26<!-- /size --> | `implementation` |
| `llamabro-testing`, `llamabro-hub-testing` | You unit-test code that uses the SDK. | | `testImplementation` |

### Supported hardware

| Phone | Chip | NPU | GPU | CPU |
|---|---|:-:|:-:|:-:|
| OnePlus 13 | Snapdragon 8 Elite (Hexagon v79, Adreno 830) | Tested | Tested | Tested |
| Other Snapdragon phones | Hexagon v73, v75, v81, v85 | Ships, not yet tested | Ships, not yet tested | Yes |
| Any other arm64 phone | | | | Yes |

On a chip that hasn't been tested, a backend that gives wrong output isn't caught by the fallback, so test your target
phones or pin them to the CPU ([Faster chips](sdk/README.md#faster-chips)). A report from your phone is the most useful
issue you can open.

## Usage

Load a model once; every feature after that is a call on it.

### Quick start

1. Load a model by its Hugging Face name. It downloads once, then loads offline.

```kotlin
val llama = LlamaBro.create(context)
val hub = LlamaBroHub.create(context)
val model = llama.loadModel(hub.model("unsloth/Qwen3.5-4B-GGUF:Q4_K_M"))
```

2. Chat.

```kotlin
val chat = model.conversation()
chat.send("Explain Kotlin coroutines in one paragraph.").collect()   // streams into chat.reply
```

<a id="chat"></a>
### Chat `llamabro`

Wait for a whole reply, make a new one, or save the chat and carry on later.

```kotlin
val answer = chat.ask("Now show me one.").valueOrNull()   // waits for the whole reply
chat.regenerate().collect()                                // a new reply in place of the last one
val saved = chat.toJson()                                  // store it anywhere
```

More: [a chat screen in five minutes](sdk/README.md#five-minutes-a-chat-screen) ·
[every conversation call](sdk/README.md#what-each-call-does)

<a id="tools"></a>
### Tools `llamabro-typed`

The model calls your functions and carries on with the result.

```kotlin
val assistant = model.conversation {
    tool<NoteQuery, List<Note>>("search_notes", "Searches the user's notes") { search(it.text) }
    tool<Reminder, Unit>("add_reminder", "Adds a reminder", requiresApproval = true) { remind(it) }
}
```

More: [approval](sdk/README.md#typed-output-and-tools) · [annotated toolboxes](sdk/README.md#annotated-toolboxes)

<a id="typed-output"></a>
### Typed output `llamabro-typed`

A reply shaped by your data class.

```kotlin
@Serializable data class Event(val title: String, val day: String, val time: String?)

val event = model.generate<Event>("Dinner with Priya at Olive, Friday 8pm").valueOrNull()
```

More: [how the grammar holds the reply to the schema](sdk/README.md#typed-output-and-tools)

<a id="images"></a>
### Images `llamabro`

Send a photo with the question.

```kotlin
chat.ask("What's the total on this receipt?", Content.Image(photoBytes))
```

More: [pictures and speech](sdk/README.md#pictures-and-speech)

<a id="transcription"></a>
### Transcription `llamabro`

Speech to text, from a recording or as it's spoken.

```kotlin
val text = model.transcribe(MediaSource.file(recording.path)).text
```

More: [live transcription](sdk/README.md#live-transcription) ·
[voice notes in a chat](sdk/README.md#pictures-and-speech)

<a id="voice"></a>
### Voice `llamabro`

Speak to the model and hear it answer.

```kotlin
val voice = model.voiceSession {
    voice = "female"; language = "en"; instructions = "Answer briefly."
}
voice.append(pcm, 0, read)   // while the mic button is held
voice.commit()               // on release: the reply plays as it's spoken, with captions
```

More: [a spoken conversation](sdk/README.md#a-spoken-conversation) · [text to speech](sdk/README.md#speech)

<a id="models"></a>
### Models `llamabro-hub` `llamabro-hub-work`

Search Hugging Face, check a model fits in memory, download in the background.

```kotlin
val page = hub.search("qwen")
val fit = llama.estimateFit(hub.model("unsloth/Qwen3.5-4B-GGUF:Q4_K_M"))   // reads only the headers
WorkManager.getInstance(context).enqueueDownload(HfModel("unsloth/Qwen3.5-4B-GGUF:Q4_K_M"))
```

More: [loading a file](sdk/README.md#loading) · [Hugging Face](sdk/README.md#downloading-from-hugging-face) ·
[background downloads](sdk/README.md#background-downloads)

<a id="search"></a>
### Search `llamabro`

Turn text into vectors, or rank passages against a question.

```kotlin
val embedder = llama.loadModel(ModelSource.file(bgePath)) { task = ModelTask.Embedding() }
val vectors = embedder.embed(paragraphs)   // one vector per paragraph
```

More: [embeddings and rerank](sdk/README.md#embeddings-and-rerank)

<a id="documents"></a>
### Documents `llamabro-rag`

The model searches your files when it needs them.

```kotlin
val library = Library.open(FileSystem.SYSTEM, dir, embedder, EmbeddingFormat.of(embedder.info))
library.add(Document(id = "handbook", title = "Handbook", text = text)).collect { progress -> }
val librarian = model.conversation { tool(library.searchTool()) }
```

More: [your own documents](sdk/README.md#your-own-documents)

<a id="speed"></a>
### Speed `llamabro-hexagon` `llamabro-opencl`

The fastest chip that works is picked for you, and drafting (speculative decoding) speeds up replies, most of all
those that copy their input, such as code edits.

```kotlin
model.loadReport.device   // Npu: it tried the NPU, then the GPU, then the CPU
llama.loadModel(source) { speculative = Speculative.Ngram(then = Speculative.Mtp(draftMax = 4)) }
```

More: [choosing the chip](sdk/README.md#faster-chips) · [context size](sdk/README.md#context-size)

<a id="server"></a>
### Server `llamabro-server`

Other devices on the Wi-Fi talk to the model on the phone.

```kotlin
val server = LlamaBroServer(ServerConfig { host = "0.0.0.0"; apiKey = key }, models)
server.start()   // llama-server's HTTP API
```

More: [serving on Wi-Fi](sdk/README.md#serving-on-wi-fi)

<a id="testing"></a>
### Testing `llamabro-testing`

Your view model against a scripted engine, in a JVM test.

```kotlin
val fake = FakeLlamaBro { reply { content("Hello!") } }
val viewModel = ChatViewModel(fake.llamaBro)
```

More: [testing your app](sdk/README.md#testing-your-app)

Every other llama-server route is one call, `model.rawRequest`: see
[without a conversation](sdk/README.md#without-a-conversation).

## Performance

Qwen3.5 4B on a <!-- bench:meta.phone -->OnePlus 13<!-- /bench -->, in tokens a second.

<p align="center">
  <picture>
    <source media="(max-width: 600px) and (prefers-color-scheme: dark)" srcset="assets/readme/tiles-narrow-dark.svg">
    <source media="(max-width: 600px)" srcset="assets/readme/tiles-narrow-light.svg">
    <source media="(prefers-color-scheme: dark)" srcset="assets/readme/tiles-dark.svg">
    <img src="assets/readme/tiles-light.svg" width="100%" alt="Qwen3.5 4B on the phone: reading a prompt and writing a reply on the NPU, GPU and CPU, and a code edit written with and without drafting">
  </picture>
</p>

| Test bench | |
|---|---|
| Phone | <!-- bench:meta.phone -->OnePlus 13<!-- /bench -->, <!-- bench:meta.soc -->Snapdragon 8 Elite<!-- /bench --> |
| Chips | Hexagon v79 NPU, Adreno 830 GPU |
| System | Android <!-- bench:meta.android -->17<!-- /bench --> |
| Engine | llama.cpp <!-- bench:meta.llamaCppBuild -->b12979<!-- /bench -->, Llama Bro at commit <!-- bench:meta.sdkCommit -->20345348<!-- /bench --> |
| Model | Qwen3.5 4B, Q4_K_M |
| Reading and writing | About 2,000 tokens in, up to 128 out; median of three rounds |
| Drafting | A code edit written with speculative decoding, up to 256 tokens out; one run with it, one without |
| Settings | Context 8,192, greedy sampling, thinking off, no prompt cache |
| Phone's state | Thermal status 1 or lower, on Android's own scale |
| Date | <!-- bench:meta.date -->2026-12-04<!-- /bench --> |

Six models from 230M to 4B parameters, search, waiting times and the method are in [BENCHMARKS.md](BENCHMARKS.md).

## Compared

Three other projects for running a model in an Android app, as their own pages described them in December 2026.

| | Llama Bro | LiteRT-LM | GenieX | Llamatik |
|---|---|---|---|---|
| Models it loads | Any GGUF | `.litertlm` files ([repo](https://github.com/google-ai-edge/LiteRT-LM)) | Almost any GGUF, and AI Hub models compiled per chip ([home](https://geniex.aihub.qualcomm.com/)) | GGUF ([repo](https://github.com/llamatik/Llamatik)) |
| Chips on Android | CPU on arm64, Adreno GPU, Hexagon NPU | CPU, GPU and NPU; NPU chips not stated ([overview](https://developers.google.com/edge/litert-lm/overview)) | Snapdragon only: Hexagon NPU, Adreno GPU, CPU ([repo](https://github.com/qualcomm/GenieX)) | CPU, Vulkan as a build option; NPU not stated ([repo](https://github.com/llamatik/Llamatik)) |
| Beyond chat | Tools, typed output, images, transcription, voice, embeddings and rerank, documents, a server | Tools, images, audio in, embeddings ([overview](https://developers.google.com/edge/litert-lm/overview)) | Images; tool definitions in the chat template; audio input documented for its CLI, server and Python SDK, an audio field in the Android API; embeddings not stated ([API reference](https://geniex.aihub.qualcomm.com/en/run/android/api-reference.md), [audio tutorial](https://geniex.aihub.qualcomm.com/en/tutorials/audio-input)) | Tools, JSON by schema, images, image generation, speech to text, embeddings, RAG, shares its models with other Llamatik devices ([repo](https://github.com/llamatik/Llamatik)) |
| Platforms | Android | Android, iOS, web, desktop, IoT ([overview](https://developers.google.com/edge/litert-lm/overview)) | Android, Windows ARM64, Linux ARM64 ([home](https://geniex.aihub.qualcomm.com/)) | Android, iOS, desktop, WASM ([repo](https://github.com/llamatik/Llamatik)) |
| Phones named as tested | One | Benchmark figures on five Android phones and two iPhones, not a compatibility list ([overview](https://developers.google.com/edge/litert-lm/overview)) | not stated | not stated |
| Status and licence | Alpha, Apache-2.0 | Kotlin API marked stable, Apache-2.0 ([overview](https://developers.google.com/edge/litert-lm/overview)) | Developer preview, BSD 3-Clause ([home](https://geniex.aihub.qualcomm.com/)) | Says it is used in production apps, MIT ([repo](https://github.com/llamatik/Llamatik)) |

The table counts what runs in an Android app. LiteRT-LM also lists an OpenAI-compatible server in its command-line tool
([CLI](https://developers.google.com/edge/litert-lm/cli)), and GenieX an OpenAI-compatible local server for Windows on
ARM64 ([repository](https://github.com/qualcomm/GenieX)); neither is counted. "Not stated" means the project's pages do
not say it, not that the project lacks it. None of the three was run here.

## Built on llama.cpp

The speed is llama.cpp's. Llama Bro's work is getting it into an app, and fixing what broke on the way.

| What broke | What Llama Bro did | Finding |
|---|---|---|
| The NPU backend ran from a shell, not from an app. | Ships its NPU programs in an AAR and loads them in a normal release build: no root, no special signing. | [F36](docs/research/findings.md#f36), [F62](docs/research/findings.md#f62) |
| With multi-token prediction on, the NPU fell back to a slow kernel. | A one-line condition keeps the fast one: +67% prompt speed. | [F163](docs/research/findings.md#f163) |
| The GPU answered "8888888…" to every question. | Six rounds of bisecting found one OpenCL kernel, now turned off. | [F75](docs/research/findings.md#f75) |
| Speech hopped between NPU and CPU for every audio frame. | Part of the graph rewritten: 30 ms to 16 ms a frame, faster than real time. | [F156](docs/research/findings.md#f156) |
| About 1 voice reply in 60 kept talking after it had finished. | A check tuned on 600 replies ends those and leaves clean ones alone. | [F167](docs/research/findings.md#f167) |
| llama.cpp saw all of a phone's RAM as free. | The context is sized against the memory Android really has. | [F33](docs/research/findings.md#f33), [D33](docs/decisions.md#d33) |

Every change to llama.cpp is a patch with its own measurement, listed in
[`sdk/native/patches`](sdk/native/patches/README.md). The design is in the [architecture](docs/architecture.md), and
every choice and measurement behind it is in the [decisions](docs/decisions.md) and
[findings](docs/research/findings.md).

## Status

Alpha: it works and is measured, and the API still changes between releases.

**Use it when** you want any GGUF model and llama-server's features behind a Kotlin API. **Look elsewhere for now** if
you need:

- iOS or Flutter. Kotlin Multiplatform is on the roadmap, later.
- Phones that aren't arm64.
- An NPU or GPU proven on your users' phones. One phone is tested so far.
- An API that won't change.

**Known issues**

- Llama 3.2 3B repeats a tool call until the turn limit, as it does on upstream ([F27](docs/research/findings.md#f27)).
- Drafting (speculative decoding) is never used on the GPU: it aborts the OpenCL backend
  ([F80](docs/research/findings.md#f80)).
- Vulkan isn't built: on the Adreno 830 it is slower than the CPU ([F174](docs/research/findings.md#f174)).

**Next**

- Now: more phones, starting with other Snapdragon generations, and the SDK's llama.cpp fixes sent upstream.
- Later: Kotlin Multiplatform, then iOS and Flutter. More in [ROADMAP.md](ROADMAP.md).

## FAQ

**Which models work?** Any GGUF that llama.cpp <!-- bench:meta.llamaCppBuild -->b12979<!-- /bench --> loads. See
[Models](#models).

**Is it ready for production?** It's an alpha, tested on one phone. See [Status](#status).

**Does it need the internet?** Only to download a model. See [Models](#models).

## Story

<p align="center">
  <picture>
    <source media="(max-width: 600px) and (prefers-color-scheme: dark)" srcset="assets/readme/story-narrow-dark.svg">
    <source media="(max-width: 600px)" srcset="assets/readme/story-narrow-light.svg">
    <source media="(prefers-color-scheme: dark)" srcset="assets/readme/story-dark.svg">
    <img src="assets/readme/story-light.svg" width="100%" alt="A timeline of six dates: the first reply, version 1.2.3, stalled, an interview, rebuilt, and 2.0.0-alpha">
  </picture>
</p>

I build Android apps for a living. In early 2026 I was running open models on my Mac and wanted them on my phone, inside
an app, not a terminal. The first version took two weeks and seventeen releases, then stalled when I started a new job.
Months later an interviewer lit up when I showed it to them, so I came back and rebuilt it: llama-server's own engine,
inside the app, on the phone's NPU.

The whole timeline is in [STORY.md](STORY.md).

## Documentation

- [SDK guide](sdk/README.md): the API, task by task.
- [Architecture](docs/architecture.md): how the engine, the backends and the memory fit work.
- [Decisions](docs/decisions.md) and [findings](docs/research/findings.md): every choice, and the measurement behind it.
- [Testing](docs/testing.md): what each check proves. [`research/`](research/README.md) holds the experiments.
- [Release notes](docs/release-notes.md) and [benchmarks](BENCHMARKS.md).

## Contributing

Open the repository root in Android Studio and run `:demo:app`. It needs the Android SDK, NDK 29, CMake 4.1.2 and the
llama.cpp submodule (`git submodule update --init sdk/native/third_party/llama.cpp`).

```bash
sdk/scripts/check.sh            # the SDK on the host; must print ALL PASS
sdk/scripts/check.sh --device   # plus tests on an attached phone
demo/scripts/check.sh           # the demo app
```

[CONTRIBUTING.md](CONTRIBUTING.md) has the setup and the workflow for a change.

## License

Apache License 2.0; see [LICENSE](LICENSE) and [NOTICE](NOTICE). Built on
[llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT) by Georgi Gerganov and its contributors. The demo bundles
Figtree and Source Serif 4 under the SIL Open Font License.
Google Play and the Google Play logo are trademarks of Google LLC.
