# Release notes

What changed for apps. Decisions are cited as `D<n>` ([decisions](decisions.md)), measurements as `F<n>`
([findings](research/findings.md)); the [architecture](architecture.md) has the full design and the
[SDK README](../sdk/README.md) the examples.

Each version opens with a sentence or two saying what the release is; it is the first thing on the version's GitHub
release page, which `sdk/scripts/release-page.py` builds from its section here. Llama Chat is llama-server's own web
client in llama.cpp.

## Unreleased

## 2.6.0-alpha

llama.cpp moves to b13876. An NPU that stops answering now fails the request instead of hanging the app, and drafting
runs on the GPU when an app asks for it.

- **An NPU that stops answering no longer hangs the app** (D296, F250). A request that waits 10 seconds for the chip
  fails with the new `LlamaBroException.DeviceStalled`, whose message names the device. The NPU is reset, the model
  stays loaded, and the same request can be sent again. A `when` over every `LlamaBroException` needs a branch for it.
- **llama.cpp b13876** (D300): switching between chats that share a long system prompt or tool list keeps the one you
  leave in the prompt cache, so coming back to it reads less again; EXAONE 4.0 and EXAONE Deep replies have their
  thinking separated from the answer; pictures of different shapes in one message are encoded separately; a
  streamed `/v1/messages` reply (Anthropic's API) opens and closes its content blocks in order. A picture over 64
  megapixels is now refused with `InvalidRequest`: scale it down first.
- **llama.cpp b13729** (D297): with `ToolChoice.None` or `ToolChoice.Function`, llama-server now tells the model so at
  the end of the last user message, so a model asked not to call tools answers in words instead of writing the call as
  text (`prompt_hints: false` in a request turns it off); very long input no longer risks a stack overflow in the
  tokenizer; the OpenCL backend starts on older Android drivers; the Adreno 830 no longer aborts on batched Q6_K.
- **Drafting on the GPU** (D299): `Speculative.Mtp`, `Ngram` and `DFlash` now run there when the app sets them, instead
  of skipping the GPU. With a drafting model, `DevicePolicy.Prefer(DeviceKind.Gpu)` now uses the GPU, and
  `DevicePolicy.Auto` tries it after the NPU, before the CPU. Prose writes at about half the speed there; DFlash writes JSON about 1.2 times as fast (F253).

## 2.5.0-alpha

llama.cpp moves to b13458, which reads prompts faster on the Adreno GPU, and a DFlash draft now leaves room for a
larger context. A new `ModelConfig` option reads control tokens typed in a message as plain text.

- **A draft model's memory** (D293): the estimate counts the compute buffers a draft shares with its model once, as
  upstream's fit does, so a DFlash load's automatic context is larger by up to the draft's compute buffers.
- **`ModelConfig.chatInputSpecial`** (D291): false reads control tokens typed in a chat message, such as
  `<|im_end|>`, as plain text, so a message can't end its turn or open a role. True, upstream's default, keeps
  today's behaviour. Upstream marks it experimental and not a guard against prompt injection.
- **llama.cpp b13458** (D290, D292): the NPU no longer leaves its work loop on a queue error, which left a request
  waiting for good; the OpenCL defaults upstream measured faster on the Adreno 840 now also apply to the 830; a clip too
  short to encode fails its request with a 400 instead of ending the app's process, and very short Qwen3-TTS clips and
  very thin images no longer crash; a draft model (MTP, DFlash) shares its target's compute buffers; DFlash drafts use
  the exact GELU its reference uses; realtime audio on M-RoPE models takes the right positions; the Responses API
  completes tool calls; images decode with Wuffs instead of stb. An encoder-decoder model (cohere-transcribe-2.0) serves
  one request at a time, as upstream does. Patch 0005 is smaller: upstream now reads LFM3's codebook tables as it did.

## 2.4.0-alpha

llama.cpp b13151. With `autoCompact` on, a conversation compacts before its context fills; a compaction keeps what
its tool calls acted on, and a conversation can say what fills its context.

- **`Conversation.contextBreakdown()`** (D274) says what fills the context, as Llama Chat's context gauge does: the
  system prompt and the tools, counted with the model's tokenizer, the messages and the room left.
- **`autoCompact` compacts before the context is full** (D273), as Llama Chat's "Compact automatically" now does: at
  80% of the context (`autoCompactBudgetPercent`), before a message goes out, between the requests of a tool loop
  and after a turn's answer. A flow whose turn ends at the budget completes after the summary is written, which is
  after its `Done`. A request that still overflows is compacted keeping only its latest step, where ten were kept
  before. Off by default, as before.
- **A compaction keeps what its tool calls acted on** (D272), as Llama Chat now does: `Message.Compaction.toolActivity`
  lists the files modified and read, the searches and the commands of llama-server's built-in tools, and every other
  tool by name and count. The model reads it after the summary, and the next compaction carries it over.
  `Compaction.DEFAULT_PROMPT` is upstream's new sectioned prompt. `compact(preservedSteps)` now keeps at most that
  many steps, and fewer when they would take more than a fifth of the model's context. `Message.Compaction` has a
  third constructor parameter: Kotlin code that builds one with two still compiles, while Java callers and code
  compiled against the old class need the third argument or a rebuild.
- **llama.cpp b13151** (D269, D270): text in a request can no longer pose as an image or audio marker; JSON schemas
  whose `oneOf` or `anyOf` share the root schema keep their properties in typed output; Qwen3-Coder's tool calls parse
  a named tool choice and empty string arguments. A request that fails while decoding no longer leaves its prompt in
  the cache for the next one, and a long conversation with a hybrid model (the LFM3 family) holds fewer saved states.
  All patches ship unchanged. The Hexagon AAR is 6.1 MB, up from 5.8 MB. On the phone the NPU reads a prompt 1 to
  7% faster than at b13046 and replies at the same speed; replies on the NPU with DFlash can differ from b13046's at
  the same seed, as upstream's do (F235).
- **The NPU reads prompts faster** (F233): about 13% for Qwen3.5 4B and 3% for LFM3-Omni 2B, with the same reply
  speed. Replies on the NPU can differ from b12979's at the same seed, as upstream's do (F232).
- **The hub picks Q4_K when a repository has no Q4_K_M** (D269), as llama-server now does; such repositories loaded
  Q8_0 before. A tag such as `:Q8_0` still picks that file.

## 2.3.0-alpha

The demo app speaks eight more languages and can report a reply. No change to the SDK's API or behaviour; the modules
are republished at the new version.

- **Demo: the app speaks Hindi, Indonesian, Brazilian Portuguese, Latin American Spanish, German, French, Japanese
  and Korean** (D264), following the phone's language or the one chosen for the app in Android's settings. Model
  names, sizes and technical terms stay as they are. Every word the app shows now comes from string resources, and a
  lint rule keeps it so.
- **Demo: report a reply** (D265). A reply's menu has "Report this reply": an optional note, then Send report, all
  inside the app. The report holds the reply, the message before it, the model's name and quantization, the app's
  version and the note, and goes to the developer's form. Nothing is sent unless you tap Send report; the privacy
  policy says what a report contains.

## 2.2.1-alpha

llama.cpp b12979, with the NPU reading prompts about 70% faster. Token counting before a send, documents attached to a
message in the demo, and fixes across the SDK, the server and the demo.

2.2.0-alpha was tagged but not released: its release run stopped at a test that showed the first fix below.

- **Demo: Settings saves your choices in the order you make them** (F228). Two quick choices of one setting, such as
  NPU and then Automatic, could be saved in the wrong order, keeping the first and reloading the model.
- **llama.cpp b12979** (D256, F218): Hexagon 2.0 (8-bit integer matrix multiply and flash attention on the NPU), MTP
  on Qwen3.5 through upstream's delta-net replay, prompt-cache and sliding-window cache fixes, and OpenCL kernels for
  speculative verify. Patches 0001 and 0007 are dropped: upstream now does what they did. Replies on the NPU can
  differ from earlier builds' at the same seed, as upstream's do. `ToolChoice` now says how far a choice is enforced:
  on Qwen3.5 with thinking on, `Required` and `Function` can still be answered without a call.
- **The NPU prefills about 70% faster** with Hexagon 2.0's 8-bit matrix multiply (F219, D258), at under 1% higher
  perplexity. Speech on the NPU runs at about 1.8 times real time.
- **Fixed: typed output on Gemma 4 with thinking off** ran out of tokens on about half of requests, because the model
  thought first anyway; upstream's open fix #30722 is carried until it merges (F223, D262).
- **`npuPolling` off now means llama.cpp's own default**, which polls for up to 50 ms and then sleeps, and is as fast
  as always polling (F220, D259); before, off meant sleeping, which made speech on the NPU about 37% slower.
- **Fixed: the server's pairing page opens in a minified app** (F213). It was named relative to a class R8 moves, so
  a release build had no page to serve; it is named from the root now, and a host check rejects relative names.
- **Demo: the server answers to your own key** (D249), typed on the Server page before serving and matched exactly. No
  key is made for you; a key an earlier version made is kept and matched as before. A dot marks the Server tab and
  menu while serving (D247), the docked view shows the address (D248), and the drawer says "Running" (D245).
- **Demo: a model's card lists every size in one list** (D252), with "Smaller", "Recommended" or "Best quality" under
  the three sizes and "On phone" under one that is here, and every download starts with "Download". A model row's
  second line is the maker, what it can do, its size and its downloads, a dot apart (D251, D254, D255).
- **Demo: search offers your recent searches and suggestions** in two lines that scroll together while nothing is
  typed (D250).
- **Demo: a sent message rises from the bar and a reply's newest words fade in** as it streams (D253), within the
  frame budget at 120 Hz.
- **Demo: sheets behave under a drag.** One dragged away stays away (F215), and one tall enough to reach the status bar
  stops at its edge and moves with the finger (F216).
- **Demo: smaller fixes.** A chat's line shows the embedder's download when a document needs it (F214, D244); Photo is
  offered only for a model that can see (D246); the "Hold the mic" line is gone (D243).
- **Demo: About opens every licence notice the app ships**, one row for each, with its whole text kept in the app
  so it opens offline. The repository has a security policy (`SECURITY.md`).
- **Demo: the line above the message bar is read out** by screen readers as it appears, a refusal or a note as much
  as a problem, since each answers what you just did.
- **Demo: Stop from the reply notification always stops the reply**, even when it is pressed the moment the reply
  starts.
- **Demo: a choice in Settings is saved even if you leave as you make it.** Reopening the app from Recents no longer
  opens Downloads again, and a tap on the download notification survives turning the phone before the app is ready.
- **The hub's and the server's sockets are tagged for Android's network accounting** (D240), so an app that runs under
  StrictMode's untagged-socket guard no longer sees them flagged.
- **Fixed: `LlamaBroHub.create` touches no disk**, as its documentation says, so it is safe on the main thread under
  StrictMode. It read and created the app's `no_backup` folder through `noBackupFilesDir`; the hub now creates its
  folders when it first writes, off the main thread. The folder is the same.
- **Demo: debug builds run under every StrictMode guard** (D240), with a log line and a flash, and so does every device
  test. Sharing a reply as a picture no longer reads the picture back on the main thread.
- **Demo: a reply streams smoothly on a 120 Hz screen** (D241). The bars draw the glass of the buttons and fields on
  them in their own passes on every phone, as lighter phones already did, so the glass is a touch softer there.
- **Demo: a dictation the server ends as it finishes gives its text at once** (D235), or says the transcription
  failed, instead of waiting out its time limit with nothing.
- **Fixed: `maxTurns` holds across an automatic compaction.** A send that compacted the history and went on could make
  up to twice `maxTurns` model requests; it now makes at most `maxTurns`, as documented.
- **Fixed: the server's audio upload limit counts a text field's bytes**, as `maxBodyBytes` promises, not its
  characters: a field in a script of several bytes a character could pass the limit when the upload was sent chunked.
- **A removed document's text is erased from the library at once** (D236). `Library.remove` rewrites the folder's
  files without it, and replacing a document rewrites them without its old passages. An older library that still holds
  removed text is cleaned the next time it is opened. A removal from a 50,000-passage library took about 0.2 s on a
  Mac (F208).
- **`estimateFit` waits for the memory to come back after a close**, as `loadModel` does (F124): within a few seconds of
  a model's close it waits, at most two seconds, until available memory stops rising, so an estimate reads the memory a
  load would, not the NPU's buffers still on their way back. It takes no time when nothing has closed lately.
- **Demo: the message bar's mic works as messaging apps' do** (D192). Hold it to record a voice message and let go to
  send. Slide to the start to cancel, or up to keep recording without your finger. A message with nothing said in it
  isn't sent. A tap still dictates.
- **Demo: dictation ends when you pause** (D193), after 1.5 s of quiet, and writes the words into the bar. With nothing
  said, it ends after 10 s.
- **Demo: a chat exists from its first message, and the model titles it** (D220). An unused new chat leaves nothing in
  the history, and empty "New chat" entries from earlier versions are cleared out unless you renamed
  them or set their sampling. After a reply, a model of at least 1 billion parameters writes the chat's title in the
  background; a title you set always stays. A chat of a smaller model keeps its first words.
- **Demo: dictation keeps what was said when its live session fails or ends** (D235), and one that can't start says so
  and lets the model go.
- **Demo: leaving a chat no longer loses an edit or a model switch** (D234). The bar keeps an edit until it is saved.
  A chat open on two screens replies to a message once, and a message you stopped stays stopped.
- **Demo: an edit or a regenerate can no longer lose a message.** The old messages go and what replaces them is stored
  in one step, so closing the app or leaving the chat in between changes nothing.
- **Count a prompt's tokens before sending it** (D232). `Model.countTokens(request)` counts a chat request, and
  `Conversation.countTokens(text, attachments)` counts what `send` would send. Pictures and clips are counted exactly
  (F207). `FakeLlamaBro` answers with `tokenCount`, and `countRequests` lists the requests it was asked to count.
- **Changed: `Conversation.send` puts pictures and clips before the words** (D232), as llama.cpp's own web client does.
  It also leaves out an empty text beside them. Code that reads a message's parts by their position must change. Saved
  conversations stay as they were.
- **Demo: a document goes whole only when everything sent with it fits** (D233). Pictures, recordings, the library's
  tool and its passages are counted exactly.
- **Demo: after a reply failed, the next message no longer reaches the model as two in a row** (D233), which some
  models refuse. A typed message after voice mode now has what was said there.
- **Demo: a model being removed can't be loaded until its files are gone, and a download started during a cancel is
  kept** (D231). A deletion that fails now says so.
- **Demo: attach a PDF, text or Markdown file to a message** (D225). It goes whole when it fits, and is searched when it
  doesn't, which needs BGE Small. Its copies on the phone go with its message. The Library reads PDFs too, and its
  sources name the page. PDFs need Android 12 with a recent system update.
- **Demo: Models offers one pick, then each model by what it is best for** (D226), with those too big for the phone in a
  fold.
- **Demo: downloads have a page of their own** (D226), opened from Models, the sidebar or a download's notification.
- **Demo: replies show task lists, footnotes and coloured code** (D227).
- **Demo: the same things look and work the same on every screen** (D228). Every list is one card with dividers.
  Choosing a model or its size works as any other choice. Questions are asked where the thing is, messages close with ✕,
  and the main button is at the bottom.
- **Demo: Glass has a tab for each kind of glass** (D229), with its own blur, tint, colour split and refraction. What no
  longer has a slider goes back to the app's own. Replies have their time on the left, a voice message's length and time
  are under its sound, and downloads and documents being added no longer move as their text changes.
- **Demo: low memory no longer keeps documents from being searched** (D230), in a chat or in the Library: it always
  tries. A chat's search that the app ended in waits for Try again, so it can't end the app over and over.
- **`llamabro-server` answers as llama-server does** (D215): every `OPTIONS` gets a blank 200 before the key check; a
  bare key in `Authorization` works and `x-api-key` is read only when `Authorization` is empty (**breaking** for a client
  that sent a wrong `Authorization` beside a right `x-api-key`); upstream's unprefixed paths (`/models`,
  `/chat/completions`, `/completions`, `/embedding`, `/rerank`, `/audio/*` and the rest) are served.
- **Breaking, `llamabro-server`: `Cors.None`, the default, refuses cross-origin requests with 403** (D215), as
  llama-server's `--cors localhost` does, and on a loopback bind refuses a `Host` that isn't a loopback name. Under
  `Cors.Any` every reply, errors included, echoes the request's Origin instead of `*`.
- **Breaking, `llamabro-server`: with a key, `/v1/models` needs it** (D214), as llama-server's does at the pinned
  build; `/health` and the new `/v1/health` stay open. A client that listed models without the key gets 401.
- **Breaking, `llamabro-server`: `ServerConfig.workDir` is an `okio.Path`** (D208), as rag's folders are; Okio, not
  kotlinx-io, is the SDK's file library for new code. **Breaking:** `ServerState.Serving` and `Failed` have internal constructors and `copy`; only
  the server makes them (D206).
- **`llamabro-rag`: `Library.closeAndJoin()`** (D209) waits for a write already under way, so a folder can be deleted or
  rebuilt safely after it. **Breaking:** `Chunk`, `EmbedderIdentity` and `LibraryContents` have internal constructors
  and `copy`; only the library makes them (D206).
- **Breaking: `LbToolError` and `LbToolAbort` moved to `com.suhel.llamabro.chat`** (D204), from `conversation`, so
  `ChatEvent.Done.abort` no longer ties the two packages together. Change the imports.
- **A conversation's settings are fixed when it is created** (D202). Using its builder after `conversation { }` or
  `restoreConversation { }` returns throws `IllegalStateException`; start a new conversation from `messages`, or pass
  `send(options = …)` for one send.
- **Load settings are range-checked** (D203). `ModelConfig { }` and `copy { }` throw `IllegalArgumentException` for a
  value out of its range (`threads` null or at least 1; `batchSize`, `microBatchSize`, `parallelSlots` at least 1;
  `ramCacheMib` at least -1; `memoryReserveMib`, `checkpointsPerSlot` at least 0), and a conversation's `maxTurns` must
  be at least 1.
- **`InvalidRequest.httpStatus`** (D205): 400, or llama-server's 404, 401 and 403 for its not-found, authentication and
  permission refusals; `llamabro-server` answers with that status. Only a closed model is `ModelClosed`: another
  `IllegalStateException` from a request now reaches the app as itself.
- **`llamabro-hub`: results compare by value** (D206). `HubPlan`, `HubFile`, `SearchPage`, `SearchResult`,
  `CachedModel`, `ModelCapabilities`, the `DownloadState`s and the other results are data classes: two equal results
  are `==`, and a `StateFlow` holding one no longer emits an equal value again. Their constructors and `copy` stay
  internal.
- **`llamabro-hub`: the User-Agent names the SDK's version and the llama.cpp build** (D207), not `0.0.0-dev`.
- **A `/slots` error counts as idle** for a conversation's pre-encode, as tools/ui's `chat.service.ts` does, so the
  next reply's prompt is still prepared.
- **Strict string fields:** the realtime sessions, `ModelInfo.chatTemplate` and a JSON schema's `name` read a field only
  when it is a JSON string; a number or `null` there now reads as absent, not as its text.
- **Internal API (`@InternalLlamaBroApi`):** `Model.exchange` and `RawPart` moved to `com.suhel.llamabro.spi`, and
  `spi.METRICS_CONTENT_TYPE` is new.

## 2.1.1-alpha

The demo's release APK is about 39 MB, down from 248 MB, and the demo has three small fixes. No change to the SDK's
API or behaviour; the modules are republished at the new version.

- **Demo:** the release APK is about 39 MB: the release workflow packed its native libraries with their debug
  symbols (248 MB for 2.1.0-alpha, 238 MB for 2.0.0-alpha), because the app named no NDK to strip them with and CI
  has only the SDK's.
- **Demo:** a bottom sheet's glass keeps its curved edge under a finger (it no longer swells as pressed glass does,
  D176); opening the Sidebar's drawer closes a keyboard the chat left up, and the drawer's places stay at its foot.

## 2.1.0-alpha

Two new modules: `llamabro-server`, which serves llama-server's HTTP API from a loaded model, and `llamabro-rag`,
document retrieval with hybrid search. Also llama.cpp b12653, speech with `Model.speak`, live transcription sessions,
and pairing a laptop from its browser.

- **`llamabro-server`: pairing from a browser** (D174). `ServerConfig.pairing = Pairing { request -> … }` serves a page
  at `GET /` from which a computer asks for the key; the app approves each request (`PairingRequest` has the 4-digit
  `code` the page shows, the `client` address and the `userAgent`), and the page then shows the key and the curl,
  OpenAI Python and Claude Code snippets. Off by default; it needs `apiKey`. Typable keys accept Crockford's
  O, I and L for 0, 1 and 1, and wrong keys sent in parallel all count toward the throttle's 5 per wait (D173).
- **Demo: pair a laptop from its browser** (D174). Open the phone's address in the laptop's browser and approve the
  request on the phone: a dialog over the Server page or the docked view, or a notification with Approve and Deny
  when the app is in the background. The key is filled into the laptop's snippets.
- **`llamabro-server`: typable keys and throttling** (D173). `ServerConfig.keyMatching = KeyMatching.Typable` ignores
  case, spaces and dashes on both sides before the constant-time compare (`Exact`, the default, is unchanged).
  `ServerConfig.throttle` is on (`Throttle.Default`) whenever a key is set: after 5 wrong keys within a minute an
  address gets 429 with `Retry-After`, the wait doubling from 30 s to 5 min, until a right key; `Throttle.Off` turns
  it off. Behaviour change: a server with a key throttled nothing before.
- **Demo: a key you can type, and no QR code** (D173). The Server page's key is now 16 characters in four groups
  (`K7QM-4RTX-9HCD-2WNB`), and the QR code is gone. The old key is replaced on first use after the update, so every
  computer connected to the phone's server must enter the new key.
- **`llamabro-rag`** (D167-D172), a new optional module for asking your own documents: `Library.open` a folder,
  `add` a `Document` (a flow of progress: chunked, embedded n of m, saved), `remove`, `search` for `Hit`s with their
  document, offsets and headings, and `searchTool()` for a `Conversation`, which numbers passages on across its calls and hands the app what
  the model saw through `onHits` (or `asContext()` for a prompt). Chunks are
  cut at headings, paragraphs and sentences and counted with the embedder's own tokenizer; search is keyword (BM25) and
  vector search fused, with an optional rerank (F191 set the defaults). The folder survives a crash (D168), and opening
  it with another embedder throws `IndexMismatch`. Pure Kotlin; core is unchanged.
- **`SearchOptions.quantizedFrom`**: only the GGUF uploads quantized from one original (`Qwen/Qwen3-8B`), through the
  Hub's `base_model:quantized:` filter; an id that is not `owner/name` is refused.
- **`LlamaBroHub.capabilities`** (D155): what an installed model can do before it loads, read from its GGUF headers
  on the phone with no request: the chat template and whether an installed projector takes images and audio, or null
  when no complete copy is installed. `FakeLlamaBroHub`'s `gguf` takes `chatTemplate` and `metadata`.
- **`llamabro-server`** (D163-D165), a new opt-in module: serves a loaded `Model` over HTTP with llama-server's API
  (OpenAI chat, completions, embeddings and audio, Anthropic messages, Responses, token counts, `/health`, `/props`,
  `/metrics`), streaming included, so Claude Code, Codex, the OpenAI SDKs and `npx llama-chat` work against it.
  `LlamaBroServer(ServerConfig { … }, ServedModels)` has `state`, `events`, `start()` and `stop()`. It binds
  `127.0.0.1:8080` with no key by default (D164); `POST /props`, `/lora-adapters` and `/slots/:id` are off unless
  enabled. Media in a request must be a `data:` URL or base64 (D165), an optional `advertise` announces the server
  with NSD, and its answers match upstream's (F189). Core stays socket-free.
- **`Model.exchange`** (`@InternalLlamaBroApi`, D163): a request's status, content type and body bytes as llama-server
  wrote them, error bodies and SSE `event:` lines included. Its only user is `llamabro-server`; `rawRequest` is unchanged.
- **llama.cpp b12653** (D137) with six carried patches: upstream fixed the cache bug 0004 carried (F180). New with
  the pin: Qwen3-ASR's audio tail, LFM2.5-VL's template, the realtime sleep state and transcription prompt, recurrent
  state that no longer keeps a NaN, and safer reads of untrusted GGUF and grammars.
- **`Model.transcriptionSession`** (D138): live speech to text through upstream's realtime transcription, live on a
  model that transcribes as it hears (LFM3), per commit on one that holds realtime conversations, and refused with
  `NotSupported` on any other. `FakeLlamaBro` scripts it.
- **`Model.speak`** (D139): text to speech as a flow of 16-bit PCM pieces, with a voice, a speaker reference to clone,
  speed, seed and more, each sent only when set. `FakeLlamaBro` scripts it.
- **Audio errors** (D142): changes from 2.0.0-alpha: `transcribe` on a model that doesn't hear throws `NotSupported`
  (it was `InvalidRequest`; `voiceSession` already threw `NotSupported`), and a `voiceSession` the server ends before
  it opens or whose events can't be read throws `ServerError` (it was `InvalidRequest`): the server's fault, not the
  request's. `transcriptionSession` and `speak`, new in this release, throw the same
  `NotSupported` and `ServerError` (`speak` also for speech that can't be read or ends before any audio). A clip in a
  chat message on a model that doesn't hear stays `InvalidRequest`.
- **The audio family made symmetric** (D143), breaking changes from the lines above and from 2.0.0-alpha:
  - The package `com.suhel.llamabro.voice` is now **`com.suhel.llamabro.audio`**, and `Transcript` moved into it
    (import `com.suhel.llamabro.audio.Transcript`). The entry points (`Model.voiceSession`, `transcriptionSession`,
    `transcribe`, `speak`) stay in `com.suhel.llamabro`.
  - **`Model.transcribe(source) { … }`** takes a `TranscribeConfig` builder like `speak` (language, prompt, `maxTokens`,
    `temperature`, `seed`, `extra`) in place of `language`, `prompt` and `options`. Besides the sampling fields
    (`top_k`, `top_p`, …), `stop`, the reasoning fields (`reasoning_format`, reasoning budget) and the chat-template
    fields (`chat_template_kwargs`, e.g. `enable_thinking`) now go through `extra`, as in
    `extra = """{"reasoning_format":"none"}"""`. The request is the same for the same settings. Breaking: a
    `maxTokens` below 1 is refused (`IllegalArgumentException`; null means no limit), and `extra` may not set the
    fields the SDK sets, `response_format` (upstream accepts only json and the SDK parses a JSON reply), `stream`,
    `stream_options` and `return_progress` (refused when set).
  - For Java callers the JVM facade classes changed: `TranscriptionKt` now holds `transcribe`; `transcriptionSession` is
    in `TranscriptionSessionsKt` and `voiceSession` in `VoiceSessionsKt`; `TranscribeKt` and `VoiceKt` are gone.
  - `TranscriptionConfig` has `extra`, a JSON Merge Patch for the transcription `session.update`, as `VoiceConfig` has.
  - `FakeLlamaBro.voiceEvents` is now **`realtimeEvents`** (it records transcription sessions too). New:
    `speaks = false` makes every `speak` fail `NotSupported`, and `speechError(status, type, message)` queues an error
    for the next one.
- **Value types made consistent** (D102), breaking changes from 2.0.0-alpha:
  - **`ModelConfig` is an immutable value**, built and derived like `LlamaBroConfig`: `ModelConfig { contextSize = … }`,
    `config.copy { threads = 6 }`, `ModelConfig.Default`. `loadModel`, `estimateFit` and `memoryBudgetBytes` take either
    the builder lambda, whose receiver is now `ModelConfig.Builder` (code that only sets fields in the lambda compiles
    unchanged; a `ModelConfig.() -> Unit` you stored becomes `ModelConfig.Builder.() -> Unit`), or a `ModelConfig`.
    It is a plain class, not a data class, so settings can be added without breaking callers: it has value `equals`,
    `hashCode` and `toString` over its settings, and no `componentN` or generated `copy` (use `copy { … }`). A negative
    `memoryReserveMib` throws `IllegalArgumentException` when it is set, like the audio configs' settings, not when the
    config is built or used.
  - **The progress listener is not part of a `ModelConfig`**: `ModelConfig.Builder.onProgress { … }` is gone, so no
    config can hold a listener that a call then ignores. `loadModel` takes it as a parameter `onProgress`, null by
    default, on both overloads: `loadModel(source, onProgress = { p -> … }) { contextSize = … }` where the builder
    lambda was, and `loadModel(source, config) { p -> … }` with a config value. A builder lambda you hold in a variable
    is passed as `configure = lambda`. `estimateFit` and `memoryBudgetBytes` never took a listener.
  - **`FitEstimate` is a data class** (value `equals`, `hashCode`, `toString`), and `FitEstimate.Method`
    and `FitEstimate.method` are gone: the estimate was always a projection.
  - **`LlamaBro.withHostEngine` is removed** from the artifact. It was a test seam; the repository's own host tests
    use `hostLlamaBro` from core's test fixtures.
  - **`FakeLlamaBro` is `AutoCloseable`**: `close()` deletes the temporary directory it keeps its slots and media in.
    After it, loading a model or sending a request on one fails with `IllegalStateException("FakeLlamaBro was closed")`
    instead of an error about a missing directory. A fake nobody closes has its directory removed when the JVM exits.
- **`compact`, `addToolResult` and `askAgain` are `Conversation` members again**: the same calls compile unchanged
  once their imports (`com.suhel.llamabro.conversation.compact`, `.addToolResult`, `.askAgain`) are removed; for Java
  callers and binaries, `CompactionKt.compact` and the whole `ConversationKt` class are gone.
  **`canCompact` is a member too** (an extension in 2.0.0-alpha): remove the
  `com.suhel.llamabro.conversation.canCompact` import; for Java callers and binaries, `CompactionKt.canCompact(chat, n)`
  becomes `chat.canCompact(n)`.
- **A streamed server error is recognised by its `error` key**, not by the payload starting with `{"error"`, so one
  spaced or ordered differently fails the flow with its `LlamaBroException` as the usual shape does.
- **API review fixes**, breaking changes from the lines above:
  - `Model.speak` is `@CheckResult` like every public function that returns a cold flow (D136): a call whose flow is
    never collected is a lint warning.
  - `Transcript` has an internal constructor (D102), as the SDK's other result types do: an app reads one, and a test
    reads `text` and `truncated` instead of building one to compare with.
  - `SpeechConfig.Builder` no longer refuses `temperature < 0` or `speed <= 0` when set: upstream checks sampling
    values (D143), so a model that doesn't take one refuses the request with upstream's message, as for the other
    fields.
  - The hub's seams for tests, `Transport`, `Response` and `Storage` (all `@InternalLlamaBroApi`), moved from
    `com.suhel.llamabro.hub.internal` to **`com.suhel.llamabro.hub.spi`**, as core's engine seam is in `spi` (D104).
    Only `llamabro-hub-testing` and the hub's own tests use them; change the imports.
  - `EngineRequest.send` (the engine seam, `@InternalLlamaBroApi`) answers the `lb_status` as a `NativeError` constant:
    `SEND_OK`, `SEND_NOT_REALTIME` and `SEND_CANCELLED` are gone for `NativeError.OK`, `NativeError.INVALID_ARG` and
    `NativeError.CANCELLED`.
- **Demo:** a tap on the mic dictates into the message bar, a hold records a voice message (D140); a typed reply on a
  model that speaks can be read aloud (D141).
- **Demo:** pages scroll edge to edge under frosted glass bars (D148), a setting under Appearance (D152) that scales to
  what the phone can draw smoothly (D153, D154) and swells under the finger when pressed (D158).
- **Demo:** bottom sheets are glass too, over the whole window, on phones that draw the full glass (D176, F192); the
  bars' blur eases out more gently toward the sharp page, with a Fade softness setting (D175).

## 2.0.0-alpha

A rewrite of 1.x: llama-server's core runs in-process behind a C API, and the Kotlin API is built on it. Code written
for 1.x needs changes throughout; this entry lists what an app meets, by area.

### Platform

- **llama.cpp b12479** (D93) with seven carried patches in `sdk/native/patches/` (0001-0005, 0007, 0008). The SDK
  matches llama-server on every contract case, on the Mac and on the phone's NPU (F163).
- **On Maven Central** as `io.github.whyisitworking`, with `llamabro-bom` to keep every module on one version (D133,
  D135).
- **Kotlin 2.2 or later** in the app; the SDK is built with Kotlin 2.3 (D82). arm64-v8a, Android 10 (API 29) and up.
- **Modules.** `llamabro` (core), `llamabro-hub` (downloads and search), `llamabro-hub-work` (a WorkManager download
  worker), `llamabro-typed` and `llamabro-typed-ksp` (typed output and tools), `llamabro-hexagon` and `llamabro-opencl`
  (optional NPU and GPU backends), `llamabro-testing` and `llamabro-hub-testing` (fakes). Every module's public API is
  tracked for binary compatibility.

### Core API

- **Entry points.** `LlamaBro.create(context, config)` and `LlamaBroHub.create(context, config)`, once per process (a DI
  singleton). An equal config returns the same object, a different one throws; the logger and token provider are not
  compared (D70, D106). Your logger sees native init; with none, lines go to logcat as `llamabro` (D66).
- **One error rule** (D103, D136): a call or a flow fails only with a `LlamaBroException`; misuse throws
  `IllegalArgumentException` (a bad argument: a negative `memoryReserveMib`, DFlash without a draft file, a voice the
  model doesn't have) or `IllegalStateException` (the wrong state: `create` with another config, `embed` on a chat
  model), in the core and the hub alike.
- **Flows warn when unused** (D136): `send`, `resume`, `regenerate`, `approve`, `deny`, `compact`, `Model.chat`,
  `rawRequest` and `hub.download` return cold flows, marked `@CheckResult`, so Android Studio flags a call that is never
  collected.
- **A conversation can compact itself** (D136): with `autoCompact = true`, a send that meets `ContextExceeded`
  summarises the older turns and answers in the same flow. Off by default, as in tools/ui.
- **`Speculative.Off` is the default**, and the only "off" (D136); `loadReport` says why drafting is off on the chip.
- **Value types are data classes** (D102); requests and configurations are built with their builders.
- **Shape** (D105): `ModelSource` is sealed; seeds are `Long?`; `Typed.text` holds a typed reply's raw text. The engine
  and backend seams live in `com.suhel.llamabro.spi`, marked `@InternalLlamaBroApi` (D104).
- **`ask` returns a result:** `Typed<String>`, `Value` or `Incomplete` (`Length`, `TurnLimit`, `ToolCallsPending`,
  `ToolAborted`), instead of throwing (D63, D71). `Conversation.askAgain()` and `Typed<T>.valueOrNull()` are new.
- **Cancelling a load** aborts the weight reading and frees everything; on the phone a cancelled 4B load returns in about
  1 s (D67, F148). Loads run one at a time, so two `ContextSize.Auto` loads no longer fit to the same free memory.

### Media, embeddings and speech

- **Media.** `Content` has `Image` and `Audio`, each with a `MediaSource` (`file`, `descriptor` or `bytes`) in the root
  package (D84). A file attachment is read while the request runs, so keep it until the reply ends (D87). Media reach
  llama-server as `file://` links, about 100 ms faster a turn than base64 (F157); each process has its own media folder.
  A picture or clip that fails is removed from the chat when its first request fails, so the chat isn't wedged.
- **`embed`, `rerank` and `transcribe`** are typed calls in core (D65, D84). `transcribe` returns a
  `Transcript(text, truncated)` (D136).
- **Audio formats are typed** (D136): `Content.Audio(source, AudioFormat.Wav)` with `Wav`, `Mp3` or `Flac`, the formats
  llama.cpp decodes, and `Content.Audio(bytes)` beside `Content.Image(bytes)`.

### Tools and typed output

- **The agent loop follows upstream's tools/ui** (D62). An unknown tool or invalid arguments go back to the model as an
  error; only an `LbToolError`'s message reaches the model; `LbToolAbort` ends the turn. A tool marked
  `requiresApproval` pauses the turn with `FinishReason.ToolCallsPending` until `approve(callId)` or `deny(callId,
  reason)`. A tool's own timeout answers the model "Error: the tool failed" and the turn goes on; a JVM `Error` ends it.
- **Typed output and typed tools** in `llamabro-typed` (D61, D63, D81 to D83, D88): `generate<T>`, `ask<T>` and
  `askAgain<T>` hold the model to a JSON schema from your `@Serializable` class, with integer ranges by default (F158).
  An `@LbToolbox` becomes typed tools through `llamabro-typed-ksp`, with build-time errors for what can't be
  serialized. `assertTypedSchema<T>()` checks a class in your tests.

### Voice

- **A realtime voice session** (D95, D97, D98): `model.voiceSession { voice = …; language = …; instructions = … }` runs
  upstream's `/v1/realtime` conversation in memory, with no port; its events equal llama-server's over a WebSocket
  (F168). `append` the microphone's 16-bit PCM, `commit()` each turn, and collect `events` for the reply's captions and
  speech; `cancelReply`, `close` and `sendRaw` round it out. The SDK sets nothing for the app: LFM3-Omni needs a voice,
  a language and an instruction (F166). `ModelInfo.voices` lists the voices a model speaks with (D100); another `voice` is refused before the session opens (D136).
- **Captions of the user's words** are the app's: it transcribes its own recording of each turn with `transcribe`
  (D109); upstream sends no transcript (F169).
- **On the phone's NPU** a reply's first audio comes 0.3 s after the commit and a cancel stops it within 80 ms (F170).
  Speech runs on the NPU alone (patch 0005) at about 2.4 times real time (D111). Patch 0008 ends LFM3-Omni speech that
  goes wrong after its text, about one reply in sixty, within seconds (D96, F167, F173).

### Hub

- **Loading by name** (D64, D68, D75, D79): `loadModel(hub.model("org/repo:Q4_K_M"))` downloads or finds the files and
  loads them, with one `LoadProgress`. A complete copy on the phone loads offline; tags are case-insensitive, as in `-hf`.
- **Search and sampling** stay in the hub (D110): `hub.search(...)` groups re-uploads, and `hub.recommendedSampling`
  gives the file's values and the base model's card values, each labelled.
- **Installed copies only** (D89, D107): `cached()` lists and `model()` loads only copies whose download completed. A
  selection's files download in order (model parts, image or audio encoder, draft); `Quantization.encoderBytes` names
  the encoder's size (D101). A file the SDK can't read is `HubException.Corrupt` (D114).
- **Downloads** retry only I/O and network failures, never an HTTP 4xx; a refused resume restarts from the first byte.
  `hub.plan()` only looks. `hub.delete()` stops this process's downloads of what it deletes and waits for them.
  `HubException.Network.unreachable` says the Hub couldn't be reached at all. Background downloads live in
  `llamabro-hub-work`, with `defaultDownloadConstraints()` to extend.

### Backends and speed

- **NPU (Hexagon)** and **GPU (Adreno OpenCL)** are optional modules. `LlamaBroConfig.npuPolling`, off by default as
  upstream, makes chat on the NPU 4-7% faster but the chip hotter (F156); patch 0007 keeps it from flooding logcat (F162).
- **NPU prefill with MTP** is about 67% faster (patch 0001, D80, F149, F163).
- **Voice notes in a chat:** with three, a text turn's first token comes in about 520 ms instead of 820 ms (patch 0004,
  F153).
- **Two fit estimates at once** no longer crash the app: the bridge measures one at a time (F172).

### Behaviour that differs from llama-server

- Empty stop strings in a request are ignored.
- A `reasoning_effort` level the model's template rejects is answered with an HTTP 400 error.
- With the SDK's tool loop, a tool the request didn't declare is answered as unknown.

### Testing

- `FakeLlamaBro` (`llamabro-testing`) is a real `LlamaBro` over a scripted engine: replies, tool calls, voice replies
  (`voiceReply`), and refusals of media the fake model doesn't support. `FakeLlamaBroHub` (`llamabro-hub-testing`)
  scripts search, plans and downloads, including a stopped download.

### Demo app

- A new chat app built on the SDK and its own design system (`demo/designsystem`): chats with pictures and voice notes,
  tools, thinking, a voice mode with captions, model search, downloads and fit, and per-model sampling.
