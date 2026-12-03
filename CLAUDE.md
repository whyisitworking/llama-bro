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
- `docs/`: architecture, decisions (`D<n>`), findings (`F<n>`), testing, publishing, release notes, the demo's design.
  `research/`: the experiments.
- Root: `README.md` (the showcase, see below), `BENCHMARKS.md` (every benchmark number and its method), `ROADMAP.md`,
  `CONTRIBUTING.md` (contributors first, maintainer steps at the end); `.github/`: CI, the release workflow, and the
  issue and pull-request templates.

## Commands

```bash
sdk/scripts/check.sh                    # SDK on the host; must print ALL PASS before an SDK change is done
sdk/scripts/check.sh --only jvm         # one step while iterating
ANDROID_SERIAL=<serial> sdk/scripts/check.sh --device   # native, JNI, backends, packaging
demo/scripts/check.sh                   # demo: unit, lint, design-system gates, quality
DEMO_DEVICE=<serial> demo/scripts/check.sh --device     # instrumented tests, journeys, monkey, coverage
./gradlew ktlintFormat qualityCheck     # format and static analysis
```

## How every session works

These rules hold for every session and every task, and change only when the owner says so. They come from stages
that ran days past their estimates: three weeks of untested drift found at once, one rerun per failure (F211, F212).

**The cycle (every stage, in this order, no step skipped)**

1. Scope: agree the list with the owner, with two-part estimates (below). Visible changes get pictures and a yes first.
2. Build in small, whole slices; after each slice run only the checks of what it touched.
3. Verify once, everything: the host gates, the emulator's device checks, the phone pass. Collect every failure.
4. Triage by cause. Batch every question for the owner into one ask. Fix each cause once, with its test.
5. Rerun what the fixes touched, then one final full gate; commit. Record decisions (`D<n>`), findings (`F<n>`) and
   what's left, then stop.

**Never regress, never go in circles**

- Every fix ships with a test that fails without it, so no later change can undo the fix unseen: a demo fix's test
  goes in the requirement map (`demo/requirements.md`, checked by `demo/scripts/map_check.py`); an SDK fix's test is
  named in its commit and in its `D<n>` or `F<n>`.
- Fix the whole class, not the instance: search for every place with the same cause, fix them together, and add a
  cheap automatic guard (a lint rule, a host check, a test) when one can catch the next occurrence.
- Before changing code, read its history: `git log` for the lines, and the `D<n>` and `F<n>` they cite. A change that
  reverses a recorded decision, or reopens a finding, needs the owner's yes. A review finding that contradicts a
  recorded decision isn't a finding.
- Ratchets only tighten: budgets, coverage floors and test counts never drop, a skipped test is never left skipped,
  and every benchmark result is recorded with its date, commit and device state.
- Nothing fixed is left implicit: why it was fixed goes in the commit, in the code comment citing its `D<n>` or `F<n>`,
  or in the finding. The next session reads the reason, not the code alone.

**Plan and estimate**

- Work in small stages. A stage ends only when it is verified everywhere it can break: the host checks, the emulator's
  device checks, and on the phone the benchmarks (`--perf`) and the real-model run (`--real`), about an hour. No stage
  leaves device checks for later.
- Estimate the building and the verifying separately, as ranges; verifying has cost as much as building in every
  stage. At 1.5 times the estimate, or when the scope grows, stop and tell the owner what's done, what's left, the new
  estimate and what could be dropped.
- The Gradle checkout, the phone and the emulator take one run at a time: plan around them. While one runs, do work
  that needs none of them (reading, writing docs, `adb`-only or Docker work, analysis), never wait idle.

**Check**

- Run everything once through, then fix everything: no script, gate or journey stops at its first failure, and the
  real-model run doesn't. Group the failures by cause and fix them together.
- Look before fixing: a screen dump (`uiautomator dump`), a Perfetto trace (the benchmark library's
  `trace_processor_shell`, run on the phone), the whole stack, the actual log. Never guess a tag, a label, a cause or a
  limit from the code.
- Iterate on one test or one class. Run the full gate once per batch of fixes, never once per fix. A fix's test must
  fail without the fix.
- Device numbers depend on the device's state: refresh rate (the phone runs at 120 Hz), heat, free memory, system
  services. Compare variants on one phone on one day, one change at a time, never against an old baseline.
- Before a device run: the phone unlocked and kept awake, and no app, log stream or port forward left from an earlier
  run. After it, stop everything you started.

**Decide**

- Time-box an investigation at about 30 minutes, then bring the owner the measurements and a choice: fix now, with an
  estimate, or defer, with the risk.
- Trade-offs, visible changes and rule changes are the owner's: bring evidence (pictures in light and dark for
  anything visible) and one recommendation.

**Spend little**

- Read only the part of a file you need (grep, a line range); don't read again what's already in context.
- Keep updates short: what changed, where it stands, what's left, what you need. No narration.
- Never claim done, unchanged or proven without checking; say what isn't verified.

## Rules that save time

- Run a check once per change; debug on the smallest slice (one step, one test), then run the full check.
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
- Behaviour follows upstream llama-server unless a measured finding says otherwise; cite the finding next to the deviation.

## The README

The README is the project's showcase, read top to bottom by a shrinking audience: hook and screenshots, highlights,
what's new, examples by task, installation, hardware, performance, what the SDK built on llama.cpp, roadmap, known
issues, then the maintainer's story as a timeline. Keep that order, and keep it from growing:

- Each section has a fixed size; the ones that can grow carry an HTML comment saying so (What's new keeps the last two
  releases, Known issues at most four, the timeline one row per milestone). Detail goes to the linked file:
  `BENCHMARKS.md`, `ROADMAP.md`, the release notes, the SDK guide (`sdk/README.md`). Adding something means adding a line or a row, never restructuring.
- Every benchmark number is a `<!-- bench:ARM.FIELD -->N<!-- /bench -->` marker, never typed by hand; `check.sh`'s
  scripts step checks both files against `research/bench/results.json`.
- Snippets are one to five lines of real public API, checked against the `.api` dumps and sources. An API not in the
  latest published version is labelled as in the next release. Gradle setup lives only under Installation, with the
  version catalog first (aliases chosen so no accessor needs `asProvider()`).
- Credit llama.cpp for its speed; claim what Llama Bro built (running the backends in an app, its fixes and patches),
  each with its `F<n>` or `D<n>`.
- Write like a person: plain sentences, plain noun headings, no emoji bullets, no hype. The story is the maintainer's,
  in the first person.
- After a release: Unreleased notes move under the version, What's new and the snippets' version update, and a milestone
  worth telling gets a timeline row (CONTRIBUTING.md, "After a release").

## Style

Kotlin, ktlint official style (`.editorconfig`), detekt, lint as errors; four-space indent, 120 columns. Prefer small
composables and stateless screens over a view model; derive UI state declaratively (`combine`, `stateIn`). Name things for what
they are; comments explain why, not what.

Soft rule, for a later Kotlin Multiplatform port (iOS, Flutter on top): in new SDK logic, prefer multiplatform-friendly
choices where one exists at little cost (kotlinx.serialization, coroutines, Okio or kotlinx-io over `java.io`/`java.nio`,
pure-Kotlin helpers over `java.util` ones), and keep `android.*`, `java.net` and JNI at the edges (`internal/`, the
public entry points). Existing code and Android-only modules (`llamabro-hub-work`, the backends) need no change.
