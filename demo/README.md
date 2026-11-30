# Demo chat app

A chat app built on the SDK, in the spirit of a lighter LM Studio for the phone: find a model, download it (with
resume and a fit check), and chat. It is both a real app and the SDK's largest consumer, so its tests double as
integration tests of the public API.

## Features

- First run is the Models page: six suggested models that fit this phone, each with a fit symbol, and a chat that is
  usable before the download ends (D130). The page also shows what is downloading and on the phone, searches Hugging
  Face and shows how each file will run on this phone before anything is downloaded.
- Downloads continue in the background, survive process death and resume where they stopped.
- Chat with streaming replies, markdown and code blocks, a thought fold ("Thought for 8 s"), think levels (Off, Quick,
  Balanced, Deep), image input for models that can see, edit and regenerate, share and copy, and a divider when the
  model is switched mid-chat.
- Voice mode for a model that talks (LFM3 Omni 2B): one microphone that listens by itself (a pause sends, talking over a
  reply interrupts it), a spoken reply with captions, and each turn kept in the chat as a captioned voice message and a
  reply that plays again (D100, D191).
- Dictation: a tap on the microphone writes speech into the message bar as it is spoken, until a pause (D140, D193).
  Voice messages: hold the microphone and let go to send (D192). A reply to a typed message can be read aloud on a model that speaks (D141).
- A Server page that serves a downloaded model to the other devices on the Wi-Fi with llama-server's API, with a key you
  can type, a docked view for a phone on a charger, and pairing from a computer's browser that the phone approves
  (D163 to D166, D173, D174).
- A Library of your own documents: import, search, and a chat that looks passages up and shows its sources
  (D167 to D172; [design](../docs/design/rag.md)).
- Glass: bars, sheets, chips and panels are frosted glass, a saved setting under Appearance with a tier for each phone
  (D152 to D154, D176, D177).
- Two layouts: Sidebar (a drawer of chats) and Chat list (messaging style); light, dark and system themes.
- Plain error lines with one action each: not enough memory, context full, missing model, a gated model needing a token.

## Structure

| Module | What it is |
|---|---|
| `app/` | Screens, view models, the chat engine over the SDK's `Conversation`, Room storage, the WorkManager setup over the SDK's download worker (`LlamaBroWorkerFactory` from `llamabro-hub-work`) |
| `designsystem/` | The component library: Material 3 type roles, spacing and shape tokens, layout primitives that own the gutter and gaps, components, most with `@Preview`s |
| `benchmark/` | Macrobenchmarks and the Baseline Profile generator |
| `lint/` | The design-system lint rule: sizes, colours and type roles from the theme, screens built from components (D113) |
| `catalog/` | `pin.md`, the pinned file sizes of the suggested models, checked by `CatalogTest` (no code module) |
| `scripts/` | The checks (`check.sh`), the end-to-end driver for real models (`e2e/`), the performance, coverage and stability scripts |

The rules the design system enforces (no raw colours, text styles or numbers in a screen; one name per model; one
gutter) are described in [docs/design/demo-app.md](../docs/design/demo-app.md) and checked by the `ds` step of `scripts/check.sh`.

## Run

Open the repository root in Android Studio and run `:demo:app` on an arm64 device. See the [root README](../README.md)
for the toolchain. The app downloads models from Hugging Face on first use.

## Test

```bash
demo/scripts/check.sh                                  # unit tests, lint, design-system gates, quality, the scripts' own tests
DEMO_DEVICE=<serial> demo/scripts/check.sh --device    # plus instrumented tests, journeys, monkey, coverage, requirement map
```

A step that outlasts its time limit fails with "timed out after N min": 30 minutes for a host step, and about three times a
device step's usual time (15 minutes for `device`, 12 for `journey` and `monkey`). A device step also leaves a thread
dump, logcat and the top activity in `demo/build/check/<step>-timeout`. Gradle stops any demo test task after 10
minutes, with its test process, also when it is run directly. `DEMO_STEP_TIMEOUT_MIN` changes every limit, `DEMO_STEP_TIMEOUT_MIN_<STEP>` one (0: none).
Its test, `demo/scripts/tests/step-timeout-test.sh`, runs in the `scripts` step.

Journeys run the whole app over a fake engine and a fake Hub, so they need no model and run on an emulator. Anything that
runs a real model needs a physical device; see [docs/testing.md](../docs/testing.md).
