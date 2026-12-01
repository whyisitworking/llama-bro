# The demo app: design reference

This is the consolidated design of the demo chat app in [`demo/`](../../demo/README.md): who it is for, what it does, how it looks and the rules that keep it consistent. Decisions are cited as D<n> ([decisions](../decisions.md)) and findings as F<n> ([findings](../research/findings.md)). How the app is verified is in [../testing.md](../testing.md).

## 1. Purpose and users

The app is an everyday on-device chat app that people reach for without thinking, the way they reach for a hosted assistant, and that never gets in the way. It is also the SDK's largest consumer, so its tests double as integration tests of the public API, but it is built as a product and not as a showcase: nothing in it exists to prove a point about the SDK.

The intended feel is calm, powerful, smooth, refreshing and trustworthy, with the aesthetic care of a finished system app. The tool never stands between a person and what they came to do.

It serves four moments:

1. **A new model came out.** Try it quickly, hold a conversation, see its speed, share it.
2. **Private work.** A document, a CV, some code, a real discussion, where running on the phone is the point.
3. **The settled favourite.** A model a person keeps returning to and enjoys every time.
4. **The judicious smaller model.** Knowingly using a lighter model than a hosted assistant for everyday tasks, without the experience feeling like a downgrade: honest about limits, the same quality of app.

It has to work for two kinds of person: someone who has never heard of a model or Hugging Face, and an expert. A newcomer must never feel lost and never be under-informed; an expert must find every option one level deeper.

## 2. Scope

**Features.**

- First run as the Models page's empty state: suggested models that run well here, a plain "What's a model?", and a chat that is usable before the download ends (D130).
- Models: one screen for what is downloading, what is on the phone and what to get: search over Hugging Face, a fixed list of suggestions, and a model sheet that follows the model's state, with plain sizes (Basic) or every quantisation (Advanced), each shown with how it runs on this phone before anything is downloaded.
- Downloads that continue in the background, survive process death and resume where they stopped, verified by hash (D40, D47).
- Chat with streaming replies, markdown and code blocks, a folded thought ("Thought for 8 s"), Think levels, image input for models that can see, voice messages for models that hear (hold the mic and let go to send, D76, D192), dictation into the message bar (a tap on the mic, which ends at a pause, D140, D193), stop, edit, regenerate, copy, share, and a divider when the model changes mid-chat.
- Custom instructions applied to every chat, a default model, an optional Hugging Face token for gated models, and storage management.
- A choice of chip in Settings › Processor (Automatic, NPU, GPU or CPU), with where the model actually runs and why when that isn't the chip chosen (D72).
- Two layouts, Sidebar and Chat list, and light, dark and system themes, both themes first-class.
- Voice mode for a model that talks (D95, D100): a spoken conversation with one microphone, hands-free, and talking interrupts (D147, D191), with captions, saved as an ordinary chat (section 4.8).
- Plain limit lines with one action each: not enough memory, context full, missing model, a failed or gated download.

**Not in the app:** text to speech outside voice mode (D37, D76, D100), web search, tools or agents, side-by-side model comparison, accounts, cloud sync, exporting chats, and maintained lists such as "new this week" or "most loved".

**Failures regardless of function:** a design language that feels lifeless and corporate, cheesy, juvenile, or like a meditation app (each was tried and rejected, section 12), and exposed machinery that a newcomer must understand before chatting.

## 3. Constraints and architecture

- The app uses only the SDK's public API (`LlamaBro`, `Conversation`, `llamabro-hub`). A need the SDK lacks is first a finding and then an SDK change, never a workaround: the two that arose were starting a `Conversation` from stored messages (F96) and reading the memory budget for fit labels (F97).
- Search is the SDK's (D68, replacing D42's rule): `hub.search` finds GGUF models, grouping a model's quantized uploads
  under its original, and `hub.files` lists a repository's quantisations with their sizes. The app names the rows
  (section 5), merges results that share a name into one row, and makes its own fit verdict from the files' sizes and
  the phone's total RAM (section 7.1, D101); the SDK makes none.
- A model loads by its name, `llama.loadModel(hub.model(key))`, whose installed copy loads with no network (D64). The
  app never starts a download the person didn't ask for: it loads only what the library lists, and a load of a model
  deleted meanwhile fails rather than fetching it.
- Loading takes seconds and cannot be made faster (D30, F58); the interface masks it (section 4.1). Memory is tight on real phones: a load can be refused with `InsufficientMemory`, and the app explains that in plain words and offers what to do, never crashing (F90).
- Layers: UI, view models exposing `StateFlow`s derived with `combine` and `stateIn`, repositories, the SDK. Only genuine input is a mutable flow. Manual wiring through an application container, no dependency injection framework; the container also builds the screens' view models and implements `ui.Screens`, the small interface screens take instead of the container (D144). Room holds chats and messages (text, image references, thinking text, the model used, times and timings), DataStore holds settings, images are copied into app-private storage, and the Hugging Face token lives under a Keystore key and is sent only to `huggingface.co`.
- Chats are stored by the app and sent to the model through the SDK's `Conversation`; editing, regenerating, switching models and reopening a chat rebuild the `Conversation` from the stored messages (F96).
- Speculative decoding stays at the SDK default, which is off on every chip (F67, F68): the app downloads no draft models and offers no switch.
- The model loads with the chip choice's `DevicePolicy` (D72) and the context length's `ContextSize` (`Auto`, or `UpTo(n)`, D78); the host keys a load on both (`LoadConfig`), so a model loaded under another config is not reused.
- Background downloads are the SDK's worker (`llamabro-hub-work`, D64, D75): `DemoApp` registers `LlamaBroWorkerFactory`
  over the container's hub, so a download uses the app's token and its progress is the hub's own, and the notifications
  speak the app's words through the SDK's override (`ModelNotifications`). The app must hold its notification permission
  for a force-stopped download to resume as a foreground service (F92).
- Package `com.suhel.llamabro.demo`, API 29 and up, arm64-v8a only. No network except Hugging Face; no analytics.

### 3.1 Packages and the layering rule

The code is in packages, bottom to top; a package imports only those below it, and `ui` and the root import any
(D144). A `LayeringTest` reads every main source file's package and import lines (and fully qualified names) and fails on an
edge this list forbids, on any domain package that names `ui` or the design system, and on a package this table lacks.

| Package | What it holds | May import |
|---|---|---|
| `data.settings` | The plain types the settings persist: `Knobs`, `CardSampling`, `LoadConfig`, `SearchFilters` and its parts, `Theme` | none |
| `data` (with `data.db`) | Room, the settings, token, image and audio stores, `ChatRepository` | `data.settings` |
| `models` | The catalog, the hub and its cache, downloads, the library, fit; `ModelInUse`, which the chat's model host implements | `data`, `data.settings` |
| `audio` | The microphone and its capture, `VoiceRecorder`, `VoicePlayer`, `SpeechOutput`, WAV, pause detection | `data`, `data.settings` |
| `library` | The Library page's domain (docs/design/rag.md): `EmbedderHost` (the embedder beside the chat model), `LibraryRepository` over `llamabro-rag`, `TextImport` | `data`, `data.settings`, `models` |
| `chat` | `ChatEngine`, `ModelHost`, history, limits, sampling, `Think`, the reply draft, `BackgroundRelease` | `data`, `models`, `audio` |
| `server` | Server mode: `ServerMode` (the SDK's server over a served model), its key, settings, request log, Wi-Fi addresses and thermal readings (`HostServedModels`, `ServerLog`, `NetworkState`, `Thermal`); `ServerService`, its foreground service, is in the root | `data`, `data.settings`, `models`, `audio`, `chat` |
| `voice` | Voice mode (`VoiceConversation`), `Dictation`, `ReadAloud`, captions, transcripts, `Steps` | `chat`, `audio`, `models`, `data` |
| `ui` | Screens and view models by feature (`ui.chat`, `ui.library`, `ui.models`, `ui.server`, `ui.settings`, `ui.shell`), `Screens`, the Markdown parser; domain enums (`Theme`, `Think`, `VoiceStage`) are mapped to the design system's at this edge | all, and `designsystem` |
| root | `DemoApp`, `MainActivity`, `ReplyService`, `AppContainer`, `ContainerFactory`: the Android entry points and the composition root | all |

The design system (`:demo:designsystem`) knows no domain type, and no domain package knows it.

## 4. The experience

First run is no longer a screen of its own: it is the Models page's empty state, in §4.3 (D130). §4.1 is left
unused so that the other sections keep their numbers.

### 4.2 Two layouts

Chosen in Settings, Appearance, each shown as a small preview. Sidebar is the default. Switching applies at once with a short crossfade, keeps the open chat, and leaves chats, models and settings the same. The bubbles belong to Chat list and the open page to Sidebar; there is no separate message-style switch. Search covers chat titles and message text. There are no unread counts, ticks or presence indicators, because a local model is always there.

In both, every page runs edge to edge and scrolls on under floating bars (D148): the top bar, the message bar, the
search fields of Models and Chats (the blur under those two starts to ease out 36 dp above the list's resting top, D222), the drawer's head and foot, and Chat list's tabs, a raised pill. Each icon action
on a top bar is its own raised circle, the model switcher a raised pill, over the page blurred and veiled, fading out past the bar.

**Sidebar.**

- Home is a new chat. The drawer (D126, "Quiet list") lies still on its own slightly lighter ground while the chat slides right off it and dims (D148), a tap on the dimmed chat or Back closes it, and its head is as tall as the top bar (`DemoSize.topBar`, 64 dp) so the two titles share a line (D145). It reads top to bottom:
  - **Head**: the app's name, "Llama Bro", in the serif (`sidebarTitle`, 22 sp Regular) on a 24 dp inset, with New chat (Material's `add_comment`, in the ink) as a 48 dp icon at its end.
  - **Search**: "Search chats", 16 dp from the sides and 12 dp under the name. It filters the history by title and message text and says "No chats match." when nothing does.
  - **Chats grouped by date** (Today, This week, Earlier). A group's label is quiet (13 sp, soft, sentence case), 24 dp under the group above (8 dp under the search for the first) and close on its rows.
  - **A chat** is one line, at least 48 dp tall: the title (15 sp Regular, `rowLine`, ellipsized) and the chat's time at the end (12 sp, soft: the time today, the weekday this week, else the date). The row is 12 dp inside and 12 dp from the drawer's edges, so the labels and the titles start on one 24 dp line. The open chat lies on the soft accent fill with 12 dp corners, no outline and no tick. Long press opens the chat's actions: Rename, and Delete, which asks in its own row.
  - **No chats at all**: the head, the search and the foot stay, and "No chats yet. Start one." stands where the list would be.
  - **Foot**, under a hairline: four labelled 48 dp rows, Models (its icon, "Models", and soft at the end "N on this phone", or "N downloading" while none is on the phone and some are arriving; the Library's embedder is never counted, D222), Library (Material's `library_books`), Server (its `Serve` icon and "Serving" soft at the end while the phone serves or loads a model) and Settings. At a large font a row's note is under its name, which is never cut, and the row grows.
  - **Screen reader**: each place is one button, "Models, 2 on this phone" (or "Models" before the library is read), "Library", "Server" and "Settings". The drawer is one traversal group with the head and the foot first, so they are reached before the chats.
- A new chat opens with the default model: the last model used, unless one was pinned with "Use for new chats". An empty chat shows the small logo (D161), "What's on your mind?" and starter chips.
- A chat exists once its first message is stored (D220). A draft, a picture, a recording, a chosen model, "Use my
  library", and voice mode with nothing said leave no row in the list. The model and "Use my library" chosen before then
  are kept with the draft if the process dies. In both layouts:
  - **Before the first message**, the title bar shows the model's name.
  - **From the first message**, the list and the title bar show its first line, or "Voice message" or "Image", over the
    model's name in the bar.
  - **After a finished reply**, the model writes a title, which replaces those words in place. The chat doesn't move in
    the list. Nothing marks the wait, a title that doesn't come changes nothing, and neither is announced.
  - **A renamed chat** keeps the person's title, even when they saved the same words.
- Tapping the model's name in the top bar opens the model switcher: the models on the phone as the Models page's rows
  (§4.3) with a radio mark before each, chosen on the chat's model, "Default" on the one for new chats as line 2's small soft mark, the fit as
  its symbol, an info action beside the symbol that opens the model's card, and **Get more models** at the end. A tap
  switches the chat's model; a long press sets "Use for new chats". A new chat with no model chosen is titled "Choose a
  model". Switching mid-chat keeps the conversation and adds a quiet "Switched to <Name>" divider.
- A stored chat's top bar ends with ⋮, "Chat options" to a screen reader, after New chat (D224). It opens the same
  sheet, titled with the chat's name over Rename and Delete, as a long press on the chat in either layout's list. Delete's row, a bin and the word in the danger
  ink, turns into Delete “<title>”? over "Its messages go, with any photos and recordings in them.", with Cancel and a
  filled danger Delete. There is no undo. The filled Delete
  ignores touch for a double tap's length after the question appears. Deleting the open chat shows a new chat in its
  place. What is under it stays as it was, and Back never reaches a deleted chat. A chat that isn't stored has no menu.
- Sent messages are in a soft neutral bubble on the right; the model writes on the page, full width, with its small actions under the reply.

**Chat list.**

- Home is the list of chats, newest first, under a sans "Chats" title and a search box. A row shows an avatar with the model's initial, the title, the time or day, and the last message prefixed by its sender.
- New chat is a floating button. Bottom tabs hold Chats, Models, Library, Server and Settings. They switch between their pages, and Back from any of them is the list (D224), unless the page was opened from a chat, as "Get more" opens Models: then Back is that chat. Library and Server are tabs of their own, so their pages have no back arrow there.
- A conversation screen has a back arrow, the avatar, the title and the model's name under it (tap to switch), then ⋮ as in Sidebar once the chat is stored. Both sides are in bubbles, the model's on a raised surface; the time is at the end of yours and at the start of the model's, with the speed after it (D229), and quiet day labels separate days. Back from a chat reached after a layout switch goes to the list.

**Library** (docs/design/rag.md; `library`, `ui.library`, D219). The person's documents, indexed on the phone for search and used by a chat that has "Use my library" on. The drawer's Library row and the Library tab open it. The page is one grammar: a section label, then a card of rows, each with a 24 dp slot (a glyph, or a progress ring while something is under way), its title over a muted line, and at most one control at the end; dividers start on the text and labels on the glyph (§8.9). Top to bottom, in a fixed order: the search field, Documents (the passage count its note) or "How it works" while there are none, Search index (the embedder's card), one note, and in the bar the page's one primary, always the next step, with a muted reason above it when it is off. The page scrolls clear of the bar. It reads the library once; nothing shows before.

- **Search index** is the embedder's card, `ggml-org/bge-small-en-v1.5-Q8_0-GGUF:Q8_0` (the catalog's one suggested embedder, pinned in `demo/catalog/pin.md`; hidden from Models). Not on the phone: "Needed to index and search · 36 MB", and the bar says "Get BGE Small · 36 MB". Waiting, arriving, paused or stopped: the row every download has (D228), whose ring pauses, resumes or tries again and whose ✕ cancels it, or asks first when it has stopped; a stop that fails says so. Its question goes when the download is no longer stopped, so it never becomes the question about removing BGE Small. The bar is "Add a document", off, "You can add documents once BGE Small is here." On the phone: "On this phone · 36 MB" and "Remove", a text action in the danger ink, which asks in place ("Your documents stay, but you can't search or add to them until you get BGE Small again.") and is offered only while nothing holds the embedder in memory: no import, rebuild, search or chat turn (`EmbedderHost.inUse`); removing it is one operation of the host's (`removing`), which refuses while a use holds it and lets no use take it until the file is gone. While the fit is read: "Checking it fits in memory.", and adding stays on, since the import checks the fit itself.
- **Doesn't fit** (`estimateFit` says it won't load): the card names the cause and a second row offers the one fix that matches it. The chat model is in memory: "Needs 44 MB of memory, and 30 MB is free beside Qwen3.5 0.8B.", and a row "Qwen3.5 0.8B is in memory", "The next chat loads it again.", with the text action "Unload" (while a reply holds it the row says so, with no action). If that model is also the default one, Unload ends in the next case: its room is kept for it, which is still too little. A cause that names a chat model is shown only while that model is in memory: once it is unloaded, or another loads, the card says "Checking it fits in memory." with no Unload, and the bar is off ("Checking that BGE Small fits in memory."), until the new answer comes. No chat model in memory, room kept for the default model: "Needs 44 MB of memory. With room kept for Qwen3.5 0.8B, 1 MB is left.", with the row "Change the default model", which opens Settings › Default model. No default model: "Needs 44 MB of memory, and 1 MB is free.", and nothing to offer. The bar is off: "Adding needs room in memory for BGE Small." The fit is asked again when the chat model, the default model, the embedder in memory or the chip changes, and when a chat model's close has returned (`ModelHost.closes`; the SDK's `estimateFit` then waits for the memory to come back, F124). A refusal from an import, a search or a rebuild only asks again, and says nothing about the fit: the newest ask's answer stands, and an ask still running when a newer one starts is dropped. A load that fails also asks again, after the native load has returned. The refused search says "Couldn't search your documents. Not enough memory for BGE Small." with "Try again", and a refused rebuild "Couldn't rebuild the index." with the same reason; if the new ask says there is no room, the card and its fix replace the search's notice. Nothing is retried by itself.
- **Add a document** opens the system's file picker for PDF, text and Markdown, several files at once (`application/pdf`, `text/*`, and `application/octet-stream` by its name). The copy says "PDF, text or Markdown, up to 8 MB"; for a PDF the limit is on its text (D225). The title is the file's name without its extension; the id is a hash of the file's URI, so adding the same file again replaces it. The repository runs one import at a time and queues the rest in the order picked; Add stays on meanwhile.
- **Documents**: a row each, a glyph, the title over "Markdown · 6 passages" or "PDF · 12 pages · 48 passages" (the kind from the file's extension), and a delete glyph that asks in place ("Remove <title>?", "Its passages leave the library. Your file stays where it is.", Cancel and a filled danger Remove). A tap on the words opens the document's kept text in a sheet, as Markdown in a reader's type (only the start of a long text, which the sheet says: the first 20,000 characters, cut at a line's end or at a space only where that keeps most of them, and never between the halves of a character; the text is read only that far). A document with no delete glyph is one the library can't take a write for now (it is being rebuilt, another embedder built it, or the embedder isn't on hand).
- **Adding** shows after the documents: a ring, the file's name without its extension over "Reading" ("Reading page 3 of 12" for a PDF) and then "Indexing · 16 of 40 passages", and a ✕ named for the file ("Stop adding Flat inventory"), which turns into "Stopping" with no ✕ once the stop is accepted. Files waiting their turn show an empty ring and "Waiting", with the same ✕. A stop commits nothing of the document. Stopping and entering the last batch of passages are one decision on the running state: from the last batch on the document is being committed and the row has no ✕, and the commit and the text kept beside it finish whatever happens. Leaving the page changes nothing: the work is the app's, and a page that opens meanwhile shows it and can stop it.
- **Failed** adds are rows that stay until dismissed with their ✕: the file's own name over "Couldn't add." and a fixed sentence: "Only text, Markdown and PDF.", "It's larger than 8 MB.", "It has no text.", "It couldn't be opened.", a PDF's own (its text too large, perhaps a scan, protected, or a phone with no reader; D225), "The library is being rebuilt.", "Rebuild the index first.", "Not enough memory for BGE Small.", or "Something went wrong while indexing it." A file that fails leaves the others to go on, and every file that is refused for the same cause gets its own row. The rows are the repository's (`LibraryActivity.failures`), beside the queue, so a page left and reopened still shows them; they go with the process.
- **Another embedder built it**: the card says "Built by another embedder. Rebuild to search.", the note under it "Rebuilding indexes your 3 documents again with BGE Small. Nothing is deleted.", and the bar is "Rebuild the index". Rebuilding shows a ring in the card ("Rebuilding · 48 of 142 passages"); nothing is added or removed until it is done, and the bar says so ("You can add documents once the rebuild is done."). A rebuild is refused while an import runs or waits, and an import is refused while a rebuild runs.
- **Search**: the field ("Search your documents", or "Search" at large font) is drawn with documents and an embedder that is ready or being checked, and stays when the embedder has no room, where it shows the cause. Under it, "3 passages" and a card of results, each the document's title with the heading above the passage over its first two lines; a tap opens the passage in the source sheet (the same sheet as a chat's, without a citation number). While it runs the field's hairline sweeps; no match: "Nothing in your documents matches that."; a search that can't run says why, with "Try again" when asking again could work. Results are searched again when the library changes, and no search runs while the field is not drawn. Searching never waits for an import: it reads the library as of the last commit.
- The folder is `noBackupFilesDir/library`: the vectors can be rebuilt, so backups don't carry them, and the page says so. The embedder has its own host beside the chat's (`EmbedderHost`): it loads with `ModelTask.Embedding` under Settings › Processor's chip, after the fit check, and closes after 2 minutes unused (the library's index goes with it, and opens again on the next use).

**Server** (docs/design/server.md §3; `ui.server`). A mode the phone is in, beside Models and not a setting: the drawer's Server row (Sidebar) and the Server tab (Chat list) open one page whose state decides what it shows.

- **Off** names what serving is (plain HTTP on this Wi-Fi, a key only this page shows, keep the phone charging), lists the downloaded models to pick one, each with its quantisation and the one size Models says (the file and its image reader; the default model is chosen until the person picks), offers 1, 2 or 4 requests at once, and has Start serving in the bar at its foot. **Starting** shows the model in a card over the loading hairline; **Failed** says why and offers Try again.
- **Serving** lists each Wi-Fi address with Copy, the key hidden until Show (16 characters in four groups, `K7QM-4RTX-9HCD-2WNB`, a dot for each character while hidden and its dashes kept; Copy and the snippets use the groups too; no QR code, server.md §6), under its card the line "A new key disconnects the computers using this one." with New key as its text action (the key's row asks first), a Now group (Serving: the model; Active requests: "1 of 2 busy"; Last reply speed: the last request's tokens per second, or "No speed yet"; Throttling: the phone's thermal status in a word; before any request, Status: "No requests yet" in place of the speed) with the Docked view row, the connect snippets as tabs (curl, OpenAI Python, Claude Code, llama-chat; Copy copies them with the key in), and the newest 20 requests. Notices say when the phone has no Wi-Fi address or is not charging.
- **Docked view** (route `server/docked`, from the Docked view row; back or the end of serving returns to the page). Full screen under a top bar with Back. The speed leads: "Tokens per second" over the last finished request's figure, alone in `glanceLarge` (96 / 104 SemiBold), the scale's largest role. Under it (in a wide window, in the other half beside it), "Active requests" over "1 of 2" and "Throttling" over the Server page's word for it (None, Light, Moderate, Severe, Critical, Emergency, Shutdown), in `screenTitle`. Before any request it says "Status" over "No requests yet" in the figure's place. From the first request's start until one has written something, it says "Tokens per second" over "No speed yet". The figures are one group in the middle of the room between the top bar and the foot, and scroll where they don't fit there. The foot is pinned at the bottom: the last request, if there is one (method, path, status, time), and the first address in small muted text. At large font the two states stack, and a figure too wide for its place is drawn smaller, never cut. No key, so a glance or a photo of a docked phone shows none. While it is shown the window keeps the screen on and sets its brightness to 0.1; both are restored on leaving. It follows the app's theme: the brightness dims it, and a forced dark look would hide the status bar's icons, which follow the theme. The system bars stay (the app has no immersive helper).
- **Pairing** (server.md §6, D174). A laptop that opens the phone's address in its browser asks for the key, and the phone asks "Pair a computer?" in a dialog over the Server page or the docked view: the 4-digit code in `glance` (the page shows the same one), the address with the system and browser read from the user agent ("192.168.1.12 · Mac · Chrome"), Approve (primary) and Cancel (a link). One request shows at a time; others wait in line behind it. While the app is behind another, `ServerService` posts a high-importance "Pair a computer? Code 4821" notification on its own channel (Pairing requests) with the address and Approve and Deny actions, withdrawn when it is answered or the app comes to the front. Approve needs the phone unlocked (the action requires authentication from Android 12; below it, Approve opens the app); Deny works from the lock screen, which shows only "A device wants to pair", with no code or address. Deny, Back, a tap outside, and no answer within 2 minutes all deny.
- **Leaving the app** keeps serving under `ServerService`'s "Serving <model> on <URL>" notification with Stop (and a line when the phone isn't charging). Swiping the app away from Recents keeps serving too: the docked phone is a dedicated server, and Stop on the page or the notification ends it (D166), and unloads the model unless a chat turn is generating from it.
- **Deleting the served model** from the Models page asks "Stop serving <model> to remove it?" first, as the chat's switch does; Stop and remove stops serving, then removes it. A model that began to be served after the person agreed only to remove it isn't stopped.

Thinking folds, code, images, edit, regenerate, share, copy and the model divider work the same in both layouts.

### 4.3 Finding models and the library

One **Models** page (D116, D130) is the only place for models. It opens from the sidebar's Models row (D126), the
chat list's Models tab and the switcher's "Get more models", and a fresh install starts on it. Design:
[models-page.md](models-page.md) and, for search's paging and filters, [models-search.md](models-search.md); the
departures made while building are D117-D129. It shows what the phone already knows from its first frame (Room), and
a fresh answer from Hugging Face changes words in place, never the layout (F177).

- **A fresh install** (first run). While first run hasn't been seen and no chat model is on the phone, the app starts on Models, in either layout;
  a model that can't chat is listed there and can be removed. An introduction stands at the top of the list, "Pick a model to talk to. It runs on this phone,
  private and offline.", with **What's a model?**: two plain lines and the five fit symbols with their words. The first
  Get of a chat model then starts the download and opens a new chat on that model at once (not stored until its first message, D220), and first run is seen; searching doesn't
  mark it seen, and every later Get stays on the page. In that chat the download is a ring with a percentage beside the
  model's name in the top bar (D50), or, at a large font, in a strip under it ("Downloading · 42%") that opens the
  model switcher, the bar's title then the model's name alone (D224); the first message can be typed now and is held until the model is ready ("<Name>
  will answer the moment it's here"); leaving the app keeps the download going, with a notification. While the model
  loads, a fine accent line under the top bar fills with the SDK's load progress (a sweep before the first report, no
  spinner and no number, still with animations off); then the held message is answered.
- **Browse**, top to bottom: the title "Models" (after Back when something is under it; else on the gutter,
  in search too, with Settings at the bar's end in Sidebar; D222), the intro on a fresh install, the search field, then the downloads' strip (D226), **On this phone** (its note is the storage, "6.1 GB · 120 GB free";
  none with no models) and what the catalog offers (D226): its models (Qwen3.5 0.8B, Gemma 3 4B, Qwen3.5 4B, Llama 3.2
  3B, Qwen3.5 9B, LFM3 Omni 2B) that aren't taken, best first, each by what it is best for, under **Add one for…**, and
  those too big here in a fold. A phone with no model has a **Pick for this phone** first, then **Or pick by what you
  want**. When none runs great or well, the pick is the smallest, and one line says the phone is short on memory. The Library's embedder is
  in no group and no search result; other embedding models are (D222). With nothing listed on the phone, "No chat
  models on this phone yet." Labels are quiet and in sentence case. An empty group
  is hidden. A failed remove or cancel is one plain line under the field, closed by its own OK.
- **Search** starts the moment the field is focused, before any typing, in place on the same list: the intro folds
  away, recent searches show as chips while the field is empty, and browse's downloads and models on the phone stay under the same
  labels, narrowed to the query as it is typed. Every catalog model whose name matches, whatever its fit, is under
  **From the catalog**, since only models that run well here are "suggested for this phone" (D222). After two characters
  and 350 ms, Hugging Face is asked; its rows come under **From Hugging Face**, a page at a time in the Hub's order,
  hiding gated repos, sized to fit this phone by default (F176), and the next page loads near the end (D127). The
  field's own bottom edge is the one loading line. A failure, offline or no match is one plain line under that label
  with its action inline, the local matches staying above it; a next page that fails says "Couldn't load more." with
  Try again. The field's filter action opens a plain sheet of sort, size and "Sees images", applied at once, with Reset at its end (off at the defaults), closed by a drag, the scrim or Back; a dot on
  it, and one line under the label naming the changed filters with Reset, say when they aren't the defaults (D128).
  Back, or clearing and leaving the field, returns to browse at the list's top. On a fresh install there is no Back in
  the bar: the system's Back leaves search, and so does the field's clear ✕. Results are models, not
  repositories: uploads of one model collapse into one row, and a Hub row for a model listed above is left out.
- **One row** (`ModelRow`, D123) for every model: the name (16 sp Regular, in the ink, never the first thing cut) over
  one muted line, "maker · size" and the capability icons (light outline, soft, no words: Thinks, Talks, Sees images,
  Writes code), then, quietest, a Hub row's downloads ("· 1.2M downloads") and a state's small soft mark ("· Default",
  "· On phone"); the fit symbol is centred on the right. The size is what the download takes, the model file and its
  image reader, one size everywhere, in MB under a gigabyte ("739 MB"); a Hub row's is "about 3.4 GB", guessed from its
  parameter count (F175), until a card has read its files. A count ten times from the one in the name is another
  file's (F176): that row shows no size and no fit until then (D222). A download adds a footer, the ring panel at row size (below). A model on the phone swipes to
  remove, after asking. A row moves with its state as one animated item (Suggested to Downloading to On this phone).
  At font scale 1.3 and up the fit symbol moves under the name and the icons and marks take their own line.
- **The fit symbol** (D116, D101): `sprint` runs great, `directions_run` runs well, `elderly` is slow here, a kneeling
  figure is too big, `block` can't chat. A 20 dp box, reserved, growing with the font to 32 dp; the words are its
  content description and long-press tooltip, and no Models row shows them as text. One function gives every fit
  (`Fits.quick`: the whole size for memory, the model file's active share for speed), so a model's row, switcher row
  and card agree, one fit per file (D121).
- **Can't chat**: a model with no chat template, or an embedding or reranking model, shows the no-entry symbol, no
  capability icons and its name in the ink. Its card says why in its state line and offers no Get; on the phone it
  offers Remove, except the Library's embedder, which only the Library removes.
- **The model card** opens from any row, the same sheet for every model, drawn once every local read has answered so
  its first frame is final (D118). It opens at its compact height (560 dp, or its full height where that is less) whatever its content, and
  grows to the status bar's edge only when scrolled or pulled up, or when "Another size" needs the room (D119, D121).
  Top to bottom, each part in the same place in every state:
  - the name in the sheet title's serif (22 sp SemiBold) with "Open on Hugging Face" at the end of its row (Back is
    above it on a card a link opened), and one quiet line: the maker, the capability icons and the fit symbol;
  - the state line, muted: "Not on this phone", "On this phone · 3.4 GB" (with the quant in Advanced, or when the
    phone has several sizes) or "Not for chat: this is an embedding model"; none while a download runs, as the foot says it;
  - the size choice, Basic or Advanced, when getting is possible. **Basic**: **Smaller**, **Recommended** (preselected)
    and **Best quality**, each with its size under the title ("3.4 GB") and no quant name, its fit symbol and a radio
    mark; Recommended is Q4_K_M where it exists, else UD-Q4_K_XL, else the largest Q4; Smaller is the largest file under
    75% of Recommended; Best quality is Q8_0, else Q6_K, else the largest; a tier the upload lacks stays, disabled, "Not
    in this upload". **Advanced**: every quant in the sheet's one scroll, its fit column titled "Runs here",
    the quant, its size and its fit symbol on one line, "Recommended" and "On phone" as words under it, and the image reader as one flat row, "Included". A size on
    the phone shows its own size and can't be picked. Offline, a catalog model's own file is its Recommended tier and
    the others say "Needs the network", with one notice and Try again;
  - after a larger gap, the model's page: a quiet "About", then the original model's Hugging Face page (the base
    model's `README.md`, else the repository's own) without its front matter, muted and small, its headings soft, its
    note boxes, badge rows and link-only lines left out, and its source at the end ("Source: owner/repo"). Images are
    dropped; tables span the width and scroll sideways. Nothing shows while it is unknown;
  - the pinned foot, the page scrolling under it, one button tall except on the phone: **Get** with the size ("Get ·
    3.4 GB · about 8 min", and in Advanced "Get Q4_K_M · 3.4 GB · about 8 min"); during a download, the **ring panel**: the progress as a ring around Pause (Resume when
    paused, an hourglass while waiting, Try again when stopped), two lines ("Downloading · Q4_K_M" over "0.9 of 3.4 GB
    · 4 min left"; "Stopped" in the danger ink over the reason and the bytes kept) and a quiet ✕ that asks first past
    300 MB; on the phone, **Start a chat** across the
    foot over quiet text actions: **Another size**, which unfolds the choice with one line ("The 3.4 GB size is on
    this phone.", or in Advanced "Q4_K_M is already on this phone.") and Done, **Use for new chats** unless it is the
    default, and **Remove**, in the danger ink. Remove turns the foot into its question, with Cancel and a filled danger Remove, and Back
    cancels it. It names the size when the phone has several and deletes only that file; for the served model it is
    "Stop serving <model> to remove it?". A change of the foot's model clears the question (D222). A foot that changes kind fades through. At large font the foot grows
    rather than cut.
  - Smaller, Recommended and Best quality are only Basic's titles, and Basic names no quant. Advanced does, as do the
    ring panel and, when the phone has several sizes of the model, its state line and Remove's question, to tell the
    sizes apart. Every
    progress figure is one string in the total's unit ("0.9 of 3.4 GB", "35 of 740 MB").
- **Motion** (D119, D120): words that change in place fade through (out, then in), never crossfade; lists move exit,
  then place, then enter; a part that comes or goes folds with its height; screens fade through, sliding along one axis, forward from the end and back from the start (D160); every closing action
  slides the sheet down first. All instant with animations off.

### 4.4 Chat

- Messages with markdown, parsed as CommonMark with the GitHub tables, strikethrough and task lists, and footnotes (D74, D227): paragraphs, headings of every level, bold, italic and strikethrough with `*` or `_`, inline code, fenced and indented code, coloured in the languages it knows, with a copy button, nested ordered and bulleted lists, nested quotes, tables, horizontal rules, links and bare URLs, and backslash escapes. An image shows its alt text, HTML shows as typed, and maths is not rendered (it shows as typed). Only http, https and mailto links open; any other target shows as plain text. Copy, and stop. A stopped reply is kept and marked "Stopped". A reply that reaches its length limit is kept too: as the chat's last reply it shows "Stopped at the length limit." with **Continue**, which goes on writing the same reply; once the chat has moved on it is only marked (section 4.7).
- **Documents and images:** the **+** button opens "Add to your message": a photo or a document (D225). Photo stays visible for a model that cannot see images; using it shows the plain limit line that says so. Tapping a photo in a sent message opens it full-screen, where it zooms and pans, swipes to the message's other photos, and closes with a swipe down, the ✕ or back (section 8.10).
- **Voice messages** (D76), for a model that hears: with the text field empty, holding the mic in Send's slot records, and letting go sends if something was said (section 8.8, D192); the recording is sent as audio, so the model hears the words and the tone, with nothing transcribed. Photos already in the bar go with it. In the chat it is a sent-side bubble with play and pause and a waveform, under which its length is at the start and its time at the end (D229), and no Edit. A recording stops at 2 minutes (about 1,500 tokens, F152) and, when the screen is left, a call comes or the system takes the hold, waits in the bar for ✕ or ↑ (one still held when the limit or a call stops it is sent on release). A chat that moves to a model that can't hear sends a placeholder for each voice message, with a limit line offering a model that hears. Recordings are app-private and deleted with their chat.
- **Dictation** (D140, D193): a tap on the mic dictates. While dictating, the text area shows the words as they come
  over a strip of levels and the time, with ✕ in the + slot and ✓ in the mic's; ✓, or a pause of 1.5 s after speech,
  writes the words after what was typed. It also ends, writing what was said, at 2 minutes or when the microphone is
  taken, and after 10 s with nothing said it ends and writes nothing. Once
  listening has ended, "Writing it down" takes the place of the time, or of the words when there are none yet; ✓ is quiet until
  dictation listens. The flow is upstream's web client's (live text, a piece at each
  pause, or pieces over `transcribe`, then one pass over the whole recording). Settings › Voice sets its language.
- **Read aloud** (D141): on a model that speaks, a typed reply's speaker action reads it in the chosen voice; a second
  tap stops it.
- **Edit and regenerate:** edit a sent message to cut the chat back to it and send again, or ask for a new answer. Copy, share and regenerate show under the latest reply only.
- **Share a reply** as a tidy image card with the reply, the model's name and its speed.
- **Speed and the rest of what was measured:** behind the info icon among a reply's actions, in a "Reply details" sheet: the model, the chip it ran on, the speed ("38 words/s · 14.2 tokens/s", words being tokens times 0.75), the reply's and the prompt's tokens (with what came from the cache), how fast the prompt was read, how long it thought, and how many MTP drafts were kept. Each line shows only when it's known. The actions themselves (copy, share, regenerate, details) are 18 dp glyphs in 48 dp targets.
- **Scrolling:** the list keeps a streaming reply's newest text in view while the reader is at its end. Scrolling up, even within a reply taller than the screen, stops that and shows a **back to the latest message** button; the button, scrolling back to the very end, or sending a message follows the reply again.
- **Custom instructions** (Settings) become the system prompt of every chat; with none, no system prompt is sent.
- **What the model can do, before it loads** (D155): the Think chip, photos and the mic show from the model's header,
  read once it is on the phone (its template; its projector's vision and audio flags), so a new chat on a model found
  in search shows them before its first send. The load corrects them: a model whose load says it can't think loses
  the chip, and its turn sends no reasoning settings. A Think level chosen before the load is the one the turn uses.
  Without a header's word the catalog's stands for any quant of its repo, else nothing shows until the load. The
  chosen Think level now carries across model switches; a model that can't think shows no chip and its turns send no
  reasoning settings.

### 4.5 Settings

Appearance (Layout with previews; Theme: System, Light, Dark; Glass, kept: D152, D229: a tab for each kind, Buttons, Fields, Sheets and Bars, with its blur, tint amount, colour split and refraction as percentages of their ranges, only those this phone draws, and its own Reset, over a bar that says it is a sample, with a button, a field and a sheet, under which the page's last section, "Behind the glass", scrolls: colours, text and the colours again), Custom instructions (Save is off until something changes), Default model ("Automatic", then the chat models on the phone; a pinned one that is gone has a card of its own between them, chosen, off but at full strength, and "Not on this phone"), a Hugging Face token (optional, for gated models; a masked field that is never suggested or corrected, "Get a token on Hugging Face", which opens its token page in the browser, and Remove as a danger text action, which asks "Remove your Hugging Face token?" in place before anything goes), Inference (the context length, the reply length and each model's values: section 4.7), Processor (where models run: section 4.6), Memory (section 4.6), Voice (section 4.8) and About (versions, and the licences, each opening its whole text, kept in the app). A row whose page holds one choice, or two, says what is chosen ("Sidebar · System", "Last used", "Freed a minute after you leave"); for the token and the instructions, only whether there are any. Until that is read it says what its page is about, as the rows of pages with many choices always do; a pinned model or a chosen chip the phone doesn't have says so (D223). Settings and About are grouped cards (section 8). Options are grouped by what they change: Inference what the model reads and writes, Processor where it runs, Memory how long it stays (D157). There is no Storage row: the Models page is reached from the app's own navigation.

### 4.6 The model's memory

One model is in memory at a time, owned by the app, not by a chat: the first message loads it, a switch replaces it, and a chat that is left keeps it for the next (D56, D59). A model is never closed while a reply streams from it: each turn holds the model until it ends, so a message sent in another chat on another model waits behind the wake line until that reply ends, then its model replaces the one in memory and answers; nothing has to be sent again. Stop ends the wait; the model still changes once that reply ends. Until then Settings › Memory and the model sheet still show the model in memory. The person sees it and decides:

- **In memory now.** Settings › Memory, and the chat's model sheet under "In memory", show the loaded model ("Qwen3.5 4B", "2.8 GB · NPU · 16k context": the weights, the chip, and the context the SDK picked, in whole k rounded down; the context's memory comes on top of the size) with **Unload**. While a reply is being written the row says so instead: a reply is never cut off. Nothing loaded shows no row in the sheet, and "Nothing loaded" in Settings.
- **Runs on** (Settings › Processor, D157). Automatic (the default: "The fastest chip that can run the model", the SDK's `Auto`), NPU, GPU or CPU, each `Prefer(kind)`, so a chip that can't load the model falls back instead of failing (D72). A kind this phone doesn't have stays listed, off, as "Not on this phone"; chosen before, it stays marked, at full strength, and another can be picked (D223). Under the choice: "This phone has no NPU, so a model runs on the fastest chip that can run it." when the chip chosen is missing and no model is loaded for that choice; "Running on the CPU: the GPU couldn't load it." when the model was loaded for this choice and isn't on that chip; "Moves to the CPU after this reply." (or "… with the next message.") while the model in memory was loaded for an earlier choice (no line when it already runs on the chip chosen). A change frees a model loaded for another choice once no reply holds it, and the next message loads it on the new chip; a message sent while another reply is still being written shares the model in use. Under the choice: "Changing it reloads the model." Fit and speed estimates use the chosen chip when the phone has it.
- **Context length** (Settings › Inference, D157). How much of the chat the model sees at once (D78); the page says "Changing it reloads the model."
  - **Choices**: Automatic (the default: "The most that fits in memory, up to 16k", the SDK's `Auto`), 4k, 8k, 16k or 32k, each `UpTo(n)`. `UpTo(n)` is a ceiling the SDK still fits to free memory (and to the model's training context), never below 4k, so a choice never fails a load.
  - **Subtitles** give each in words ("About 3,000 words; the least memory" … "About 24,000 words, for long documents; the most memory").
  - **Under the choice**, while the model in memory was loaded at another length: "Reloads at 8k after this reply." (or "… with the next message."; for Automatic "Reloads at the most that fits …"). Otherwise: "How much of the chat the model sees at once. Each size is the most it gets: with less memory free, it gets less, down to 4k."
  - **A change reloads exactly as a chip change does** (D72): it frees a model loaded under another config once no reply holds it, a message sent beside another reply shares the model in use, and a chip or context change replaces the other's pending wait (the choice itself is always saved).
- **After you leave the app.** Free it after a minute (the default: a quick look at another app keeps it ready), after 5 minutes, or keep it until Android needs the memory. Under every choice Android's own signal frees it at once (`onTrimMemory` at `TRIM_MEMORY_BACKGROUND`, which comes when the app is pushed towards the cached list, not on every Home: F134).
- **A reply still being written** when the app leaves the screen goes on under a short foreground service: a "Writing a reply…" notification with Stop, gone when the reply ends. Android allows it a few minutes; when that runs out the reply stops as Stop would stop it, keeping what arrived. There is no notification for an idle model: a service that keeps gigabytes away from the low-memory killer would close other apps instead, and Android kills an idle background app regardless.

After the model is freed the next message loads it again behind the wake line, and the chat rebuilds its conversation from the stored messages (F133).

### 4.7 Inference: sampling and the reply's length

How a model picks its words starts from what its makers recommend and can be changed for the model or for one chat (D60):

- **Values.** Temperature, Top P, Top K, Min P and Presence penalty, each a row with one line on what it does, its slider, and its value, which a tap opens to type exactly, in a field that takes the slider's place (D223). Typed text keeps the slider's limits, two decimals at most and whole for Top K. It needn't be one of the slider's stops; anything else sets nothing and says why, and Top K refuses a point or a comma. Top K can be 0, which turns it off, and 0 shows as "Off". Values the hub recommends are sent as received (D79), except that one that isn't a finite number, or a Top K an Int can't hold, counts as no value. Past an end of the slider, a value shows as its real number with the thumb at that end. Nothing else: the repeat penalty (Qwen says to leave it), DRY, XTC and presets are left out.
- **Layers.** A suggested model starts from its card's values, which the catalog carries, per mode where the card
  differs (Qwen3.5 recommends other values when it thinks). Any other model starts from the hub's recommended sampling
  (D79): the GGUF file's own values, which are what llama.cpp applies at load, else the base model's
  `generation_config.json`; one set for both modes, shown as the model's default. A chat starts the lookup once its
  model is on the phone, not before: for a model not on the phone it would read the file's header over the network
  (D64). It runs in the background and never holds a turn: until it answers nothing is sent and the file's own values
  apply (F17). One that fails, or an answer given offline (the file's values alone, the base model not reachable), is
  asked again after five minutes; an answer given online is kept. Settings
  › Inference lists the models on the phone ("Model defaults", "2 values changed"); a model's page shows
  "Changed" under a value changed there, with its own **Reset**, and one line under them all says whose the rest are
  ("Values you haven't changed are the model's defaults."); a "Showing the values for" switch (Thinking / Not thinking)
  when its card has two sets, and **Reset to the model's defaults** once something changed. A change applies in both
  modes. In a chat, the model sheet's **This chat › Inference** opens the same rows under "Inference for this chat" at
  the chat's Think level, marked "Changed for this chat" (with Reset) or "The model's setting", with **Reset to the
  model's defaults** at its end, off when nothing has changed. The chat's value wins over
  the model's, the model's over the card's. A value nobody set is not sent, so a model file's own recommendation still
  applies. A chat with no message yet has no row: its values would have nothing to belong to.
- **The length limit.** Every reply has one unless the person removes it, its thinking and answer together. Settings › Inference › **Reply length** sets it for every model and chat, with no per-chat override (D78).

  | Choice | Limit |
  |---|---|
  | **Automatic** (the default) | About 2,000 tokens for the answer plus the Think level's budget (table in section 7.2) |
  | **Short** | 1,024 tokens, shown as "About 750 words, thinking included" |
  | **Long** | 8,192 tokens, shown as "About 6,000 words, thinking included" |
  | **No limit** | "Until the model stops or the context is full": no `max_tokens` is sent |

  - Short and Long replace the level's total and leave its thinking budget as it is, so a Short reply at Balanced or Deep can stop while it still thinks.
  - Note under the group: "For every model and chat. A reply that reaches its length stops, and Continue goes on, unless the chat has filled the context."
  - A small model that loops ends at the limit instead of running until Stop (F113); No limit gives that guard up on purpose.
  - **At the limit** the reply is kept with "Stopped at the length limit." and **Continue** sends the chat with that reply last, so llama-server goes on writing it, from inside its thinking if it was cut there (F137). It can be cut and continued again.
  - **When the chat filled the context** (prompt and reply reach the loaded context) there is no room to continue: the reply ends failed with "This chat is longer than {model} can hold." and **Start a new chat**, keeping what it wrote.

### 4.8 Voice mode

A spoken conversation with a model that talks (D95, D100). The previous context of the chat is not given to the spoken conversation: upstream's realtime conversation takes the person's text but not the model's earlier replies, so each time voice mode opens (and after leaving the screen), the model starts the conversation afresh, while the chat keeps every turn. A chat that already has messages says so quietly above the words: "Voice starts fresh: it doesn't see the messages above." The typed chat afterwards sees every voice turn, since it is rebuilt from the stored messages. The voice mode holds the model as a reply does, so it is never freed under a conversation; leaving the screen lets it go.

- **Getting there.** For a model that speaks, an empty message bar puts the voice button (Material's `graphic_eq`) in Send's slot, filled with the accent (D125), and the voice-message mic (D76) sits just before it. Typing turns the slot back into Send. The app learns that a model speaks from `ModelInfo.voices` when it loads and remembers that for its next load, as it does for hearing.
- **The voice view.** Full screen over the chat. A top bar with a close at the start and the model's name and voice centred (`label` over `bodySmall`), at least 64 dp and taller when a larger font needs it. The logo at the voice view's size in the portrait column (D161), 152 dp, with one muted `label` line under it, centred and a polite live region: "Starting" (the model loads, or the mic was just turned on and the ear is opening), "Listening", "Thinking", "Speaking", or, with the microphone off, "Muted", "Muted: nothing said for 2 minutes" (the minutes are the ear's limit), "Muted: too noisy to hear you" or "Not listening" (the microphone or the session failed; a limit line says why). The logo's place depends on the window and the font alone, never on the state: 0.3 of the column's room around it, or higher when the worst case under it (a two-line note, the question, five lines of the reply, the tallest hint) wouldn't fit. What the state brings (a notice, a longer line, a larger font) is taken from the reply first, in whole lines; when even that isn't enough the column scrolls, and nothing is drawn over anything else. Under the line, centred: the quiet note (that voice mode starts fresh), the person's last words pinned as one muted `bodyMedium` line, cut at whole words from its start after an ellipsis when long, and the reply's caption in `voiceCaption` (at most 1.5 times the font), its last sentence in ink and the older ones muted, scrolled to its end and shown in whole lines only, starting at a sentence's start where that leaves three lines or more, its first line fading in whole once it has scrolled. A `section` gap separates the words from what is under them. At the bottom, the microphone toggle, centred: an 80 dp circle, on with the accent fill and the on-accent mic, muted with the tonal `hairline` fill (what the system uses for off, as the composer's Think and plus) and the slashed mic (Material's `mic_off`) in the ink; while a turn is being heard, a halo of the accent at 10% shows 16 dp around it. A hint under it says what to do now, in `bodySmall`, muted, wrapping at a large font: "Listening starts in a moment", "Talk, then pause to send", "Pause to send" (a turn has started), "Tap the llama to stop" (while the model thinks, and while it speaks with the mic off), "Talk or tap the llama to interrupt" (speaking, mic on), "Tap the mic to talk" (muted). A limit line (a notice) sits above the toggle and takes the hint's place but not its room: every hint is laid out one on another, so the toggle is in the same place in every state. A phone on its side (a window under 480 dp tall, `DemoSize.voiceTwoPaneHeight`) puts the logo and its line in the start two fifths and the words, the toggle and the hint in the end three fifths, as one block centred in its height (D191).
- **Talking.** One microphone, on when voice mode opens (D191). On, voice mode listens by itself (D147): 250 ms of speech starts a turn and 900 ms of quiet after it sends it; while a reply plays it listens under it, and speech well over the reply's echo (400 ms, after a 600 ms warm-up) stops the reply and becomes the next turn. Muted, the microphone is closed (the status bar's mic dot goes) and nothing is heard. A tap on the toggle switches it; it is kept across leaving the screen. Muting during a turn sends what was already heard as speech (300 ms), since upstream keeps audio appended to its conversation (F194), and drops a turn not yet confirmed; a reply in flight plays on; unmuting under a reply arms talking over it. Voice mode mutes itself, and says why, after two minutes with no turn, three turns of noise in a row, or a microphone lost to another app or a call, or a session that fails to open; the next tap on the mic, or the limit line's Retry, tries again. The app detects turns itself, as upstream's realtime conversation still has no turn detection (`turn_detection` is null at b12653); tuning is in [hands-free-tuning.md](./hands-free-tuning.md). The logo is a button while the model thinks or speaks: a tap ends the reply where it is (one not yet started is cancelled as it starts). Close ends voice mode and returns to the chat.
- **The logo in each state.** Starting: the glow breathes, as the model loads. Listening: it swells with the voice's level and a warm amber glow behind it brightens with the voice, eased so it never flickers. Thinking (about 0.3 s, F170): that glow breathes. Speaking: it moves with the reply's speech. Muted: still, with no glow, so that the logo alone reads as not hearing. It is a button only while thinking or speaking (no ripple: it is the brand mark; the reply stopping is the feedback), and decoration to a screen reader at other times. With animations off it holds still in every state, and the state line carries the meaning.
- **What is saved.** Nothing until something is said: a new chat is created with the first row voice mode stores (D220). Each turn is an ordinary message: the person's as a voice bubble (D76) with its caption under it in muted `bodyMedium` when captions are on, the reply as its text with a speaker action among its actions that replays its speech. The chat goes on by typing.
- **Settings.** Settings › Voice opens with what talking does: a pause of about a second sends and talking over a reply stops it, and on the speaker a loud reply can stop itself while headphones avoid that (D147's limits, said plainly; no choice, D191). Then one level of sections, each a label over a card (D217, D223): "Reply voice", "Captions", then "Dictation" (the message bar's language). "Reply voice" is the voice, from the model's list (the first by default), or "No voices yet" and how to get them; "Captions" is a switch for captions of the person's words (on by default; they load the model with two slots, D99; changing it reloads the model). The spoken language is English (D189). The built-in instruction, the model card's voice-chat prompt and a conversational line, comes first, the custom instructions after it (F166, D189).
- **Leaving.** Home, a call or the lock stops recording and playback and closes the session; the microphone's on or off is kept, and coming back listens again if it was on (muted stays muted, with no session until it is unmuted, D191). Replies play as a call's voice, so the phone's echo cancellation can take them out of the microphone under them: to the speaker or the connected headset; the mic uses the voice-communication source.

## 5. Model naming

A model has one name, its own, on every surface that names it: Models, the model card, the switcher, Default model, the chat's top bar, the dividers and the notifications ("Qwen3.5 0.8B", "Gemma 3 4B", "Qwen3.5 4B"). Another file of the same repository in another size keeps the name; its size says which. The library lists one entry per downloaded file. Decided (2026-11-12, D50).

The suggested models (the catalog also pins file sizes and a maker; the plain line each once carried is gone, since D116 shows the model's own page instead):

| Model | Thinks | Sees images | Talks |
| --- | --- | --- | --- |
| Qwen3.5 0.8B | yes | yes | no |
| Gemma 3 4B | no | yes | no |
| Qwen3.5 4B | yes | yes | no |
| Llama 3.2 3B | no | no | no |
| Qwen3.5 9B | yes | yes | no |
| LFM3 Omni 2B | no | no | yes |

A catalog entry is keyed by repository and quantisation, but its name applies to every upload of that repository, so a size the picker recommends instead of the catalog's own file is not listed under a second name (F112). Search rows that are not in the catalog take their name from the repository and a plain line from the parameter count in the name: under 1.5B "Tiny and quick, for everyday questions", under 5B "Balanced, a good all-rounder", under 10B "Smarter, but heavy for a phone", otherwise "Needs a computer, not a phone", and "A model from <author>" when the size is unknown.

## 6. Downloads

- Each download is the SDK's WorkManager job (`llamabro-hub-work`) with a foreground notification showing progress,
  "Downloading Qwen3.5 0.8B" over the size, time left and Cancel, and "Downloaded" or "Download failed" at its end. One
  download runs at a time, one file at a time within it (D44, F89): a second Get waits in the app's queue and starts
  when the work of the one before ends, whether it completed, was paused or cancelled (in the app or from the
  notification), or failed for good; a try the worker retries keeps its place. One stopped from the notification or
  given up by the worker reads Paused, and only Resume or Retry starts it again. The queue is rebuilt at start from the
  pending downloads and WorkManager's work, so it carries on after a restart; a download the person paused stays paused,
  and one paused before it started reads Paused with Resume. The Hub checks every file's SHA-256 before it enters the
  cache and re-hashes a resumed partial (D40, D47). The library lists a model once every one of its files is on the
  phone (`hub.source` reads it from disk); a model whose image reader is still arriving stays under Downloading.
- Progress shows on the model's row in Models wherever the download was started (a thin bar and the percentage, or Queued, or Paused), under Downloading (megabytes done of total, speed, time left, Pause and cancel), in the chat's top bar beside the model's name, and as a notification outside the app. Cancel deletes the partial; Pause keeps it.
- The estimated time on a button is the size divided by 8 MB/s, rounded up to minutes ("about 3 min", "under a minute"); the real download measured about 10 MB/s on Wi-Fi (F93).
- A failed download becomes a plain line with an action (section 9); saving a token restarts the downloads refused for want of one, also after the app was restarted (the refusal is remembered).

## 7. Fit labels and Think levels

### 7.1 Fit

Every model, size and file is shown with one fit word, coloured, never a card tint.

- **Memory** is a formula, the same everywhere: lists, the model card for every size and quant, the switcher (D101). A model may use half the phone's total RAM, read once from the SDK's CPU device (`devices()`, its `memoryTotal`); against that budget the app sets the model file plus its encoder (mmproj), what is downloaded and later held in memory. Nothing reads free memory and nothing reads GGUF headers over the network, so a model's label doesn't move between two looks. The encoder's size comes from the catalog for a model it knows and otherwise from the Hub's listing (`Quantization.encoderBytes`, the encoder the Hub fetches with that quant). The catalog's suggestions ship with their sizes, so the first screen needs no network.
- **Context room** is the headroom left in the budget after the model and its encoder: at least 1.5 GiB is large, at least 0.5 GiB normal, anything above zero small, none when they do not fit.
- **Speed** cannot be measured before a download. Decoding is memory-bound, so tokens per second is about a constant per chip divided by the model's size in bytes, with constants taken from measurements on the test phone: 42e9 for the NPU, 26e9 for the GPU, 30e9 for the CPU (F67, F78, F27).
- **Words:** **Runs great** (large room and at least 20 tokens a second), **Runs well**, **Slow here** (small room or under 8 tokens a second), **Too big** (does not fit).

### 7.2 Think levels

The **Think** lightbulb appears in the message bar only for a model that can think: a suggested model (any quant of its repo) says so, else the chat template reports reasoning effort, else it mentions `enable_thinking` or `<think>` (F97). Before a load the template is the header's, after it the loaded model's (section 4.4, D155). It opens a menu of four levels:

| Level | What the request sends | The reply's length limit |
|---|---|---|
| Off | thinking disabled | 2,048 tokens |
| Quick | thinking enabled with a budget of 512 tokens | 2,560 |
| Balanced | thinking enabled with a budget of 2,048 tokens | 4,096 |
| Deep | thinking enabled, no budget | 8,192 |

The budget covers the reasoning only; the limit covers the whole reply (section 4.7). These limits are the Automatic reply length; Short, Long and No limit in Settings › Inference replace the total and keep the budget (D78). A model that can't think has Off's limit. A reply shows "Thought for 4 s" folded, and while thinking, the live thoughts can be opened. The bulb's description says "Think" or "Think · Quick".

A small model can loop in its answer (F113). The model card's presence penalty makes it less likely, and the length limit ends it; Continue picks a reply up that was only long (D60).

## 8. Design system

The system lives in `demo/designsystem`. Its values are Material 3's wherever Material gives one, read from the Compose Material 3 1.4.0 token sources; where Material is silent (a composer, a bubble, section gaps) a value is marked chosen and follows what the leading chat apps do (D49, F116). Nothing in a screen may carry a number of its own; the build enforces it ([the design-system gates](../testing.md#the-design-system-gates-ds)). The design system was introduced because an audit found uneven gutters, gaps, type roles and states across screens (F109); this section is the result (D48).

### 8.1 Character

Calm, classy, a little alive. Depth and restraint over softness or loudness. A cool grey near-white in light mode and a near-black in dark mode, with no hue (D69, D125). Colour is kept for meaning and for one living moment, the orb. A classic serif, Source Serif 4, for hero moments, a sheet's title, a model card's name, the sidebar's title and a reply's text and headings; Figtree, a warm, open sans, everywhere else (D150). Soft shadows and generous but not floaty spacing. Motion only where it earns its place, quiet and quick (§8.11): sheets, the download ring, the wake-up hairline, the thinking fold, and in the chat what arrives, leaves or changes in place.

### 8.2 Type

Material 3 roles, a screen naming a role and never a size. Each role carries size, line height, weight, tracking and face; every line height is a multiple of 4. The sans is Figtree (SIL OFL, bundled as a variable font, `res/font/figtree.ttf`, with an entry for each weight a role uses), the serif Source Serif 4 (a variable font too, with its optical size set per cut), and code the system monospace (D150, in place of D125's Geist). The weight ladder has three rungs, 400, 500 and 600, and no role is set in another weight (D180): Regular for reading, Medium for a label or a row's title, SemiBold for a title, a card's name or a heading. Every face has an entry for each rung, so no weight is synthesised; `TypeScaleTest` checks it.

| Role | Size / line | Weight | Face | Use |
|---|---|---|---|---|
| `displayHero` | 28 / 36 | Medium | Serif | the empty-chat line |
| `sheetTitle` | 22 / 28 | SemiBold | Serif | a sheet's title (`SheetHeader`, D222): a model card's name, "Search filters", "Models", "Think before answering", "Inference for this chat", "Add to your message", a licence's, a document's, a passage's and, over its actions, a chat's; its row is 48 dp tall with or without an action |
| `sidebarTitle` | 22 / 28 | Regular | Serif | "Llama Bro" at the head of the sidebar (D126) |
| `screenTitle` | 18 / 24 | SemiBold | Figtree | every page's title in the top bar, "Chats" and "Models" (D150, D180) |
| `title` | 16 / 24 | Medium | Figtree | a row's or card's title, a model row's name, a button's label |
| `tableHeader` | 16 / 24 | SemiBold | Figtree | a table's header cells in a reply (D181) |
| `body` | 16 / 24 | Regular | Figtree | the user's messages, descriptions, field text |
| `rowLine` | 15 / 20 | Medium | Figtree | a one-line row of a long list, the sidebar's chats and places (D126) |
| `bodyMedium` | 14 / 20 | Regular | Figtree | a row's subtitle, a card's description, a state line |
| `quietLabel` | 13 / 20 | Medium | Figtree | the section label, in sentence case and the soft ink; a model page's headings and "About" (D123, D217) |
| `pageBody` | 13 / 24 | Regular | Figtree | a model's page under its card (D123) |
| `bodySmall` | 12 / 16 | Regular | Figtree | a reply's meta line, a row's second line, captions |
| `label` | 14 / 20 | Medium | Figtree | a button's or chip's text, a segment, a compact top-bar title, the model's name in voice mode |
| `labelSmall` | 12 / 16 | Medium | Figtree | a status pill, a selected tab's label, a code block's language |
| `voiceCaption` | 22 / 28 | Regular | Figtree | the reply's caption in voice mode, read at arm's length (D100) |
| `glance` | 64 / 72 | SemiBold | Figtree | a number read across a desk: the pairing code (docs/design/server.md §6) |
| `glanceLarge` | 96 / 104 | SemiBold | Figtree | a number read across a room: the docked view's speed, drawn smaller where it doesn't fit (docs/design/server.md §3) |
| `code` | 14 / 20 | Regular | Monospace | code blocks and inline code |

A reply's roles follow GitHub's heading ladder over the 17 sp running text (D181): headings are SemiBold, H1 to H3 in the serif's display cut (finer and tighter, as headings are set) and H4 to H6 in its text cut. H1 would be 2em, 34 sp, and is capped at the largest reading role (`displayHero`, 28 sp), for a 360 dp column.

| Role | Size / line | Weight | Face | Use |
|---|---|---|---|---|
| `replyBody` | 17 / 28 | Regular | serif, text cut | a reply's running text (D150) |
| `replyH1` | 28 / 36 | SemiBold | serif, display cut | H1 |
| `replyH2` | 24 / 32 | SemiBold | serif, display cut | H2 (1.5em) |
| `replyH3` | 21 / 28 | SemiBold | serif, display cut | H3 (1.25em) |
| `replyH4` | 17 / 28 | SemiBold | serif, text cut | H4 (1em) |
| `replyH5` | 15 / 24 | SemiBold | serif, text cut | H5 (.875em) |
| `replyH6` | 14 / 20 | SemiBold | serif, text cut | H6 (.85em), drawn muted |
| `replyInlineCode` | 0.85 em | the text's | Monospace | a span: 85% of the text around it |

The serif is for the hero roles (the empty-chat line and a sheet's title), a model card's name (D123), the sidebar's title (D126) and a reply's text and headings (D150); every screen title, row and label is Figtree. There is no role below 12 sp. Body text is 16 sp.

### 8.3 Spacing and the gutter

The grid is 4 dp for small things and 8 dp for layout. `DemoSpacing` is the one scale (D179), 4, 8, 12, 16, 24 and 32, with a name per use so that no screen picks a number; the layout primitives take a `Dp` from it:

| Name | dp | Meaning |
|---|---|---|
| `none` | 0 | no gap: the rows of a list that carry their own height |
| `inline` | 4 | inside one unit: a title to its subtitle, a message to its meta line, a label to its field |
| `block` | 8 | between blocks of one unit: paragraph, list or code block of one reply; under a section's label |
| `compact` | 12 | the vertical padding of a bubble, a list row and a dialog's button row, where 16 would look loose |
| `item` | 16 | between items of different units: two replies of one speaker, a card's inner padding |
| `section` | 24 | between sections, and between turns (user to model) |
| `hero` | 32 | around a hero or an empty state |
| `gutter` | 16 | the left and right edge of every screen, sheet, composer and banner (an edge, not a gap) |

Layout rules for gutters, gaps and section labels:

- **Gutter**: 16 dp everywhere, measured from the edge of a content column that is at most 640 dp wide and centred (Material's cap for a sheet), so a tablet does not stretch lines. Content with no left-aligned text (a segmented button) keeps the gutter.
- **Proximity**: related things are closer than unrelated ones, and the gap around a group exceeds the gap inside it.
- **Section label**: one look everywhere (D217), `quietLabel` in sentence case and the soft ink, never upper case; a table's column heads read the same.
  - It belongs to what follows it: 4 dp above its first row on a screen (8 dp on a sheet), with the previous section's last row 24 dp above the label.
  - It is inset by the 16 dp padding of the cards and rows under it, on every screen and every sheet, so it starts where their text starts, not on the gutter where their surface starts (D77). Where rows reach the edge themselves, as the drawer's chats do, that inset alone puts it on their text.
  - A label with an action is the action's 48 dp tall, the label centred on the button's line, like Material's list subheader.
  - A muted note under a section's cards (where the model runs, what a change reloads) is a `SectionNote`, inset the same way.
- **Touch targets** are a real 48 dp of layout, never an overlay that reaches past its row, since a parent's bounds cut such an overlay and accessibility services see only what's left (F130). The thinking fold is a 48 dp row for the same reason, and its height above and below the line is the gap to the reply.
- **A reply's footer**: the meta line sits 4 dp under the reply, and the action row (48 dp tall, a touch target) 8 dp under that.

### 8.4 Layout primitives

Screens and sheets are assembled from primitives that own the gutter and the gaps and that take content, never padding: `Screen`, `Sheet`, `Section`, `Stack` and `Inline` (gaps from the named steps only), with `BottomBar`, `MessageColumn`, `Centered`, `ScrollStack` and `LazyStack` for specific jobs. A sheet is the 48 dp handle area, then content on the gutter, ending 16 dp above the bottom inset with no dead space; its primary action is a 48 dp accent button (D117, D125). A plain sheet whose content grows after it opens re-expands so that its content stays on screen (F118). An expandable sheet, a model's card, has two stops (D119, D121, D186): its compact height (560 dp, or its full height where that is less, so it never reaches under the status bar) from its first frame, and full, the status bar's edge, which it grows to over 300 ms when its page is scrolled or pulled up, or when a part the person opens needs the room. From full, a drag down with the page at its top, or on the handle or the foot, takes the sheet back to compact: it follows the finger, and on letting go a fling faster than 125 dp/s goes the way it was flung, a slower one to the nearer stop (the midpoint goes to full). At full the sheet turns Material's gestures off and drags the whole sheet itself, so a drag that began at full never closes it; only a drag from compact does, with Material's own.

### 8.5 Controls and shapes

Every size a component uses comes from `DemoSize` (heights, widths, icon sizes, strokes: sizes only), every gap from `DemoSpacing`, every corner from `DemoShapes`, every shadow from `DemoElevation` and every opacity that means something from `DemoAlpha` (D179); outside the `foundation` package a component has no dp literal and no colour literal, and the lint rule `DesignTokensDetector` fails the build on one. Icons come in two sizes: 24 dp for actions and leading icons, 18 dp for a mark inside text or on a picture (a chevron, a check, a remove cross); the message bar's buttons are the one exception, a 20 dp glyph in a 36 dp circle inside a 48 dp target (D73).

| Part | Size |
|---|---|
| List row, one / two / three lines | 56 / 72 / 88 dp; a dense one-line row (the drawer's chats) 48 dp (D77) |
| Row's leading icon / avatar | 24 / 40 dp |
| Top app bar | 64 dp |
| Navigation bar | 80 dp with labels; the selected tab's indicator is a 64 × 32 dp pill |
| Button, primary or quiet, in any style | 48 dp, one height (D117) |
| Search bar and text field | 56 dp |
| Chip | 32 dp |
| Status pill (a download's state outside the Models page; tonal, D117) | 20 dp pill, 8 dp each side |
| Segmented button (2 to 4 segments) | 48 dp: 40 dp segments in a 4 dp inset, the track's corner the segment's plus the inset |
| Radio mark (a choice row's) | 20 dp ring, a 10 dp dot when chosen |
| Sheet's drag handle | 32 × 4 dp in a 48 dp area |
| Divider | 1 dp |
| Touch target, minimum | 48 dp |

The corners are one scale (D179), and every shape is built from it:

| Radius | dp | Shapes |
|---|---|---|
| `radiusExtraSmall` | 4 | inline code |
| `radiusSmall` | 8 | chip, a segment, a reply's code block, a table's frame, a link-style quiet button |
| `radiusMedium` | 12 | card (grouped list, model card, selectable card), a thumbnail |
| `radiusLarge` | 16 | the floating action button |
| `radiusBubble` | 20 | a message's bubble (chosen) |
| `radiusExtraLarge` | 28 | a sheet's top corners, the message bar (chosen) |
| `radiusTail` | 6 | a bubble's tail corner |

A primary button, a search bar and a status pill are full pills; a Link quiet button sits on the chip's corner.

Shadows are `DemoElevation`: `soft` (a card, a field, a bubble) is 2 dp, black at 5% in light; `composer` is 6 dp at 8%; `drawer` is 6 dp at 5%. In dark every shadow is 35%. The opacities that mean something are `DemoAlpha`: a disabled control 38%; the sheet's scrim 30% in light and 50% in dark; a control on a photo 60%; inline code's tint 7% ink; a table's shaded row 3.5% ink in light and 3% in dark.

### 8.6 Colour

The palette is a cool grey light theme and a dimmed dark one, both with a lowered white point (D148); the table is `Tokens.kt`'s values, which `TokensTest` checks. One primary, monochrome (D69, D125): the **accent**, a quiet grey a step off the ink. Primary buttons (Get, Start a chat, Save, New chat), the floating button, the message bar's send, stop and Think on, the mic and voice buttons, a chosen segment or chip, progress and the selected navigation item are the accent, and what sits on them is the on-accent colour (near-white in light, near-black in dark). With no hue to tell states apart, a second signal does it: links and unbordered text actions ("Unload", "Reset to the model's defaults") are underlined. D73's indigo send accent is gone (D125). The fit words and Remove keep their colours and are the only hues that carry meaning, besides the orb. Contrast is 4.5:1 for every text pair and 3:1 for large text (18 sp, or 14 sp bold) and icons, in both themes, checked by a unit test.

A scrim (behind the drawer, behind a sheet) is the theme's darkest token: the canvas at 50% in dark, the ink at 30% in light. Never the ink in dark, which would lay a light veil over a dark page (F131).

New chat is a speech bubble with a plus (Material's `add_comment`), the sign messaging apps use for a new conversation; the pencil means edit (a message, a chat's name) and nothing else.

| Token | Light | Dark |
|---|---|---|
| Canvas | `#EBEBEE` | `#0B0B0C` |
| Surface (cards and fields are their fill alone, D122) | `#F4F4F6` | `#161618` |
| Panel (the Sidebar drawer's ground, a step lighter than the canvas, D148) | `#F0F0F3` | `#131315` |
| Ink | `#1D1D1F` | `#D5D5D9` |
| Reply (a reply's running text; its headings and bold are the ink) | `#2C2C2E` | `#C2C2C7` |
| Muted text | `#606065` | `#98989D` |
| Soft text (the least important text, capability icons, D123) | `#6A6A6F` | `#808085` |
| Hairline (dividers; cards and fields have no edge, D122) | `#DCDCE1` | `#242426` |
| User bubble | `#E0E0E5` | `#222224` |
| Primary (accent; every strong action and selected outline, D125) | `#3A3A3D` | `#BBBBC0` |
| On accent | `#F4F4F6` | `#161618` |
| Accent soft | `#E1E1E6` | `#28282B` |
| Fit: runs great (text) | `#3E5641` | `#A9C3AA` |
| Fit: slow here (text) | `#73572F` | `#D3B588` |
| Fit: too big (text; no dimmer than muted, D117) | `#5A5A5F` | `#AAAAB0` |
| Danger ("Remove") | `#A23B2F` | `#E59A90` |

The logo is the app's one spark of colour (D161): the app icon's llama alone, drawn to fill its size. In the dark theme it is the icon's own artwork, its outline glowing violet and amber as on its night; in the light theme, where that white outline would vanish on the canvas, the icon's traced outline is drawn over the artwork in the ink, a hair bolder so that no warm edge shows past it, and the artwork's faintest glow is cut, so the outline is crisp and the glow is inside it (D191). It is 72 dp tall in an empty chat and leads voice mode at 152 dp. Everything else is neutral so that the logo and the fit words are the only colour on a screen (D69, D125). It replaced the orb, an amber-to-rose radial gradient that took only the icon's warm end.

The launcher icon is adaptive: the llama on a flat night background `#02011E`, scaled into the 66 dp safe zone, with a one-colour themed layer traced from the llama's outline. The splash shows the icon on the canvas; the window's and the splash's colours in the XML themes are the canvas token's, which a test checks, so no other colour flashes before the first screen.

### 8.7 States

Every state is one signal:

- **Selected** follows one rule (D183): the chosen thing is filled, and the outline is for picture cards only. One of a few short peers is a segmented button, the chosen segment filled with the accent and its label in the on-accent ink; a chip choice (a sort order) is a chip whose chosen one is filled the same way. One of several with words is a radio list (`ChoiceList`, or `ChoiceRow` where a group is split across cards or a row has a trailing mark): a radio mark at the start of each row, the rows in one card. Only a picture card (the two layouts in Settings › Appearance) keeps the 2 dp accent outline, since a picture is not a row to fill. The open chat in the drawer lies on the soft accent fill (D126); the switcher's current model has the radio mark, as has a chosen size (D228).
- **Fit** is a coloured word, never a card tint; on the Models page, its card and the model switcher it is a symbol in its colour (D116). **Recommended** is a label inside the card. **Disabled** is the whole control drawn at 38% (a quiet button, a choice that can't be made, a size already on the phone), still readable as a label; the primary button, whose faded ink pill would put its label on grey, is a flat hairline pill with muted text.
- Every string a person reads starts with a capital ("Used today", "Paused"); a count or time that begins with a figure is left as it is.

### 8.8 The message bar

The text over a row of buttons, in one outlined surface (1 dp hairline, 28 dp corner). The text (`body`) starts 16 dp from the edge and 16 dp below the top, and grows to six lines; it capitalises the start of each sentence. The buttons' circles sit 14 dp under it (8 dp of padding and the 6 dp each circle leaves in its target). The row holds three 36 dp circles with 20 dp glyphs (D73) in 48 dp targets, 10 dp from the bar's bottom and sides so that they are concentric with the corner (18 + 10 = 28). The targets stay where the 40 dp circles had them, 4 dp from the bar's edge, so each circle's centre stays 28 dp in and the bar's height is unchanged; the circles' gaps grow by the 4 dp they lost (12 dp apart, 14 dp under the text, where 40 dp circles were 8 and 12):

- **+** at the start, tonal (the hairline's fill, an ink glyph). It opens the "Add to your message" sheet (D225).
- A draft's document is a chip on its own line above the text, with ✕.
- At the end, the **Think** lightbulb (only for a model that can think; tonal when off, filled with the accent when on) and **send**, 12 dp apart.
- **Send** is a tonal circle with a muted glyph that does nothing while there is no text, photo or document, or while the document is being read or waits for BGE Small (D225), filled with the accent (§8.6, D125) when it can act, and a stop button on the same fill while a reply is coming (D49). The on-accent glyph is 11:1 on it in both themes. For a model that hears, an empty text field shows the **mic** in its place instead (D76); with photos attached and no text, the mic sits just before Send, 12 dp apart like Think, so photos alone can still be sent. The mic appears once the model has said it hears on a load, and the app remembers that for its next load.

**The mic** (D192). A tap dictates (D140); a hold past the system's long-press timeout records a voice message, with one buzz. A muted line above the row, "Hold the mic for a voice message", shows until one has been sent. Nothing in the row moves while the mic is used: ✓ and ↑ take the mic's slot, and the slot after it (voice mode's, or Send beside photos) stays empty.

**Recording** (D76, D192). The text area becomes a live waveform of the input level with a timer in digits of one width, which turns ink in the last 10 s before the 2-minute stop; the waveform is muted once recording has stopped.

- **Held:** the mic is filled with the accent. Over it a lock floats, a 36 dp circle (glass over a page, a tonal fill elsewhere, D188) whose near edge is 80 dp above the mic's centre, where the finger locks: 8 dp above a one-line bar. A chevron points up to it from the recording's line. "Slide to cancel", with an arrow toward the start (none at large font), takes the place of +, the line and Think. The mic follows the finger, up to the lock or 120 dp toward the start. As it slides to the start, the lock, the chevron and the words fade, and the words move ahead of it, fading out at the bar's edge. Once recording has stopped by itself, the mic is ↑ and the lock is gone.
- **Released:** until the recording has been sent or dropped, its line and the mic's slot stay where they are, with a muted ↑ and nothing else in the row.
- **Without the finger** (locked, started by the mic's action, or stopped): **✕** in the + slot discards, **↑** in the mic's slot sends. While it is being sent or dropped, ✕ is gone and ↑ is muted.
- **Discarded:** the line slides out to the start as it looked (250 ms) while the field fades in, or is gone at once with animations off.

Starting, going on without the finger, stopping and discarding are polite live regions, and with animations off the waveform holds still.

Attached pictures sit inside the bar, above the text, never above the bar where they would read as already sent: 64 dp thumbnails with a 12 dp corner, 16 dp from the bar's top and sides (concentric with its 28 dp corner) and 8 dp apart, scrolling sideways when many; the text then starts 8 dp under them. A thumbnail is a soft fill while its picture decodes. Its ✕ is an 18 dp glyph on a 24 dp dark scrim circle (white glyph, the same in both themes, so it reads on any photo), 4 dp in from the top end; its 48 dp target reaches past the picture's corner. The bar grows and shrinks with the standard motion (250 ms).

A one-line bar is about 95 dp tall, and 100 dp while recording. Decided (2026-11-12, D50): Think is a lightbulb icon inside the bar, not a chip outside it. The download's ring (20 dp) and percentage sit inside the title's pill, beside the model's name, or under it when the two don't fit on one line, so the name is never cut to make room (D224). The percentage is always one line. The pill's corners stop growing at 28 dp, so a taller title keeps its words and the ring clear of them. The ring and percentage are a stop of their own for a screen reader; the time left is in the ring's description and the notification.

### 8.9 Rows, groups and settings

Which pattern to use in each situation is in [design-system.md](design-system.md) (D228); this section is how they look.

A model is one `ModelRow` everywhere it is listed (the Models page, the model switcher; D123, §4.3): the name in `title` (Medium, D180) over one muted `bodySmall` line, "maker · size" with the soft capability icons and marks, and the fit symbol centred on the right. Any other row's title is `title` too, Medium, whether or not it has a subtitle (`bodyMedium` in muted ink). Trailing text sits on the padding edge, never mid-row; a row that opens a page ends in a 24 dp chevron. Settings, About and Storage are grouped cards: a 12 dp-cornered card per group, a 1 dp divider between its rows that starts where their text does, a chevron on rows that open a page, and a section label above each group, on the text of the rows under it (section 8.3, D77). Buttons are pills, all 48 dp tall (D117). A quiet button has two styles and no flags (D184, D228): `Link`, underlined text, and `Danger`, the same in the danger ink. One on a line of its own is a `LinkUnder`, whose words start where the text over it does.

A list row that leads with a glyph has a 24 dp slot for it (the document's page, or a ring of 20 dp while something is under way), its title over one muted line, and at most one control at the end; its dividers start on the text (`DividerInset.Text`, 56 dp) and the label above the card on the glyph (D218). Past two lines of text the glyph and the control stay by the first line; in a row that changes as the person watches they never move, and it has room for two lines under its title (D229). Trailing items share two edges. Text items end on the text edge, 24 dp from the card: a row's text action, a label's note (\"54 passages\"), a label's or a notice's link, and an icon button's drawing (its 48 dp box ends 7 dp from the card, a text action's 16 dp from it; measured in the Library goldens). Filled shapes, the pill buttons, end on the 16 dp padding edge. A text action in a row is its `end`, which moves under the words at large font; a switch or an icon is a `control` and stays at the end. A row that can be removed has a delete glyph (muted, named for what it removes, "Remove Fern care guide"), which asks in place: a document, the embedder and the saved token alike (D228). Work under way on a row is stopped with a ✕ named for it ("Stop adding Fern care guide"), and a failed row is cleared with a ✕. A page's one primary is a `PageActionBar`: always the next step, off with a muted reason above it while something is in the way, unless the page makes it plain (an empty field, nothing changed). A count or a size is written with a no-break space before its noun or unit, also inside a line joined by a middot (`Format.dotted`): the middot stays with the word before it, a no-break space before it and an ordinary one after, so a line may end with it and never starts with it.

A question has one filled answer (D216). A dialog and a row that asks in place (`AskInPlace`) fill the confirm: the primary button, or its `Danger` style, a pill in the danger ink with on-accent text, when the answer deletes or removes (5.97:1 in light, 8.05:1 in dark). The other answer is a text "Cancel" (the pairing dialog's too), never a second outlined pill; at large font the pair stacks, the confirm first.

### 8.10 Chat details

Spacing in chat uses the `DemoSpacing` tokens (section 8.3), so `DemoSpacing.kt` stays the one source of the values:

- **Bubble and reply**:
  - A sent message's bubble has `item` padding sideways and `compact` vertically, with ink text; a model reply in the open style has none.
  - Inside a reply, blocks are `block` apart, list items `inline`, and a heading has a `section` above it and `item` under it (see Headings).
- **Lists**:
  - An item's text hangs on a 32 dp indent: the marker is right-aligned in a 24 dp column, 8 dp before the text, so "1." and "2." start their text at one edge.
  - A line under an item that starts no other block belongs to the item, as in CommonMark.
  - A nested list hangs one indent (32 dp) deeper than its parent item, and its items are `inline` apart like any others; a list right after another one (a change of marker) keeps the `block` gap.
  - Bullets are drawn rather than typed, 6 dp in the muted colour: a disc, then a 1 dp ring, then a square by depth, centred where the body font's "•" sits.
- **Headings** (D181): each level is its own reply role (§8.2), H1 to H6 at 28, 24, 21, 17, 15 and 14 sp, all SemiBold, H6 muted, announced as headings. A heading opens a section, `section` (24) above it unless it is the first block, and sits `item` (16) over what it heads. H1 and H2 carry a 1 dp hairline across the column, a `block` under the text.
- **Quote and rule**: a quote is a 4 dp hairline-coloured bar with its blocks 12 dp (`compact`) after it, in the muted colour; a nested quote draws its own bar inside. A horizontal rule is a 4 dp thick bar in the hairline colour with `section` above and below.
- **Inline code**: the monospace at 85% of the text around it on a rounded tint (4 dp corners, the ink at 7%) drawn from the text layout, so it follows wrapped lines and the pieces of a mixed-direction line, and reads on a bubble and on a shaded row alike. A hair space sits outside each end of the span for room; a screen reader gets the text without them.
- **Table**:
  - A 1 dp hairline frame with 8 dp corners (`radiusSmall`); the header row in `tableHeader` (SemiBold) over a single hairline, no header fill; the body in `body`, every second body row shaded with the ink at 3.5% (3% in dark) over its own surface.
  - Cells are 12 dp by 8 dp inside, each column as wide as its widest cell and aligned as the delimiter row says.
  - Cells don't wrap; a table wider than the column scrolls sideways, like code.
- **Code block**: an 8 dp-cornered (`codeBlock`) block on `subtleFill` with `item` padding inside, in the 14 / 20 `code` role.
- **A page** (a model's Hugging Face page under its card) is unchanged by the reply scale: every heading the quiet label, its old gaps, a hairline rule (D123).
- **Empty chat**: the chips are `label` text in 32 dp chips `block` apart, centred under the hero.
- **Banners** sit on the gutter, `block` above the message bar.

A photo in a sent message opens full-screen in the photo viewer, over the whole window, edge to edge.

| Aspect | Behaviour |
|---|---|
| Backdrop | Black in both themes, opaque at rest so the chat doesn't show through; the photo is fitted to the screen |
| Close | A ✕ at the top end (a 24 dp white glyph on a 40 dp dark scrim circle in a 48 dp target), or back |
| Zoom | Pinch up to 4x about the fingers; a double tap zooms to 2.5x at the tap and the next one back to 1x |
| Pan | Only as far as the photo's own edges, and at 1x not at all |
| Several photos | A sideways swipe moves between them, opening at the one tapped; a photo swiped past returns to 1x |
| Pull to close | At 1x a swipe down (or up) moves the photo with the finger and fades the backdrop; let go past a fifth of the screen's height, or flicked, it closes, otherwise it springs back with the standard motion |
| Accessibility | Each photo is announced as "Photo 2 of 3" |
| Window | No dim of its own; light system bar icons in both themes |
| Loading | Full pictures, bounded by the screen's long side, decoded off the main thread, the tapped one first, each shown as it lands; until then a page is the bare backdrop |
| Undecodable picture | "This photo can't be shown."; it does not zoom, so swipes and the pull to close still work |
| Rotation | Reopens the photo in view, at 1x |

### 8.11 Motion

Material 3's durations and easings (D58), in `DemoMotion`; a screen never names a duration, and `demo/scripts/check.sh` (`ds`) fails on an animation spec in `:app`. What arrives takes 300 ms on the emphasized decelerate curve (fast, then settling); what leaves takes 150 ms on the emphasized accelerate curve, since the eye has stopped following it; a change in place (a fold, the bar growing, a colour) takes 250 ms on the standard curve. Nothing moves further than it needs to, and nothing bounces.

| What | Motion |
|---|---|
| A message, a day label, the reply starting | fades in (300 ms); rows below a row that changes height glide to their place (250 ms). A finished reply takes the streaming row's place without fading again. It is the same layout as the streaming row, so its text does not move; the action row under it eases in when the reply has just finished (250 ms; at once with animations off, and at once for a reply that was not just written, as when a chat opens or the list scrolls back) (D146). The rows of a chat that opens are there at once, and the list fades in once (300 ms) |
| The reply before its first word | three 6 dp muted dots, one line tall, in a wave (1.2 s, each a fifth later): while the model wakes and reads the prompt. A thinking model shows its fold instead |
| "Thinking" | a soft band of ink sweeps across the muted word (1.4 s, the wake line's loop) until the thought ends |
| The thought's chevron | turns a quarter as the fold opens (250 ms) |
| A note, a problem, the editing line | unfolds from its top and fades in (300 ms); folds away and fades (150 ms), still showing its words |
| Back to the latest | grows from 80% and fades in (300 ms), like Material's floating button; leaves in 150 ms |
| Send and stop | the icons cross-fade (200 ms); the fill (tonal to the accent) and glyph colours ease when there is something to send (250 ms) |

Tokens are not animated one by one: a reply arrives at reading speed, and per-token fades would make it shimmer. With animations off (the system's animator duration scale at 0) every transition is instant and the loops (wake sweep, dots, shimmer) hold still.

### 8.12 Button surfaces

Where a button sits decides its surface (D188). Glass floats over content: the top bar's chips, the message bar and the floating action button are glass when there is a page behind them to refract (D148). Off glass, on the page, a button is a tonal fill, the soft accent (`accentSoft`): the starter chips always, and the jump to the latest message and a tappable top-bar title wherever they have no glass under them. There is no white raised button: a button is never a card with a shadow, and the floating action button's fallback, drawn where glass is not (a Light-tier phone, before Android 13), is the accent's fill with no shadow. The primary button is the accent fill (D117), or the danger fill for an answer that deletes (D216), and the quiet styles are text (§8.9); neither casts a shadow.

## 9. Limits and error lines

A limit is one plain line at the moment it matters, with the fix as a button; there is no nagging.

The line is a `Notice`: its action is a text action (underlined, a button tall), as a limit line's is, and one that only needs closing has a ✕ (D228); a line that failed says its first words in the danger ink ("Couldn't add Scan.pdf."), the `lead`, and the rest in the muted one (D217).

| Situation | Line | Action |
|---|---|---|
| The memory check doubted the model | "<Name> is using more memory than was free. Android may close apps in the background." | A note, not a wall (F128, D57): the SDK loaded the model at the smallest context and the reply goes on; it has a small ✕ to close it, the next message clears it anyway, and it shows on every load of such a model (each load can be closed again). Only a note can be closed: a line the chat waits on keeps its way out. **Smaller size** opens this model's own sheet on the Smaller size; Get then starts that file and moves the chat to it (D49, F107) |
| The model runs on another chip than the one chosen | "<Name> is running on the CPU: the GPU couldn't load it." (or "this phone has no NPU", "the NPU isn't available here") | A note, like the memory note: a ✕ closes it, the next message clears it, and it shows on every load that falls back (D72). **Settings** opens Settings › Processor. Automatic never shows it. When the memory note also applies, the memory note wins the line |
| Not enough memory to load | "<Name> needs more memory than this phone has free right now." | The load failed all the same: **Smaller size**, as above, with the question held, or **Try again** |
| Context full | "This chat is longer than <Name> can hold." | Start a new chat |
| No photo picker on the phone | "This phone has no photo picker." | None; a small ✕ closes it |
| A reply fails | "That didn't work." under the reply | Try again (regenerates it) |
| Image sent to a model that cannot see | "<Name> can't see images. <Other model> can." | Switch to the other model, or Get one that can |
| Download paused or failed, retryable | "The download paused. It'll pick up where it left off." | Try again |
| Download refused for a missing token | "This model needs a Hugging Face token." | Add token |
| Download refused, not retryable | "Hugging Face wouldn't give us this file." | Try again |
| Not enough storage | "There isn't enough space on this phone for this model." | Try again |
| Model removed while a chat uses it | "<Name> isn't on this phone any more." | Switch model |

A chat whose model is gone stays readable. A message typed while a model downloads is held and answered in order, once. Choosing a model in a new chat creates no chat (D220), choosing one in an empty chat adds no divider, and editing a message removes a divider that the edit cuts away (F115). A phone with no system photo picker says "This phone has no photo picker." instead of failing (F107). The reason a load failed comes from the SDK's `ModelLoadFailed.reason` (F51).

## 10. Performance

Budgets are for the test phone with the release build and the Baseline Profile and are checked by the optional benchmark step. All were met (F108):

| Journey | Budget | Measured |
|---|---|---|
| Cold start, first frame (median) | 450 ms | 116 ms |
| Cold start, fully drawn (median) | 700 ms | 198 ms (255 ms after the design system rework) |
| Fling the Chat list of 300 chats, frame overrun P90 | 0 ms | -9.0 ms |
| Fling a chat of 300 messages, frame overrun P90 | 0 ms | -7.3 ms |
| A reply streaming at 60 tokens a second for 20 s, frame overrun P90 | 0 ms | -1.4 ms |
| `ChatEngine.onDelta` and `Markdown.parse`, per call (median) | 0.5 ms each | 5 microseconds and 0.18 ms |
| Model sheet Basic and Advanced, layout switch, frame overrun P90 | 0 ms | -6.0 ms and -4.5 ms |
| Java heap held while streaming in a 300-message chat | 64 MB | 21.2 MB |

`Markdown.parse` was measured on the phone with the hand-written parser. Its replacement by commonmark-java (D74) was measured on the host only (`MarkdownStreamingTest`, four characters per append), and the phone is not re-measured:

- A median of about 0.01 ms per append for a mixed reply, against the old parser's 0.02 ms.
- A list or table being written is parsed again whole on each append, about 0.3 ms for a 10 KB table (D108).

The method, the budgets' exact definitions and what they do not cover are in [../testing.md](../testing.md#performance-budgets-perf). The design assumes these rules:

- Stable or immutable parameters; lambdas instead of passed state where a value changes often.
- Lazy list items with stable keys and content types.
- No parsing, formatting or decoding in composition.
- The streaming reply as its own flow, separate from the stored list; deltas coalesced to at most one update per frame; the database written at most every 250 ms during a stream.
- Markdown re-parsing only the top-level block the line being written can still join, with earlier blocks kept as they were.
- A recomposition test per screen: while one reply streams only its row recomposes, and typing does not recompose the list.

The real-model run on the phone met the chat benchmarks.

## 11. Accessibility

- **Touch targets** are at least 48 dp. The long-press area of a bubble or reply and a sheet's drag handle were found too small and now carry a 48 dp area, and the handle a label (F101).
- **Contrast** is 4.5:1 for text and 3:1 for large text and icons in both themes, asserted by a unit test; the status bar's icons follow the app's own theme choice rather than the phone's (F102), and the window background follows it too, so no strip shows behind the status bar.
- **Labels and semantics.** Every icon button has a description; the Think bulb's description names the level; a selected row exposes the `selected` semantic; a progress ring's description includes the time left; the Compose accessibility checks run on every screen test and, once a surface has settled, on every screen and sheet of the walk.
- **Text scale.** The screens were walked at font scales 1.3 and 2.0: text wraps, buttons wrap to two lines and nothing clips; a "Recommended" label stacks past 1.3.
- **Motion.** With animations off every transition is instant, and the wake hairline, the typing dots and the thinking shimmer are still (§8.11).
- **Layout direction.** Right-to-left was found by looking at the app's instrumented captures (`ScreenshotRule`, kept out of the repository and never compared; the design system's committed screenshots, D178, are left-to-right): bubbles are placed with start and end rather than fixed edges, back and chevron icons mirror, and code blocks stay left-to-right.
- **Large screens.** Content is capped at 640 dp and centred, with the gutter measured from the column's edge. Landscape and a tablet were walked: the screens hold, the header takes a third of the height in landscape and the lists scroll.
- **The mic** (D192) is "Dictate" to a screen reader, with "Record a voice message" as its long click and as a named action, which Switch Access and Voice Access list. A recording started this way needs no hold: it goes on until ✕ or ↑. A person who can hold but not slide taps "Slide to cancel" with another finger, a 48 dp target. The phone's touch and hold delay sets how long a hold takes.
- **A secret field** is masked, never suggested or corrected, and ends with Done.
- **Voice mode** (D191). The microphone toggle is one switch to a screen reader, "Microphone, On", with the action Mute or Unmute, in an 80 dp target. The logo is a button named "Stop the reply" only while the model thinks or speaks, and skipped otherwise. The state line is a polite live region, so a mute (the person's or voice mode's own, with its reason) is announced. TalkBack's own speech may reach an open microphone: checked on the phone (hands-free-tuning.md, round 2).

## 12. Open items and rejected directions

**Open.**

- The models do not appear to see an attached picture on the phone (F119). The app passes the right pixels and the SDK passes the same image case against upstream on the host and on the NPU; upstream on the host reads the picture correctly, so the fault is on the phone or in the app's use of it. No test asserted image understanding before.
- A small model can loop without end in its answer and the app has no guard (F113). **Done (D60):** the length limit and Continue, section 4.7.
- Sampling values have no Settings page, with a "reset to the model's default". **Done (D60):** section 4.7.
- The reasoning budget's forced end is untested on a small model.
- Voice dictation is the first feature planned after the app. **Decided (D76):** voice messages for models that hear, not dictation (section 4.4); built after the SDK's `Content.Audio` (W7).
- Not audited: a physical fold or tablet, and right-to-left on a device (the emulator ignored the system setting; the instrumented captures were looked at by eye, and no committed screenshot is right-to-left).
- Glass bottom sheets: done in [D176](../decisions.md#d176), without the plan's first step. Material's sheet window can draw the app window's page, so the sheet kept `ModalBottomSheet` and only its surface became glass. Measured in [F192](../research/findings.md#f192): about 1.5 ms of CPU a frame while a sheet slides, inside every budget.

**Rejected directions**, so they do not return: a pastel orb with a serif greeting alone (reads as a meditation app); a dark "instrument" look, an editorial "paper" look and a chat-first minimal screen (soulless); a talking onboarding with a house metaphor (too much text); vivid album-art images per model (cheesy); a professional monogram list (lifeless); a violet accent (generic AI); the warm-paper and navy palette of PD (replaced by the neutral one, D69); a mid teal (juvenile); nicknames for models (D50).
