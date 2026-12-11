# The README: one page that sells in layers

Status: built (2026-12-06); four phone shots and two clips to come. Approved by the owner (2026-12-06); the decision
is [D266](../decisions.md#d266).

## Intent

The README is the project's showcase. It had the right material and the wrong shape: Usage was ten groups holding
twenty code blocks, one to four a group, with no common frame, Performance was one tall image (520 by 826), and nothing
took a reader from an empty project to a first reply.

The new page answers one question per section, in the order a visitor asks them. The top hooks anyone in ten seconds;
each section below serves a narrower reader. A developer should be hooked by Features, convinced by Usage and able to
install without leaving the page. Someone who is not a developer should understand what it is and be able to try the
demo. An engineer judging the work should find the measurements and what Llama Bro built on llama.cpp.

## Goals

- Every section has one job, one component and a fixed size.
- One list of twelve features, with the same names in the same order wherever features appear.
- A first reply from an empty project, on the page.
- Every number checked by `check.sh`, as now.
- Plain prose: short sentences, no hype, the owner's first person only in the story.

## Not goals

- No change to `sdk/README.md` (the guide), `BENCHMARKS.md`'s tables, or the release notes, beyond links that move.
- No new benchmark run. The page uses `research/bench/results.json` as it stands.
- No intro video. A slot is left for it (Demo app); recording it is separate work.

## What would make it a failure

- A section that repeats another: Features and Usage saying the same thing, or the FAQ restating Status.
- A layout that depends on the text: a frame with two snippets "because this feature needs it".
- A number typed by hand, a snippet that does not compile, or a claim about another project without a source.
- A page that reads well on a laptop and breaks on a phone.
- A claim to be the only project that does something another project's documentation shows it doing.

## Constraints

| Constraint | Source |
|---|---|
| GitHub renders no CSS or scripts in a README: the tools are tables, `<details>`, `<picture>` for light and dark, and images | GitHub's markdown; `bench-test.py:129` already holds the charts to it |
| Every benchmark number is a `<!-- bench:ARM.FIELD -->N<!-- /bench -->` marker, checked against `research/bench/results.json` | `sdk/scripts/bench.py:603` (`check_readme`), `sdk/scripts/check.sh:189` |
| The charts are drawn by `bench.py`, each in light and dark, narrow variants for a phone's 343 px column | `sdk/scripts/bench.py:583` (`charts`), `:59` |
| Snippets are one to five lines of real public API, checked against the `.api` dumps | `CLAUDE.md`, "The README" |
| Committed screenshots are limited to the curated README images; D132 allowed two, and D266 amends it for the demo's six pictures | [D132](../decisions.md#d132), [D263](../decisions.md#d263), [D266](../decisions.md#d266) |
| The release workflow depends on the README's `releases/latest/download/llama-bro-demo.apk` link | `.github/workflows/release.yml:7`, `:110` |
| The page's rules are in `CLAUDE.md`'s "The README" and the steps after a release in `CONTRIBUTING.md`; a change to the page's shape changes both | `CLAUDE.md`, "The README"; `CONTRIBUTING.md`, "After a release" |

Nothing outside the README links to its anchors (searched 2026-12-06), so headings can be renamed freely.

## Approaches

Each was put to the owner as a choice between sketches. The picks:

| Part | Chosen | Considered and left |
|---|---|---|
| Usage | One frame per feature, all open | Collapsed rows (code hidden, absent from GitHub's outline); recipes by app (features not shown one by one); a quick start plus a table (too little demonstration) |
| First visual | The four-number strip | Code first (says nothing to a non-developer); the two phone shots (presents an app, not an SDK); a looping clip (waits on a recording) |
| Features | A grid of cards, three across | Four groups of bullets (reads as a list); one twelve-row table (too much at once) |
| Performance | Three small charts and a test bench | Tables only (no graph); one wide chart; charts plus the numbers table (longest) |
| Demo app | A gallery of six screens, a few words under each | Four shots and five lines (the owner: "a half-hearted effort"); six highlights, each a screen beside a claim, three details and the SDK part behind it (built first; the owner: "stating the obvious"); three acts of three screens; a wall of eight; a tour by feature |
| Order | Widest audience first: see it, build with it, judge it, meet it. Demo app above Installation, Installation directly above Usage | Usage before Installation, as first designed (the owner: "the installation should move up"); Installation moved alone, which puts a version catalog on the second screen and the demo almost seven screens down; demo and Performance both before Installation, which puts the first Kotlin six screens down |
| Story | Five sentences under a timeline strip; the full timeline in its own file | The fifteen-row table trimmed, folded or unchanged (the owner: "let's not bore people"); three moments as cards; no story section |
| Additions | All four: dependency sizes, "use it when", a comparison, a short FAQ | |

The comparison was added at the owner's choice against the recommendation to leave it out. Its rules below exist to
keep it honest.

## The rules of the page

1. **One job per section.** A heading, one sentence, then the parts the section table lists for it, in that order,
   and one link to more. Nothing else is added to a section; what does not fit goes to the linked file.
2. **One feature list.** Twelve features, named and ordered as below, in Features, in Usage and wherever the
   dependency table names a feature.
3. **Features has no code. Usage has no selling.**
4. **Numbers, not adjectives.** A claim of speed carries its number. A figure from a benchmark run is a marker; a
   figure recorded in a finding or the release notes may be typed where its row links that record (F163's "+67%", the
   release notes' "about 70%"). The Demo app's five counts are the one other typed figure, re-counted at a release.
5. **Fixed sizes.** Each section's cap is in the table below. Growth goes to the linked file.

## The twelve features

In this order, which is the grid read row by row.

| # | Feature | The card says | Needs | Guide section |
|--:|---|---|---|---|
| 1 | Chat | Streaming replies, thinking, regenerate, save and restore | `llamabro` | Five minutes: a chat screen |
| 2 | Tools | The model calls your Kotlin functions, with approval when asked | `llamabro-typed` | Typed output and tools |
| 3 | Typed output | A reply shaped by your data class | `llamabro-typed` | Typed output and tools |
| 4 | Images | A question about a photo | `llamabro` | Pictures and speech |
| 5 | Transcription | Speech to text, from a file or live | `llamabro` | Live transcription |
| 6 | Voice | A spoken conversation, and text to speech | `llamabro` | A spoken conversation |
| 7 | Models | Any GGUF by its Hugging Face name; downloads resume and verify | `llamabro-hub`, `llamabro-hub-work` | Downloading from Hugging Face |
| 8 | Search | Embeddings and rerank | `llamabro` | Embeddings and rerank |
| 9 | Documents | Answers from your own files | `llamabro-rag` | Your own documents |
| 10 | Speed | NPU, GPU or CPU, the first that works; drafting | `llamabro-hexagon`, `llamabro-opencl` | Faster chips |
| 11 | Server | llama-server's HTTP API on Wi-Fi | `llamabro-server` | Serving on Wi-Fi |
| 12 | Testing | The real conversation in a JVM test | `llamabro-testing` | Testing your app |

The typed `tool<In, Out>` and `generate<T>` are in `llamabro-typed` (`sdk/llamabro-typed/api`, lines 85 and 105); the
core's own `tool` takes a schema string. The Models frame names two modules because `enqueueDownload` is in
`llamabro-hub-work`; `llamabro-hub` holds the rest.

## The page, section by section

| # | Section | Answers | Component | Cap |
|--:|---|---|---|---|
| | **See it** (everyone) | | | |
| 1 | Top | What is it? | Banner, pitch, badges, two buttons, the stat strip, a row of jump links | One screen |
| 2 | Features | What can it do? | The grid | Twelve cards, no code |
| 3 | Demo app | Can I see it? | Facts line, a gallery of six screens | Six screens, a caption of six words each |
| 4 | What's new | Is it alive? | Release table | Four rows |
| | **Build with it** (developers) | | | |
| 5 | Installation | What do I add, and will it run? | Version catalog, dependency table, hardware table | One row per dependency |
| 6 | Usage | How do I use it? | Quick start, then twelve frames | One snippet a frame, five lines |
| | **Judge it** (evaluators) | | | |
| 7 | Performance | How fast, measured how? | Three chart tiles, test bench table | Three tiles |
| 8 | Compared | Why this one? | Comparison table | Six rows, three alternatives |
| 9 | Built on llama.cpp | What is Llama Bro's own work? | Table | Six rows |
| 10 | Status | What's missing? | Three short lists | Four lines each |
| | **Meet it** | | | |
| 11 | FAQ | Quick doubts | Questions with one-sentence answers | Four |
| 12 | Story | Who built it, and why? | Timeline strip, one paragraph | Six dots, five sentences |
| 13 | Footer | Where next? | Documentation, Contributing, License | Three headings: Documentation, Contributing, License |

The order runs from the widest audience to the narrowest. Everyone understands the first four sections; nothing after
the first line of Gradle speaks to someone who is not a developer, so the demo comes before it. Installation sits
directly above Usage because the frames name modules the dependency table explains, and What's new sits directly above
Installation, where the current version matters. Measured on the mock at laptop width, the demo starts about one and
a half screens down, Installation four, and the first Kotlin about five; the feature cards and the jump links are the
developer's shortcut to it.

### 1. Top

Down to the badges: the banner, "Run open models inside your Android app.", two lines of description, the four
badges. Then the Google Play badge and the APK button, which move up above the first image. Then the stat strip:
`assets/readme/stats-{light,dark}.svg`, with `stats-narrow-*` for phones through `<picture>`, as `BENCHMARKS.md:8-13`
does for the board. The strip is drawn by `bench.py` (`stats`), and its labels are the ones `bench.py` draws. The row
of jump links comes last and drops to six, in the page's order: Features, Demo app, Installation, Usage, Performance,
Story.

The strip's four tiles follow a chat (D277): how fast the model reads a prompt, how fast it writes a reply, how soon
a spoken reply starts, and how many test cases match upstream's llama-server. The reply speed is a headline, and the
drafted code edit, a best case, is the line under it. The accent is under the match count, the one claim that is
Llama Bro's own. Under the tiles a centred line names the phone, its chip and its memory.

The two phone shots leave the top for Demo app. The Highlights list goes: the strip carries its numbers, and the
"inside your app's process" point becomes the Features section's one sentence.

### 2. Features

One sentence: twelve things one Kotlin API does, each running inside the app's process. The pitch at the top already
says there is no server, no port and no API key, and that nothing leaves the device. Then an HTML table of six rows by
two columns. A card is the feature's name,
linked to its Usage frame, and at most fifteen words, in one or two short sentences. Where a benchmark number exists
the card carries it, in its marker: Voice (`voice.extra.firstAudioMs/1000`), Search (`embed-npu`, `rerank-npu`), Speed
(`edit-off`, `edit-ngram-mtp`).

The table is two columns wide because a README has one layout for every screen: at GitHub's phone width (375 px,
309 px for the table) three columns needed 380 px, scrolled sideways and cut the third column off, while two fit
exactly (measured on the live page, 2026-12-12). The order is unchanged; no other layout.

### 3. Demo app

A gallery: the pictures carry the section, and each caption adds only what its picture cannot show.

**The parts, in order:** one opening sentence (a chat app on Google Play, built on the SDK's public API alone); a facts
line of five counts of the app, typed by hand (6 suggested models, 4 thinking levels, 3 chips, 9 languages, 0
accounts), counted from the app's sources when the page was written and again at each release: the pinned models table
in `demo/catalog/pin.md`, the levels in `demo/app/src/main/kotlin/com/suhel/llamabro/demo/chat/Thinking.kt`, the
`DeviceKind` values in `sdk/llamabro/src/main/kotlin/com/suhel/llamabro/DevicePolicy.kt`, the demo's language folders
(`values` plus each `values-xx`, not `values-night`) under `demo/app/src/main/res/`, and `PRIVACY.md` for accounts; the
two download buttons; the gallery; one link to the demo's own guide.

**The gallery** is a table of two rows by three. A cell is one screen at the cell's full width and a caption of at
most six words beneath it. The table has no fixed widths, so it scales with the page and stays three across on a phone.

| # | Screen | Caption | Reader it speaks to |
|--:|---|---|---|
| 1 | Document chat, with its sources | Answers from your documents | Someone using the app; a business |
| 2 | Photo chat | Reads a photo, offline | Someone using the app |
| 3 | Thinking, opened | Thinking you can read | Someone using the app; a developer |
| 4 | Voice | Hands-free voice with interruption | Someone using the app |
| 5 | Reply details | Runs on the NPU | A developer |
| 6 | Server, serving | llama-server API over Wi-Fi | A developer |

A caption names what the screen is and adds what the picture cannot show (that the chat is offline, that the voice can
be interrupted). It is a noun phrase, never a slogan and never an explanation of the picture.

**Pictures.** Each screen is two images of one shape in `assets/readme/`, `demo-<screen>.webp` for dark and
`demo-<screen>-light.webp` for light, chosen by the reader's theme through `<picture>`, so nothing moves when the
theme changes. All twelve are taken on the owner's phone, in the Play build, with the models' own replies
([D281](../decisions.md#d281)): `documents` (a question answered from an imported sample document, its passages
listed), `photo` (a question about a drawn sample menu), `thinking` (a reply with its reasoning opened), `voice`
(voice mode, listening), `npu` (a reply's details: the model, the chip it ran on, its speed) and `server` (serving,
with the address, the masked key and the ways to connect). Each is framed as D263's shots are. The chat and voice
screens are meant to become short looping clips. Twelve pictures amends D132, which allowed two ([D266](../decisions.md#d266), [D268](../decisions.md#d268)).

### 4. What's new

A table of the last four releases: version, date, one line. The line is what an app or a person gains, not a list. A
republish with no change of its own (2.1.1-alpha) shares its predecessor's row. Every change stays in the release
notes, linked once beneath.

### 5. Installation

Requirements in one line. The version catalog, then a `dependencies` block holding only what the quick start
needs (the BOM, `llamabro` and `llamabro-hub`, which holds `LlamaBroHub`), each line saying what it is for. The two
folded variants (no catalog, KSP) stay. Then "Add the rest as you need it" and one table, which replaces Modules:

| Dependency | Purpose | Size | As |
|---|---|--:|---|
| `llamabro-bom` | Always: it keeps every module on one version | | `platform` |
| `llamabro` | Always: the engine and every feature not listed below | measured | `implementation` |
| `llamabro-hexagon` | Your users have Snapdragon phones: the NPU | measured | `implementation` |
| … one row for each of the eleven | | | |

Size is the module's own release AAR at the published version, in MB, without the libraries it brings
([F230](../research/findings.md#f230), which records the installed size beside it). A row that brings a large library
with it (Ktor for `llamabro-server`, WorkManager for `llamabro-hub-work`) says so in "Purpose". The `ksp` and test
rows show no size, since they do not ship in the app. [F79](../research/findings.md#f79) has figures from an earlier
phase (the core: an 8.44 MB AAR, 20.5 MB of native code installed); they are not reused.

The supported-hardware table follows, unchanged, with its warning about untested chips. It moves here because "will it
run on my users' phones" is asked together with "which backends do I add".

### 6. Usage

**Quick start.** Two numbered steps and nothing else, since Installation is directly above and holds the
dependencies: load a model by its Hugging Face name, then send a message and read the reply. It defines the names the
frames use (`llama`, `hub`, `model`, `chat`), which replaces the earlier sentence asking the reader to assume them.

**The frame**, twelve times, in the feature order:

```
### <Feature>                         `<module>`
<One sentence: what it does for the app.>

<one snippet, at most five lines>

More: <two to four named links into the guide>
```

The module sits on the heading line as code, right after the name (GitHub cannot align it to the right), so the reader
sees what to add without scrolling to Installation. A frame never has a second snippet or a paragraph after the code,
and no snippet line is longer than 100 characters: the page's mock showed longer ones scrolling sideways on a laptop.
What the earlier page's extra snippets showed (chip choice, LoRA, `estimateFit`, context size, the 8-bit cache,
`speak`, `transcriptionSession`, `endReasoning`, token counts) becomes named links on the More line; the guide already
documents each.

The Chat frame's snippet shows the calls the quick start does not: `chat.ask` (wait for the whole reply),
`chat.regenerate` and `chat.toJson`. The section opens with one sentence, "Load a model once; each feature is a call on
it."

One sentence closes the section: every other llama-server route is one call, `model.rawRequest`, linked to the guide's
"Without a conversation".

### 7. Performance

One sentence naming the phone and the model. Three tiles side by side: reading a prompt, writing a reply, drafting a
code edit; three bars each (NPU, GPU, CPU; for drafting, off and on), Qwen3.5 4B only. Then the test bench:

| | |
|---|---|
| Phone | OnePlus 13, Snapdragon 8 Elite |
| Chips | Hexagon v79 NPU, Adreno 830 GPU |
| System | Android version, from the run |
| Engine | llama.cpp build and the Llama Bro commit, from the run |
| Model | Qwen3.5 4B, Q4_K_M |
| Reading and writing | About 2,000 tokens in, up to 128 out; median of three rounds |
| Drafting | A code edit, up to 256 tokens out; one run with drafting, one without |
| Settings | Context 8,192, greedy sampling, thinking off, no prompt cache |
| State | Thermal status 1 or lower |
| Date | From the run |

Every value comes from `results.json` or `BENCHMARKS.md`'s method section (`BENCHMARKS.md:88-99`), never from memory.
The run's own values (Android version, llama.cpp build, commit, date) are in `results.json`'s `meta`, which
`check_readme` could not read (it read only `arms`): the marker gained a `meta` form so they are checked like the
numbers. One link beneath: six models, search, waiting times and the method are in `BENCHMARKS.md`.

The three tiles are drawn as one image by `bench.py` (a new `tiles` chart beside `stats`), about 760 wide and a third
of the earlier image's height, with a narrow variant that stacks them. Three separate images in a row would shrink to
an unreadable 110 px each on a phone, and a README cannot restack them. `speed-*.svg` leaves the README; the speed chart
is now drawn only into the board, and no standalone file is written.

`bench-test.py` draws from a fixture into a temporary folder, so it cannot tell that a committed image is out of step
with `results.json`. With the strip as the first thing on the page, the `scripts` step has a check
(`bench.py check-images`) that draws the charts from `results.json` and fails when a committed file under
`assets/readme/` differs.

### 8. Compared

A table of Llama Bro against three other ways to run a model in an Android app: a label column and four project
columns, six rows, built from F231. It counts what runs in an Android app, and one sentence beneath it names
LiteRT-LM's command-line server and GenieX's local server for Windows on ARM64 as not counted. Rules:

- A row is a capability a reader can check in the other project's own documentation; each cell about another project
  links to its source.
- The table is dated ("as of December 2026") and at least one row is one where an alternative is ahead.
- No row about speed unless both sides were measured here on the same phone on the same day.
- "Not stated" means the project's pages do not say it, and the table says so beneath.

**The three**, chosen by the owner on 2026-12-06 from seven researched that day:

| Alternative | Why it is in the table |
|---|---|
| LiteRT-LM (Google) | What most Android developers weigh first: its own model format and a short model list, a stable Kotlin API, the widest device coverage |
| GenieX (Qualcomm) | The closest on the NPU: GGUF models through llama.cpp on the Hexagon NPU, from a Kotlin SDK; Snapdragon only, in developer preview |
| Llamatik | The closest in shape: a Kotlin API over llama.cpp with a broad feature list, already on iOS and desktop; no NPU stated |

Left out: ExecuTorch (every model exported to its own format per backend; its Android LLM API marked experimental),
MLC LLM (built from source, each model compiled in; no NPU stated), Cactus (its Kotlin repository archived on
2026-07-24), llama.cpp's own Android example (a sample app, not a published library), and the Nexa SDK (its repository
address served GenieX's and its docs did not resolve).

**The rows**, six: models it loads; chips on Android; what it does beyond chat; platforms; phones named as tested;
status and licence. The alternatives are ahead on platforms (all three), and LiteRT-LM on phones tested and stability.

Every cell was read again on its page and is linked, and what was found is recorded as
[F231](../research/findings.md#f231). Pages read on 2026-12-06:
LiteRT-LM's [Android guide](https://developers.google.com/edge/litert-lm/android),
[overview](https://developers.google.com/edge/litert-lm/overview) and
[repository](https://github.com/google-ai-edge/LiteRT-LM); GenieX's [home](https://geniex.aihub.qualcomm.com/),
[Android quickstart](https://geniex.aihub.qualcomm.com/en/run/android/quickstart.md) and
[API reference](https://geniex.aihub.qualcomm.com/en/run/android/api-reference.md); Llamatik's
[repository](https://github.com/llamatik/Llamatik).

**What it means for the rest of the page.** GenieX also runs the NPU from an ordinary app, so no sentence on the page
may say or imply that Llama Bro is the only one that does. "Built on llama.cpp" states what Llama Bro did and
measured; the Compared table states who else does it.

### 9. Built on llama.cpp

A table of three columns: the problem, the fix, the finding. Six rows, chosen from the seven bullets of the
earlier "Under the hood". The sentence crediting llama.cpp for the speed stays above it, and the links to the patches,
architecture, decisions and findings stay beneath.

### 10. Status

"Alpha" in one sentence, then three lists of at most four lines:

- **Suited to / not yet suited to.** From facts already on the page: Android only until the roadmap's Kotlin
  Multiplatform step, arm64 only, one phone tested, an API that still changes between alphas.
- **Known issues.** Three, as the earlier page listed them.
- **Next.** The roadmap's lines, with the link to `ROADMAP.md`.

### 11. FAQ

Up to four questions, each answered in one sentence followed by a link to the section holding the detail: which
models work, whether it is ready for production, whether it needs the internet, whether it runs on an emulator. Each
answer is written from the source it links to. The page ships with the first three; the emulator question waits until
its answer is checked against the build's ABI list.

### 12. Story

The earlier timeline told its best rows twice: the NPU from an app, the eights and the 600 replies are also in "Built on
llama.cpp". They are told once, there. The Story section keeps only the personal arc:

- **A timeline strip**: one thin image, a line with six dated dots (the first reply, v1.2.3, stalled, the interview,
  rebuilt, 2.0.0-alpha), in light and dark with a narrow variant, drawn by a script from a small data file so a new
  dot is one line. A dot without a date shows the words the timeline uses ("later that year").
- **One paragraph** of at most five sentences in the owner's first person, built from the timeline's own words: the
  Mac, the phone, two weeks and seventeen releases, the stall, the interview, the rebuild, and that it was built
  with Claude (D278).
- **One link** to `STORY.md` at the repository's root, which takes the earlier fifteen-row timeline unchanged and is
  where the story grows.

The strip gains a dot only for a turning point, never for a release.

### 13. Footer

Documentation, Contributing and License.

## Prose

- A section's opening sentence is at most 25 words. A card is at most fifteen words in all.
- Fewer words, in a professional tone: a noun phrase that names the thing ("Streaming replies, reasoning, regeneration
  and saved conversations"), never a slogan, a tease addressed to the reader, or an explanation of what a picture or a
  snippet already shows.
- One name per thing, the feature list's. "Typed output", never also "structured output". Three more are fixed
  ([D283](../decisions.md#d283)): the NPU, GPU and CPU are "chips", never also "processors" (the Snapdragon is the
  "chipset", and Processor is only the name of the app's settings page); what a model does before it answers is
  "thinking", with `reasoning` only as the API's name in code; and guessing ahead is "drafting", with "speculative
  decoding" given once, in the Speed frame. A model "reads" a prompt and "writes" a reply.
- No sentence that only introduces the next thing.
- Nothing is said twice on the page: a figure or a fact has one home, and the other places link to it or leave it out.
- `readme-structure-test.py` holds the sections' order, the twelve names and their links, the caps on cards (15
  words), opening sentences (25 words), snippets (five lines of 100 characters), rows, FAQ and Status lists, the
  story's five sentences, and the version in every literal outside What's new's rows. Three caps are held elsewhere:
  the three chart tiles (one image, drawn and checked by `bench.py`), the story's six dots (`story.py check`) and one
  row per dependency (`dep-sizes.py check`).

## What changes outside the README

- `sdk/scripts/bench.py`: the `tiles` chart and its narrow variant, the `meta` marker, and the check of the committed
  images; `bench-test.py` covers each as it covers the others.
- `assets/readme/`: the tiles and the timeline strip in light and dark, four phone shots and two clips; `speed-*`
  is no longer written; the board draws that chart.
- `STORY.md`: new, holding the earlier timeline; a script and data file for the strip beside the other README scripts.
- `CLAUDE.md`, "The README": rewritten to the page's order, its rules and its caps.
- `CONTRIBUTING.md:214-218`: What's new keeps four releases; the dependency sizes are measured again at a release.
- `docs/decisions.md`: one decision for the redesign (D266), amending D132 for the six pictures; two findings, F230 for
  the sizes and F231 for the comparison.
- `docs/README.md`: a row for this document.

## Checks

| Area | Check |
|---|---|
| Benchmark numbers in the README | `sdk/scripts/check.sh --only scripts` (`check-readme`) |
| The strip and the tiles against the run | The new image check in the same step |
| Snippets | Each read against the modules' `.api` dumps and the guide; the quick start compiled once in a scratch module |
| Links and anchors | Every link in the README resolved; `anchor-links-test.py` for the `D<n>` and `F<n>` links |
| Rendering | A local preview in light and dark, then GitHub's own rendering on a pushed branch, laptop and phone width, before it reaches `main` |
| Release workflow | The APK link unchanged |

## Order of work

The page merges without waiting for what depends on the owner. A section whose input is missing is left out, never
stubbed: the Demo app rows without a phone shot use the app's test renders, and the Compared section was its own
commit after the page, once each cell had been read again on its page. The four shots and the two clips each arrive
later as their own commit.

## Left to the builder

- The exact words of each card, frame sentence and What's new line, within the caps. The story's paragraph is drafted
  for the owner to edit: it is their voice.

## Needs the owner

Still to come, and the only things not built:

- Two clips (chat and voice), taken on the owner's phone, each with a yes.
- The dates of the interview and NPUFun, if they are to appear.

The one check before the page reaches `main`: a look at the rendered page on GitHub.

## Size

A project of several commits: the chart tiles, the README itself, the rules in `CLAUDE.md` and `CONTRIBUTING.md`, the
sizes finding, the comparison. A first estimate, to be refined by the plan: building 4 to 6 hours, verifying 2 to 3,
with the comparison's research and the phone shots outside both.
