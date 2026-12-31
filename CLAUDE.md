# Llama Bro: guide for coding assistants and new contributors

An Android SDK that runs llama.cpp's llama-server core in-process with a Kotlin API, plus a demo chat app. Read
[README.md](README.md) for the overview, [CONTRIBUTING.md](CONTRIBUTING.md) for setup and the change workflow, and
[docs/architecture.md](docs/architecture.md) before changing the SDK.

## Map

- `sdk/llamabro`: the public API and its internals (`chat/`, `conversation/`, `audio/`, `internal/`, `spi/`);
  `sdk/llamabro-hub`: downloads and search; `sdk/llamabro-hub-work`: the WorkManager download worker;
  `sdk/llamabro-typed`, `sdk/llamabro-typed-ksp`: typed output and tools, and their KSP processor;
  `sdk/llamabro-server`: llama-server's HTTP API over a loaded model (Ktor);
  `sdk/llamabro-rag`: documents cut, embedded and searched (hybrid) in a folder, and a search tool (pure Kotlin);
  `sdk/llamabro-hexagon`, `sdk/llamabro-opencl`: optional backends; `sdk/llamabro-testing`: `FakeLlamaBro`;
  `sdk/llamabro-hub-testing`: `FakeLlamaBroHub`; `sdk/build-logic`: the modules' shared build conventions;
  `sdk/native`: the C++ bridge, patches and the llama.cpp submodule; `sdk/acceptance`: device test apps.
- `demo/app`, `demo/designsystem`: the demo chat app and its component library; `demo/scripts`: its checks.
- `site/`: the docs site on GitHub Pages, generated from the files above by `site/build.py`; its own words only in
  `site/content/` (D289).
- `docs/`: architecture, decisions (`D<n>`), findings (`F<n>`), testing, publishing, release notes, the demo's design.
  `research/`: the experiments.
- Root: `README.md` (the showcase, see below), `BENCHMARKS.md` (every benchmark number and its method), `ROADMAP.md`,
  `STORY.md` (the maintainer's timeline), `CONTRIBUTING.md` (contributors first, maintainer steps at the end);
  `.github/`: CI, the release workflow, and the issue and pull-request templates.

## Commands

```bash
sdk/scripts/check.sh                    # SDK on the host; must print ALL PASS before an SDK change is done
sdk/scripts/check.sh --only jvm         # one step while iterating
ANDROID_SERIAL=<serial> sdk/scripts/check.sh --device   # native, JNI, backends, packaging
demo/scripts/check.sh                   # demo: unit, lint, design-system gates, quality
DEMO_DEVICE=<serial> demo/scripts/check.sh --device     # instrumented tests, journeys, monkey, coverage
./gradlew ktlintFormat qualityCheck     # format and static analysis
python3 site/build.py --check           # the docs site: links, anchors, numbers (pip install -r site/requirements.txt)
```

## How every session works

@AGENTS.md

[AGENTS.md](AGENTS.md) holds the method for every task: research, plan, build, test, review, record, ask. Its rules
change only when the owner says so, by an edit there. The owner's stages add these rules (F211, F212):

**The cycle (every stage, in this order, no step skipped)**

1. Scope: agree the list with the owner, with two-part estimates. Visible changes get pictures and a yes first.
2. Build in small, whole slices; after each slice run only the checks of what it touched.
3. Verify once, what the stage's changes can break: their rows in CONTRIBUTING.md, "Checks" (D301). Collect every
   failure.
4. Triage by cause. Batch every question for the owner into one ask. Fix each cause once, with its test.
5. Rerun only the tests that failed and what the fixes touched; commit. Record decisions (`D<n>`), findings (`F<n>`) and
   what's left, then stop.

**Devices**

- A stage ends when every row of CONTRIBUTING.md's "Checks" table that its changes fall in has passed, device steps
  included; what the table leaves out isn't run, and the report says so. There is no full pass, not even at a
  release (D301).
- No benchmarks by default, upgrades and releases included (D301, the owner's rule). When a change is meant to alter a
  speed, or the owner asks: one round of the part it touches, never the whole set.
- Keep the time spent on checks low. The library has hardly any users: a small risk is accepted, a check that
  finds nothing useful is dropped, and one is added only for a fault that has happened.
- The Gradle checkout, the phone and the emulator take one run at a time. While one runs, do `adb`-only or Docker work,
  reading or writing.
- Look with the device's own tools: a screen dump (`uiautomator dump`), a Perfetto trace (the benchmark library's
  `trace_processor_shell`, run on the phone).
- Device numbers depend on the device's state: refresh rate (the phone runs at 120 Hz), heat, free memory, system
  services, and the CPU clock caps the phone lowers as it warms, which thermal status does not show (F236). Record
  every speed result with that state: battery temperature, thermal status and each CPU cluster's cap.
- **Never build or run an earlier version, ever, for any reason** (D298, the owner's rule): not for a speed
  comparison, not for an arm outside its range, not to find a cause. Compare a new build only with the saved values in
  [research/bench/speed-record.md](research/bench/speed-record.md), arm by arm, and add its own values there. An arm
  outside its range is measured again on the new build and reported with the phone's state. A value that was never
  saved is reported as missing.
- Heat: before each phone measurement wait for thermal status 1 or lower and a battery at 40 °C or less; use single
  requests or short bursts, never a sustained multi-minute load without the owner's yes. A Wi-Fi adb drop during a run
  is a heat signal: stop and check.
- Before a device run: the phone unlocked and kept awake, and no app, log stream or port forward left from an earlier
  run. After it, stop everything you started.

## Rules that save time

- Never run model inference on an emulator. Journeys use a fake engine and run anywhere; real models need a device, and
  device runs are short and attended.
- Do not commit device serials, home paths, tokens, screenshots, logs, model files or build output. Device scripts read
  `ANDROID_SERIAL` or `DEMO_DEVICE`. The exceptions for screenshots are the curated README images under
  `assets/readme/` (D132), the design system's Roborazzi goldens in `demo/designsystem/src/test/snapshots/` (D178), and
  the app screens' in `demo/app/src/test/snapshots/` (D219).
- Do not edit `sdk/native/third_party/`; use `sdk/native/patches/`.
- Public API changes: run `./gradlew -p sdk :<module>:apiDump` and commit the `.api` diff with the change.
- Demo sizes, colours and type roles come from `:demo:designsystem`'s theme tokens, anywhere outside the theme; screens are
  built from its components (Text and Icon with a `DemoType` role). The lint rule in `demo/lint` enforces it (D113).
- Before changing any demo UI, find the situation in [docs/design/design-system.md](docs/design/design-system.md) and use
  its one pattern exactly (D228). When none fits, or two could, stop and ask the owner with a picture in light and dark;
  an approved pattern goes into that document, the design system and its gallery before any screen uses it. Never
  suppress `DemoOwnDesign` or add a file to its lists without the owner's approval.
- Findings and decisions are numbered (`F<n>`, `D<n>`) and cited from code and docs: add new entries at the end of
  [docs/research/findings.md](docs/research/findings.md) and [docs/decisions.md](docs/decisions.md), each heading with
  its `<a id="d<n>"></a>` anchor on the line above; never renumber. Public SDK KDoc cites them as links to the entry on
  GitHub (`.../blob/main/docs/decisions.md#d<n>`, the short anchor); `sdk/scripts/tests/anchor-links-test.py` checks
  them. Internal code keeps bare IDs.

## The README

The README is the project's showcase: one page that answers a visitor's questions in the order they ask them. Its
design, with the reason for each part, is [docs/design/readme.md](docs/design/readme.md) (D266). Keep its shape:

- **Order:** widest audience first. See it: the top (banner, pitch, badges, download buttons, stat strip), Features,
  Demo app, What's new. Build with it: Installation, Usage. Judge it: Performance, Compared, Built on llama.cpp,
  Status. Then FAQ, Story, documentation, contributing and licence.
- **One job per section:** a heading, one sentence, the parts the design lists for it, one link to more. Adding
  something means adding a row or a line, never a part. What doesn't fit goes to the linked file: `BENCHMARKS.md`,
  `ROADMAP.md`, `STORY.md`, the release notes, the SDK guide (`sdk/README.md`).
- **One feature list:** twelve features, named and ordered as in the design, in the Features grid and the Usage
  frames. A thirteenth is the owner's decision.
- **Features has no code; Usage has no selling.** A Usage frame is the module, one sentence, one snippet of at most
  five lines of 100 characters, and a More line. Snippets are real public API, checked against the `.api` dumps; an
  API not in the latest published version is labelled as in the next release. Gradle setup lives only under
  Installation.
- **Nothing that can go stale is typed by hand.** Benchmark numbers and the run's details are `bench:` markers,
  dependency sizes are `size:` markers, and the charts and the story strip are drawn by `bench.py` and `story.py`.
  A figure recorded in a finding or the release notes may be typed where its row links that record; the Demo app's
  five counts are the one other typed figure, re-counted at a release. `check.sh`
  checks the markers and the images, and `readme-structure-test.py` holds the order, the feature list and its links,
  and every cap except three held elsewhere: the chart tiles (`bench.py`), the story's dots (`story.py`) and one row
  per dependency (`dep-sizes.py`).
- Credit llama.cpp for its speed; claim what Llama Bro built, each with its `F<n>` or `D<n>`. A statement about
  another project carries its source and a date.
- The Compared table counts what runs in an Android app. Each cell about another project links its page or says "not
  stated", and the table is dated; re-read the pages before changing a cell.
- Write like a person: plain sentences, plain noun headings, no emoji bullets, no hype. Only the story is in the
  first person, and it is the maintainer's.
- After a release: CONTRIBUTING.md, "After a release".

## Style

Kotlin, ktlint official style (`.editorconfig`), detekt, lint as errors; four-space indent, 120 columns. Prefer small
composables and stateless screens over a view model; derive UI state declaratively (`combine`, `stateIn`). Name things for what
they are; comments explain why, not what.

Soft rule, for a later Kotlin Multiplatform port (iOS, Flutter on top): in new SDK logic, prefer multiplatform-friendly
choices where one exists at little cost (kotlinx.serialization, coroutines, Okio or kotlinx-io over `java.io`/`java.nio`,
pure-Kotlin helpers over `java.util` ones), and keep `android.*`, `java.net` and JNI at the edges (`internal/`, the
public entry points). Existing code and Android-only modules (`llamabro-hub-work`, the backends) need no change.
