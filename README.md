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
  <a href="docs/decisions.md#d297"><img src="https://img.shields.io/badge/llama.cpp-b13729-7B44F6" alt="llama.cpp build b13729"></a>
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
    <img src="assets/readme/stats-light.svg" width="100%" alt="Four measured numbers: how fast the NPU reads a prompt, how fast it writes a reply, how soon a spoken reply starts, and how many test cases answer exactly as upstream's llama-server, with the phone they were measured on">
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

Twelve capabilities behind one Kotlin API, all in-process.

<table>
<tr>
<td width="50%"><a href="#chat">Chat</a><br>Streaming replies, thinking, regeneration and saved conversations.</td>
<td width="50%"><a href="#tools">Tools</a><br>Kotlin functions the model can call, with optional approval.</td>
</tr>
<tr>
<td><a href="#typed-output">Typed output</a><br>Replies constrained by grammar to your data class.</td>
<td><a href="#images">Images</a><br>Image input for vision models.</td>
</tr>
<tr>
<td><a href="#transcription">Transcription</a><br>Speech to text, from a file or live.</td>
<td><a href="#voice">Voice</a><br>Spoken conversation, with first audio in <!-- bench:voice.extra.firstAudioMs/1000 -->0.33<!-- /bench --> s.</td>
</tr>
<tr>
<td><a href="#models">Models</a><br>Any GGUF by Hugging Face name, with resumable, verified downloads.</td>
<td><a href="#search">Search</a><br><!-- bench:embed-npu.extra.itemsPerSecond -->102<!-- /bench --> embeddings or <!-- bench:rerank-npu.extra.itemsPerSecond -->239<!-- /bench --> reranks a second on the NPU.</td>
</tr>
<tr>
<td><a href="#documents">Documents</a><br>Retrieval over local documents, with hybrid search.</td>
<td><a href="#speed">Speed</a><br>NPU, GPU or CPU with fallback. Drafting: a code edit, <!-- bench:edit-off.predictedTps -->17.4<!-- /bench --> to <!-- bench:edit-ngram-mtp.predictedTps -->156<!-- /bench --> t/s.</td>
</tr>
<tr>
<td><a href="#server">Server</a><br>llama-server's HTTP API, served over Wi-Fi.</td>
<td><a href="#testing">Testing</a><br>A scripted engine for JVM unit tests.</td>
</tr>
</table>

## Demo app

A chat app on Google Play, built on the SDK's public API alone.

<p align="center">
  <b>6</b> suggested models · <b>4</b> thinking levels · <b>3</b> chips · <b>9</b> languages · <b>0</b> accounts
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.suhel.llamabro.demo"><img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" height="60" align="middle" alt="Get it on Google Play"></a>
  <a href="https://github.com/whyisitworking/llama-bro/releases/latest/download/llama-bro-demo.apk"><img src="https://img.shields.io/badge/Download-the%20demo%20APK-F7883F?style=for-the-badge&logo=android&logoColor=white" height="40" align="middle" alt="Download the demo APK"></a>
</p>

<table>
<tr>
<td align="center" width="33%"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/readme/demo-documents.webp"><img src="assets/readme/demo-documents-light.webp" width="100%" alt="The demo app answering a question from an imported document, with the passages it used listed under the reply"></picture><br><sub>Answers from your documents</sub></td>
<td align="center" width="33%"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/readme/demo-photo.webp"><img src="assets/readme/demo-photo-light.webp" width="100%" alt="The demo app reading a photo of a café menu and naming its cheapest item"></picture><br><sub>Reads a photo, offline</sub></td>
<td align="center" width="33%"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/readme/demo-thinking.webp"><img src="assets/readme/demo-thinking-light.webp" width="100%" alt="The demo app showing a model's thinking above its answer"></picture><br><sub>Thinking you can read</sub></td>
</tr>
<tr>
<td align="center" width="33%"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/readme/demo-voice.webp"><img src="assets/readme/demo-voice-light.webp" width="100%" alt="The demo app's voice mode, listening: the llama logo and the microphone button"></picture><br><sub>Hands-free voice with interruption</sub></td>
<td align="center" width="33%"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/readme/demo-npu.webp"><img src="assets/readme/demo-npu-light.webp" width="100%" alt="The demo app's reply details: the model, that it ran on the NPU, and its speed"></picture><br><sub>Runs on the NPU</sub></td>
<td align="center" width="33%"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/readme/demo-server.webp"><img src="assets/readme/demo-server-light.webp" width="100%" alt="The demo app serving a model: the address, the key, the server's status and ways to connect"></picture><br><sub>llama-server API over Wi-Fi</sub></td>
</tr>
</table>

Full feature list: [demo app guide](demo/README.md) · [privacy policy](PRIVACY.md).

## What's new

| Version | Date | What you get |
|---|---|---|
| **2.5.0-alpha** | Dec 18 | llama.cpp b13458; prompts read faster on the GPU; DFlash fits a larger context. |
| **2.4.0-alpha** | Dec 11 | llama.cpp b13151; chats compact before the context fills; a breakdown of what fills it. |
| **2.3.0-alpha** | Dec 6 | Demo app in eight more languages; in-app reply reports. |
| **2.2.1-alpha** | Dec 5 | llama.cpp b12979; the NPU reads prompts about 70% faster. |

Full history: [release notes](docs/release-notes.md).

## Installation

Maven Central. Requires Android 10+ on arm64-v8a and Kotlin 2.2+.

```toml
# gradle/libs.versions.toml
[versions]
llamabro = "2.5.0-alpha"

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
    implementation(libs.llamabro.core)   // engine
    implementation(libs.llamabro.hub)    // Hugging Face downloads
}
```

<details>
<summary>Without a version catalog</summary>

```kotlin
// app/build.gradle.kts
dependencies {
    implementation(platform("io.github.whyisitworking:llamabro-bom:2.5.0-alpha"))
    implementation("io.github.whyisitworking:llamabro")       // engine
    implementation("io.github.whyisitworking:llamabro-hub")   // Hugging Face downloads
}
```

Or omit the BOM and give every module the same version:
`implementation("io.github.whyisitworking:llamabro:2.5.0-alpha")`.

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

Modules. Size is each module's release AAR in MB, excluding transitive dependencies
([F230](docs/research/findings.md#f230)).

| Dependency | Purpose | Size (MB) | As |
|---|---|--:|---|
| `llamabro-bom` | Aligns module versions. | | `platform` |
| `llamabro` | Engine: chat, tools, media, voice, embeddings. Required. | <!-- size:llamabro -->10.4<!-- /size --> | `implementation` |
| `llamabro-hexagon` | Snapdragon Hexagon NPU backend. | <!-- size:llamabro-hexagon -->6.3<!-- /size --> | `implementation` |
| `llamabro-opencl` | Adreno GPU backend (OpenCL). | <!-- size:llamabro-opencl -->1.3<!-- /size --> | `implementation` |
| `llamabro-hub` | Hugging Face search and downloads. | <!-- size:llamabro-hub -->0.41<!-- /size --> | `implementation` |
| `llamabro-hub-work` | Background downloads, through WorkManager. | <!-- size:llamabro-hub-work -->0.04<!-- /size --> | `implementation` |
| `llamabro-typed` | Typed output and typed tools. | <!-- size:llamabro-typed -->0.05<!-- /size --> | `implementation` |
| `llamabro-typed-ksp` | Annotation-declared tools. | | `ksp` |
| `llamabro-rag` | Document indexing and retrieval. | <!-- size:llamabro-rag -->0.23<!-- /size --> | `implementation` |
| `llamabro-server` | llama-server's HTTP API, through Ktor. | <!-- size:llamabro-server -->0.26<!-- /size --> | `implementation` |
| `llamabro-testing`, `llamabro-hub-testing` | Fakes for unit tests. | | `testImplementation` |

### Supported hardware

| Phone | Chipset | NPU | GPU | CPU |
|---|---|:-:|:-:|:-:|
| OnePlus 13 | Snapdragon 8 Elite (Hexagon v79, Adreno 830) | Tested | Tested | Tested |
| Other Snapdragon phones | Hexagon v73, v75, v81, v85 | Ships, not yet tested | Ships, not yet tested | Yes |
| Any other arm64 phone | | | | Yes |

On untested chips the fallback does not catch a backend that returns wrong output: test target devices or pin them to
the CPU ([Faster chips](sdk/README.md#faster-chips)). Device reports are welcome as issues.

## Usage

Load a model once; each feature is a call on it.

### Quick start

1. Load a model by Hugging Face name. It downloads once and loads offline afterwards.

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

Await a full reply, regenerate it, or serialise the conversation.

```kotlin
val answer = chat.ask("Now show me one.").valueOrNull()
chat.regenerate().collect()   // replaces the last reply
val saved = chat.toJson()
```

More: [a chat screen in five minutes](sdk/README.md#five-minutes-a-chat-screen) ·
[every conversation call](sdk/README.md#what-each-call-does)

<a id="tools"></a>
### Tools `llamabro-typed`

Functions the model calls, with results fed back automatically.

```kotlin
val assistant = model.conversation {
    tool<NoteQuery, List<Note>>("search_notes", "Searches the user's notes") { search(it.text) }
    tool<Reminder, Unit>("add_reminder", "Adds a reminder", requiresApproval = true) { remind(it) }
}
```

More: [approval](sdk/README.md#typed-output-and-tools) · [annotated toolboxes](sdk/README.md#annotated-toolboxes)

<a id="typed-output"></a>
### Typed output `llamabro-typed`

A reply deserialised into your data class.

```kotlin
@Serializable data class Event(val title: String, val day: String, val time: String?)

val event = model.generate<Event>("Dinner with Priya at Olive, Friday 8pm").valueOrNull()
```

More: [how the grammar holds the reply to the schema](sdk/README.md#typed-output-and-tools)

<a id="images"></a>
### Images `llamabro`

Attach an image to a prompt.

```kotlin
chat.ask("What's the total on this receipt?", Content.Image(photoBytes))
```

More: [pictures and speech](sdk/README.md#pictures-and-speech)

<a id="transcription"></a>
### Transcription `llamabro`

Speech to text, from a file or a live stream.

```kotlin
val text = model.transcribe(MediaSource.file(recording.path)).text
```

More: [live transcription](sdk/README.md#live-transcription) ·
[voice notes in a chat](sdk/README.md#pictures-and-speech)

<a id="voice"></a>
### Voice `llamabro`

Speech in and speech out, in one session.

```kotlin
val voice = model.voiceSession {
    voice = "female"; language = "en"; instructions = "Answer briefly."
}
voice.append(pcm, 0, read)   // audio in
voice.commit()               // end of turn: reply audio and captions stream back
```

More: [a spoken conversation](sdk/README.md#a-spoken-conversation) · [text to speech](sdk/README.md#speech)

<a id="models"></a>
### Models `llamabro-hub` `llamabro-hub-work`

Search, memory-fit estimate and background download.

```kotlin
val page = hub.search("qwen")
val fit = llama.estimateFit(hub.model("unsloth/Qwen3.5-4B-GGUF:Q4_K_M"))   // reads only the headers
WorkManager.getInstance(context).enqueueDownload(HfModel("unsloth/Qwen3.5-4B-GGUF:Q4_K_M"))
```

More: [loading a file](sdk/README.md#loading) · [Hugging Face](sdk/README.md#downloading-from-hugging-face) ·
[background downloads](sdk/README.md#background-downloads)

<a id="search"></a>
### Search `llamabro`

Embeddings and passage reranking.

```kotlin
val embedder = llama.loadModel(ModelSource.file(bgePath)) { task = ModelTask.Embedding() }
val vectors = embedder.embed(paragraphs)   // one vector per paragraph
```

More: [embeddings and rerank](sdk/README.md#embeddings-and-rerank)

<a id="documents"></a>
### Documents `llamabro-rag`

A document library, exposed to the model as a search tool.

```kotlin
val library = Library.open(FileSystem.SYSTEM, dir, embedder, EmbeddingFormat.of(embedder.info))
library.add(Document(id = "handbook", title = "Handbook", text = text)).collect { progress -> }
val librarian = model.conversation { tool(library.searchTool()) }
```

More: [your own documents](sdk/README.md#your-own-documents)

<a id="speed"></a>
### Speed `llamabro-hexagon` `llamabro-opencl`

Automatic chip selection, and drafting (speculative decoding), which helps most where a reply copies its input.

```kotlin
model.loadReport.device   // Npu: tried in order NPU, GPU, CPU
llama.loadModel(source) { speculative = Speculative.Ngram(then = Speculative.Mtp(draftMax = 4)) }
```

More: [choosing the chip](sdk/README.md#faster-chips) · [context size](sdk/README.md#context-size)

<a id="server"></a>
### Server `llamabro-server`

llama-server's HTTP API for devices on the same Wi-Fi.

```kotlin
val server = LlamaBroServer(ServerConfig { host = "0.0.0.0"; apiKey = key }, models)
server.start()
```

More: [serving on Wi-Fi](sdk/README.md#serving-on-wi-fi)

<a id="testing"></a>
### Testing `llamabro-testing`

A scripted engine behind the real API, for JVM tests.

```kotlin
val fake = FakeLlamaBro { reply { content("Hello!") } }
val viewModel = ChatViewModel(fake.llamaBro)
```

More: [testing your app](sdk/README.md#testing-your-app)

Other llama-server routes: `model.rawRequest` ([without a conversation](sdk/README.md#without-a-conversation)).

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
| Phone | <!-- bench:meta.phone -->OnePlus 13<!-- /bench -->, <!-- bench:meta.soc -->Snapdragon 8 Elite<!-- /bench -->, <!-- bench:meta.ramGb -->16<!-- /bench --> GB RAM |
| Chips | Hexagon v79 NPU, Adreno 830 GPU |
| System | Android <!-- bench:meta.android -->17<!-- /bench --> |
| Engine | llama.cpp <!-- bench:meta.llamaCppBuild -->b12979<!-- /bench -->, Llama Bro at commit <!-- bench:meta.sdkCommit -->20345348<!-- /bench -->. The SDK now ships b13729 ([D297](docs/decisions.md#d297)), which read Qwen3.5 4B prompts about 8% faster on the NPU than the build before it ([F253](docs/research/findings.md#f253)); its full benchmark run is still to come |
| Model | Qwen3.5 4B, Q4_K_M |
| Reading and writing | About 2,000 tokens in, up to 128 out; median of three rounds, whose [lowest and highest](BENCHMARKS.md#two-models-on-each-chip) are listed |
| Drafting | A code edit, up to 256 tokens out; one run with it, one without |
| Settings | Context 8,192, greedy sampling, thinking off, no prompt cache |
| Phone's state | Thermal status 1 or lower, on Android's own scale, with a cooler on the phone's back |
| Matching upstream | 76 requests answered exactly as llama-server built from the same source answers them, on the NPU ([F163](docs/research/findings.md#f163), [F235](docs/research/findings.md#f235)); what they ask is in [docs/testing.md](docs/testing.md) |
| Date | <!-- bench:meta.date -->2026-12-04<!-- /bench --> |

More models, search, latency and method: [BENCHMARKS.md](BENCHMARKS.md).

## Compared

Three alternatives for on-device inference on Android, per their documentation in December 2026.

| | Llama Bro | LiteRT-LM | GenieX | Llamatik |
|---|---|---|---|---|
| Models it loads | Any GGUF | `.litertlm` files ([repo](https://github.com/google-ai-edge/LiteRT-LM)) | Almost any GGUF, and AI Hub models compiled per chip ([home](https://geniex.aihub.qualcomm.com/)) | GGUF ([repo](https://github.com/llamatik/Llamatik)) |
| Chips on Android | CPU on arm64, Adreno GPU, Hexagon NPU | CPU, GPU and NPU; NPU chips not stated ([overview](https://developers.google.com/edge/litert-lm/overview)) | Snapdragon only: Hexagon NPU, Adreno GPU, CPU ([repo](https://github.com/qualcomm/GenieX)) | CPU, Vulkan as a build option; NPU not stated ([repo](https://github.com/llamatik/Llamatik)) |
| Beyond chat | Tools, typed output, images, transcription, voice, embeddings and rerank, documents, a server | Tools, images, audio in, embeddings ([overview](https://developers.google.com/edge/litert-lm/overview)) | Images; tool definitions in the chat template; audio input documented for its CLI, server and Python SDK, an audio field in the Android API; embeddings not stated ([API reference](https://geniex.aihub.qualcomm.com/en/run/android/api-reference.md), [audio tutorial](https://geniex.aihub.qualcomm.com/en/tutorials/audio-input)) | Tools, JSON by schema, images, image generation, speech to text, embeddings, RAG, shares its models with other Llamatik devices ([repo](https://github.com/llamatik/Llamatik)) |
| Platforms | Android | Android, iOS, web, desktop, IoT ([overview](https://developers.google.com/edge/litert-lm/overview)) | Android, Windows ARM64, Linux ARM64 ([home](https://geniex.aihub.qualcomm.com/)) | Android, iOS, desktop, WASM ([repo](https://github.com/llamatik/Llamatik)) |
| Phones named as tested | One | Benchmark figures on five Android phones and two iPhones, not a compatibility list ([overview](https://developers.google.com/edge/litert-lm/overview)) | not stated | not stated |
| Status and licence | Alpha, Apache-2.0 | Kotlin API marked stable, Apache-2.0 ([overview](https://developers.google.com/edge/litert-lm/overview)) | Developer preview, BSD 3-Clause ([home](https://geniex.aihub.qualcomm.com/)) | Says it is used in production apps, MIT ([repo](https://github.com/llamatik/Llamatik)) |

Scope: what runs in an Android app. Not counted: LiteRT-LM's OpenAI-compatible server in its command-line tool
([CLI](https://developers.google.com/edge/litert-lm/cli)) and GenieX's local server for Windows on ARM64
([repository](https://github.com/qualcomm/GenieX)). "Not stated" means absent from the project's pages, not from the
project. None of the three was run here.

## Built on llama.cpp

The speed is llama.cpp's. Llama Bro adds the app integration and these fixes.

| Problem | Fix | Finding |
|---|---|---|
| The NPU backend ran only from a shell. | NPU libraries packaged in an AAR and loaded in a release build, without root or special signing. | [F36](docs/research/findings.md#f36), [F62](docs/research/findings.md#f62) |
| Multi-token prediction forced a slow NPU kernel. | A one-line condition kept the fast kernel, +67% prompt speed, until llama.cpp's own faster fix replaced it at b12979. | [F163](docs/research/findings.md#f163), [F218](docs/research/findings.md#f218) |
| GPU output was "8888888…" for every prompt. | Bisected to one OpenCL kernel, now disabled. | [F75](docs/research/findings.md#f75) |
| Speech decoding switched between NPU and CPU every frame. | Graph rewritten to stay on the NPU: 30 ms to 16 ms per frame. | [F156](docs/research/findings.md#f156) |
| About 1 in 60 voice replies ran past its end. | End-of-speech check, tuned on 600 replies. | [F167](docs/research/findings.md#f167) |
| llama.cpp treated all device RAM as free. | Context sized against the memory Android reports as available. | [F33](docs/research/findings.md#f33), [D33](docs/decisions.md#d33) |

Each llama.cpp change is a patch with its own measurement ([`sdk/native/patches`](sdk/native/patches/README.md)).
Design: [architecture](docs/architecture.md). Decisions and measurements: [decisions](docs/decisions.md),
[findings](docs/research/findings.md).

## Status

Alpha. Functional and benchmarked; the API may change between releases.

**Fits** apps that need any GGUF model and llama-server's features behind a Kotlin API. **Not yet suited to:**

- iOS or Flutter. Kotlin Multiplatform is planned.
- Non-arm64 devices.
- NPU or GPU support verified across devices. One phone is tested so far.
- A stable API.

**Known issues**

- Llama 3.2 3B repeats a tool call until the turn limit, as it does on upstream ([F27](docs/research/findings.md#f27)).
- Drafting on the GPU writes prose at about half the speed, though DFlash writes JSON faster
  ([F253](docs/research/findings.md#f253)).
- Vulkan is not built: it is slower than the CPU on the Adreno 830 ([F174](docs/research/findings.md#f174)).

**Next**

- Now: more devices, starting with other Snapdragon generations; upstreaming the llama.cpp fixes.
- Later: Kotlin Multiplatform, then iOS and Flutter. More in [ROADMAP.md](ROADMAP.md).

## FAQ

**Which models work?** Any GGUF that llama.cpp b13729 loads. See
[Models](#models).

**Is it ready for production?** Not yet: it is an alpha, tested on one phone. See [Status](#status).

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
Months later an interviewer found it in my portfolio and asked me for the story, so I came back and rebuilt it:
llama-server's own engine, inside the app, on the phone's NPU. I didn't build it alone this time: Claude wrote the code, I called the shots, and
twenty days later it was on Maven Central.

Full timeline: [STORY.md](STORY.md).

## Documentation

- [Docs site](https://whyisitworking.github.io/llama-bro/): the guide, the benchmarks and the record, on one website.
- [SDK guide](sdk/README.md): the API, task by task.
- [Architecture](docs/architecture.md): how the engine, the backends and the memory fit work.
- [Decisions](docs/decisions.md) and [findings](docs/research/findings.md): every choice, and the measurement behind it.
  New here? [Start with eight findings](docs/research/findings.md#start-here).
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

[CONTRIBUTING.md](CONTRIBUTING.md) has the setup and the workflow for a change. Questions and ideas go to
[Discussions](https://github.com/whyisitworking/llama-bro/discussions); bugs and device reports go to
[Issues](https://github.com/whyisitworking/llama-bro/issues).

## License

Apache License 2.0; see [LICENSE](LICENSE) and [NOTICE](NOTICE). Built on
[llama.cpp](https://github.com/ggml-org/llama.cpp) (MIT) by Georgi Gerganov and its contributors. The demo bundles
Figtree and Source Serif 4 under the SIL Open Font License.
Google Play and the Google Play logo are trademarks of Google LLC.
