# Contributing to Llama Bro

Thanks for being here. Llama Bro has one maintainer, so every report, fix and run on a new phone helps. This guide
covers how to help, how to set up, and what a change needs before it's merged.

- [Ways to help](#ways-to-help)
- [Ground rules](#ground-rules)
- [Setup](#setup)
- [Making a change](#making-a-change)
- [Checks](#checks)
- [Style](#style)
- [Pull requests](#pull-requests)
- [For the maintainer](#for-the-maintainer)

## Ways to help

**Run it on your phone.** Only one phone is tested so far, a OnePlus 13. A report from any other phone is the most
useful contribution there is, and it takes ten minutes: install the
[demo APK](https://github.com/whyisitworking/llama-bro/releases/latest/download/llama-bro-demo.apk), download a small
model, chat with it on each chip (Settings › Processor, where the phone offers a choice), and open a
[device report](https://github.com/whyisitworking/llama-bro/issues/new?template=device-report.yml). Failures are as
useful as successes: "the NPU gave garbage" is a good report.

**Report a bug.** Open a [bug report](https://github.com/whyisitworking/llama-bro/issues/new?template=bug-report.yml)
with the phone, the model, what you ran, and the log. Say which chip the model ran on: `Model.loadReport.device` in your
app, or Settings › Processor in the demo.

**Report a security problem** privately, as [SECURITY.md](SECURITY.md) says, not in a public issue.

**Ask a question** or float an idea in [Discussions](https://github.com/whyisitworking/llama-bro/discussions). How
people treat each other here is in the [code of conduct](CODE_OF_CONDUCT.md).

**Fix something.** Bugs, documentation, tests and examples are all welcome as pull requests. For anything that changes
the public API or how the SDK behaves, open an issue first, so we can agree on the shape before you spend time on it.

**Propose a feature.** The SDK's scope is what llama.cpp's `llama-server` does, exposed well in Kotlin. A feature that
upstream has and the SDK lacks is in scope. A feature upstream doesn't have usually belongs upstream first, or in your
app.

## Ground rules

These keep the project trustworthy. Every merged change follows them.

- **Upstream is the baseline.** Behaviour and defaults follow `llama-server` at the pinned llama.cpp build. The
  contract test sends the same requests to the SDK and to upstream's server and expects the same answers. A deviation
  needs a measurement that shows it's better, cited next to the code.
- **Measure before deciding.** A claim about speed, memory or correctness comes with a run anyone can repeat.
  Experiments live in [`research/`](research/README.md), results in [findings](docs/research/findings.md) (`F<n>`),
  and the choices that follow in [decisions](docs/decisions.md) (`D<n>`).
- **The SDK makes no policy for the app.** It does what it's told and reports facts, such as whether a model fits.
  Whether to refuse, warn or wait for Wi-Fi is the app's call.
- **Changes to llama.cpp are patches.** Never edit `sdk/native/third_party/`. Every change goes in
  [`sdk/native/patches/`](sdk/native/patches/README.md), with why it exists, its evidence, and when to drop it.
- **Nothing personal or machine-specific in the repository:** no device serials, home paths, tokens, keys, logs,
  screenshots, model files or build output. Scripts read the device from `ANDROID_SERIAL` or `DEMO_DEVICE`. The one
  exception is the curated README images in `assets/readme/` ([D132](docs/decisions.md#d132)).

## Setup

What you need depends on what you're changing.

| You're working on | You need |
|---|---|
| The core SDK (`sdk/llamabro` and the pure-Kotlin modules) | JDK 17 or later, the Android SDK (API 37), the NDK pinned in `sdk/native/ndk.version`, CMake 4.1.2, bash and git |
| The NPU or GPU backends, the demo app, the acceptance apps | All of the above, plus **Docker, running** |
| The SDK's host checks | Python 3, Node 20 or later, and the test models below |

Then:

```bash
git submodule update --init sdk/native/third_party/llama.cpp   # a shallow clone
```

- **Opening the project.** Open the repository root in Android Studio, or run `./gradlew` from it. The root build covers
  the SDK and the demo; `./gradlew -p sdk …` builds the SDK alone. Both write to the same `build/` folders, so run one
  at a time.
- **llama.cpp.** Gradle's `prepareLlama` task copies the submodule and applies the patches before every native build.
- **The backends** build in Qualcomm's Snapdragon toolchain image (`ghcr.io/snapdragon-toolchain/arm64-android:v0.8`,
  about 10 GB, pulled on the first build), which carries the Hexagon SDK. On an Apple Silicon Mac it runs under x86
  emulation, so the first build takes a while.
- **Test models.** The host checks run real models on your computer: `~/Downloads/Qwen3.5-4B-Q4_K_M.gguf`, and
  optionally `~/Downloads/mmproj-F16.gguf` and `~/Downloads/Llama-3.2-3B-Instruct-Q4_K_M.gguf` for the contract tests.
  `sdk/scripts/fetch-test-models.sh` downloads the small ones (about 265 MB).

A map of the repository is in [CLAUDE.md](CLAUDE.md#map), and how the pieces fit is in the
[architecture](docs/architecture.md).

## Making a change

[AGENTS.md](AGENTS.md) is the method this project works by: how to research, plan, commit, test and record a change.
Most coding agents read it on their own; if you work with one that doesn't, point it there.

1. **Branch** from `main`, named for what the change does.
2. **Keep it focused.** One change per pull request. Add or update tests with the code: behaviour without a test isn't
   finished.
3. **Record what you learn.** A measurement becomes a finding and a choice between options becomes a decision. Add new
   entries at the end of [findings](docs/research/findings.md) or [decisions](docs/decisions.md), with an
   `<a id="f<n>"></a>` or `<a id="d<n>"></a>` anchor on the line above the heading. Never renumber. Code cites them as
   bare IDs (`F75`); public KDoc links to the entry on GitHub (`…/blob/main/docs/decisions.md#d<n>`).
4. **Public API.** A change to the public API fails the API check. Review the dump diff, update it with
   `./gradlew -p sdk :<module>:apiDump`, and commit the `.api` file with the change.
5. **Docs.** A new capability gets a section in the [SDK guide](sdk/README.md), and a line in the README's examples if
   it's one an app developer would look for. A change apps will notice goes in the
   [release notes](docs/release-notes.md) under Unreleased.
6. **Commit** with a first line that says what is true now, prefixed by its area (`hub: downloads resume after a
   reboot`, `demo: …`, `docs: …`), and a body that says why.

## Checks

Run what your change can break, once, and nothing else (D301). A change is ready when its row prints `ALL PASS`. When
it falls in two rows, run both; when it's in none, run the closest one. No step runs just to be safe.

| You changed | Run | Leave out |
|---|---|---|
| The llama.cpp version, native code or patches | `LB_CONTRACT_MODELS= sdk/scripts/check.sh --only build,native,hub-golden,contract,server-contract,tools-ui,cformat,jvm,e2e,aar,scripts,site`; on the phone `sdk/scripts/check.sh --device --only device-contract` | Benchmarks, the other phone steps, the demo, the emulator, lint and code style, unless their files changed |
| The SDK's Kotlin | `sdk/scripts/check.sh --only build,hub-golden,api,quality,lint,jvm,e2e,aar`; the phone steps only for JNI, packaging, backend or Hub device code | The llama-server comparison, the demo, benchmarks |
| The demo app or its design system | `demo/scripts/check.sh`, and on the emulator the test classes of the screens you touched; all of `--device` when navigation, the database or a shared component changed | Everything native, the phone, benchmarks |
| The README or `BENCHMARKS.md` | `sdk/scripts/check.sh --only scripts`, which checks every benchmark number and link anchor | The rest |
| Other docs | `sdk/scripts/check.sh --only site` | The rest |
| A release | The rows its changes fall in, if they haven't passed already; then install the release build and get one reply | Everything else |

Both scripts first run `sdk/scripts/ready.sh`, which names everything the run lacks (a model, an emulator setting, a
machine too busy for the time limits) in seconds. After a failure, rerun only the test that failed. What passed isn't
run again unless the fix touched it. [Testing](docs/testing.md) explains what each step proves and what it needs.

Benchmarks are off by default, at a release and a llama.cpp upgrade too (D301). One runs only when the change was made to
alter a speed, or the maintainer asks, and then only the part it touches, one round: the one chip of `bench.sh speed`, or
the one class of the demo's `--perf`. The numbers the README publishes are measured again only when the maintainer wants
new ones.

Two rules for real models: never run inference on an emulator (the demo's journeys use a fake engine and run anywhere),
and keep phone runs short and attended.

CI ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)) runs the checks that need no model and no device. The rest
are yours to run, and the pull request says which ones you ran.

## Style

- **Kotlin:** ktlint's official style, detekt, and Android lint with warnings as errors. Four-space indent, 120 columns.
  `./gradlew ktlintFormat` formats the code, and `./gradlew qualityCheck` runs ktlint, detekt and the unused-import
  check.
- **Native:** the bridge and the JNI code compile with `-Wall -Wextra -Werror`.
- **Names and comments:** name things for what they are. Comments explain why, not what.
- **The demo app:** sizes, colours and type come from `:demo:designsystem`'s tokens, and screens are built from its
  components. A lint rule enforces it ([D113](docs/decisions.md#d113)). Prefer small composables and stateless screens,
  with UI state derived declaratively (`combine`, `stateIn`).
- **New SDK logic** prefers multiplatform-friendly choices where they cost little (kotlinx.serialization, coroutines,
  Okio or kotlinx-io, pure-Kotlin helpers), and keeps `android.*`, `java.net` and JNI at the edges, ready for a later
  Kotlin Multiplatform port.

## Pull requests

A pull request should say:

- **What changed and why**, in a sentence or two.
- **How you verified it:** which checks you ran, on which phone if any, and anything you couldn't verify.
- **The findings or decisions** it adds or relies on.

[The template](.github/pull_request_template.md) asks for exactly this. You own every line you submit, however you
wrote it: run the checks, and be ready to explain it in review.

By contributing, you agree that your work is licensed under the project's [Apache License 2.0](LICENSE).

## For the maintainer

### Upgrading llama.cpp

1. Read [`sdk/native/patches/README.md`](sdk/native/patches/README.md). Check each patch's "Drop when": a patch
   carried from an upstream pull request is deleted once that change is in the new pin.
2. Move the submodule to the new build tag, and update `sdk/native/llama.build` (it names the build for `lb_version`, the native
   tests and the hub's user agent) and the demo's About row.
3. Re-port any patch that no longer applies, then re-measure it on the phone. A patch that no longer wins is dropped.
4. Diff the upstream files the SDK ports or copies (each cites its source file and build in a comment) and port the
   changes.
5. Run `sdk/scripts/check.sh` and `--device`. A failing contract, `tools/ui` (Llama Chat, `ui/apps/chat` since b12479)
   or hub golden is the list of upstream changes to review ([F31](docs/research/findings.md#f31)). Accept a new golden
   only once the SDK's port matches it. A host memory bound that moves is checked against the one upstream commit that
   moved it ([F164](docs/research/findings.md#f164)).
6. Record a finding for the upgrade (what changed for the SDK, what was re-measured) and a decision for the new pin,
   and update the llama.cpp badge in the README.

### Releasing the demo app

[`.github/workflows/release.yml`](.github/workflows/release.yml) runs CI's checks, then builds the demo's minified
release APK, signed with the upload key from the repository's secrets. A version tag makes a GitHub release with the
APK and its SHA-256, once the SDK's Maven Central upload has also succeeded. It's never marked a pre-release, even for
`-alpha`, because the README's download links use `releases/latest`. A manual run (Actions › Release › Run workflow)
keeps the APK as a workflow artifact instead. The version name is the tag, and the version code is 1000 plus the run
number, so it only grows. Google Play uploads are made by hand.

```bash
git tag <version> && git push origin <version>
```

Every release build signs with the upload key when these four Gradle properties are set, on the maintainer's machine in
`~/.gradle/gradle.properties`: `LLAMABRO_UPLOAD_STORE_FILE` (the keystore's path), `LLAMABRO_UPLOAD_STORE_PASSWORD`,
`LLAMABRO_UPLOAD_KEY_ALIAS` and `LLAMABRO_UPLOAD_KEY_PASSWORD`. Without them it signs with the debug key, so anyone's
release build still installs. The workflow sets the same properties from four repository secrets:
`LLAMABRO_KEYSTORE_BASE64` (the output of `base64 -i upload.jks`), `LLAMABRO_KEYSTORE_PASSWORD`, `LLAMABRO_KEY_ALIAS`
and `LLAMABRO_KEY_PASSWORD`. The key is made once and kept outside the repository:

```bash
keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
```

With Play App Signing, Google keeps the key that signs what users install, and this one only proves an upload is
yours. If it's lost, Play support can register a new one.

### Publishing the SDK

The SDK's modules are published to Maven Central by the maintainer. Every published module applies the
`llamabro.publish` convention (`sdk/build-logic`), which sets its coordinates, POM and signing; a new module adds that
plugin and a `description`; the BOM, the aggregate checks (`sdkApiCheck`, `sdkLint`, `sdkUnitTest`, `sdkAssembleRelease`)
and CI pick it up from the conventions it applies, so the only list of modules is `sdk/modules.gradle.kts`.
`./gradlew -p sdk publishToMavenLocal` shows what would be uploaded and needs no key or
account. The setup and the release steps are in [publishing](docs/publishing.md).

### Security reports

[SECURITY.md](SECURITY.md) sends reports to GitHub's private vulnerability reporting. It must be on for the link to
work: in the repository's Settings › Code security, turn on "Private vulnerability reporting". Check it before each
release.

### After a release

- Move the release notes' Unreleased entries under the new version, and open the version with a sentence or two
  saying what the release is: it leads the GitHub release page, which `sdk/scripts/release-page.py` builds.
- In the README, update What's new: the release becomes the first row and the table keeps four. A republish with no
  change of its own shares its predecessor's row. Update the version under Installation: the version catalog and the
  folded block without a catalog.
- Measure the dependency sizes again with `python3 sdk/scripts/dep-sizes.py measure sdk` and update the `size:`
  markers; the `aar` step checks them against the release AARs.
- A turning point, not a release, gets a dot in `sdk/scripts/story.json` and a row in `STORY.md`; redraw the strip with
  `python3 sdk/scripts/story.py draw -o assets/readme/`.
- Count the Demo app's five figures again: suggested models (rows of the pins table in `demo/catalog/pin.md`), think
  levels (`demo/app/src/main/kotlin/com/suhel/llamabro/demo/chat/Thinking.kt`), chips (`DeviceKind` in
  `sdk/llamabro/src/main/kotlin/com/suhel/llamabro/DevicePolicy.kt`), languages (the language folders under
  `demo/app/src/main/res/`: `values` plus each `values-xx`, not `values-night`) and accounts (`PRIVACY.md`). They are
  typed in the README's Demo app facts line.
- If the benchmarks were run again, redraw the charts with
  `python3 sdk/scripts/bench.py charts research/bench/results.json -o assets/readme/`.
