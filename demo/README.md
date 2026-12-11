# Llama Bro, the demo app

A chat app that runs open language models on your phone. Your chats, documents and voice stay on the phone, and it
works offline once a model is downloaded.

<p>
  <a href="https://play.google.com/store/apps/details?id=com.suhel.llamabro.demo">Get it on Google Play</a> ·
  <a href="https://github.com/whyisitworking/llama-bro/releases/latest/download/llama-bro-demo.apk">Download the APK</a>
</p>

<table>
<tr>
<td align="center" width="33%"><picture><source media="(prefers-color-scheme: dark)" srcset="../assets/readme/demo-documents.webp"><img src="../assets/readme/demo-documents-light.webp" width="100%" alt="The app answering a question from an imported document, with the passages it used listed under the reply"></picture></td>
<td align="center" width="33%"><picture><source media="(prefers-color-scheme: dark)" srcset="../assets/readme/demo-photo.webp"><img src="../assets/readme/demo-photo-light.webp" width="100%" alt="The app reading a photo of a café menu and naming its cheapest item"></picture></td>
<td align="center" width="33%"><picture><source media="(prefers-color-scheme: dark)" srcset="../assets/readme/demo-voice.webp"><img src="../assets/readme/demo-voice-light.webp" width="100%" alt="Voice mode, listening: the llama logo and the microphone button"></picture></td>
</tr>
</table>

## What you need

- **A phone** with Android 10 or later and a 64-bit ARM chip.
- **Storage for a model.** The app suggests six and shows each one's size before you download it:
  <!-- the sizes are each model's file plus its projector, from demo/catalog/pin.md; update them with the pins -->

  | For | Model | Download |
  |---|---|---|
  | Quick answers | Qwen3.5 0.8B | 739 MB |
  | Talking | LFM3 Omni 2B | 1.6 GB |
  | Everyday chat | Llama 3.2 3B | 2.0 GB |
  | Writing | Gemma 3 4B | 3.3 GB |
  | Thinking it through | Qwen3.5 4B | 3.4 GB |
  | The deepest answers | Qwen3.5 9B | 6.6 GB |

- **Wi-Fi for the download.** After that the app needs no connection.

Every model is marked for how it will run on your phone before you download it. A model runs on the phone's NPU or GPU
where the app supports them, and on the CPU everywhere else; the [supported hardware](../README.md#supported-hardware)
table says which phones have been tested.

## What it does

**Models**
- Pick one of the six suggested models, or search Hugging Face for any GGUF model and see how each file would run on
  your phone.
- Downloads continue in the background and resume where they stopped. You can start chatting before one ends.

**Chat**
- Replies appear as they are written, with formatting and code blocks.
- Thinking, for models that can: choose Off, Quick, Balanced or Deep, and open "Thought for 8 s" to read what
  it thought.
- Attach a photo for models that can see, or a PDF, text or Markdown file.
- Edit a message, regenerate a reply, copy or share it, and switch models in the middle of a chat.
- A reply's details show the model, the chip it ran on and its speed.

**Voice**
- Voice mode, with a model that talks: speak, pause to send, and talk over a reply to interrupt it. Each turn is kept
  in the chat with its captions.
- Dictation: tap the microphone to write what you say into the message. Hold it to send a voice message.
- Have a typed reply read aloud, on a model that speaks.

**Your documents**
- Add PDF, text and Markdown files to the Library and search them by meaning.
- Ask about them in a chat: the reply lists the passages it used.

**A server for your computers**
- Serve a downloaded model to the computers on your Wi-Fi, with the same API as llama-server and a key you choose.
- Pair a computer from its browser, approved on the phone. A docked view shows the speed while the phone is on a
  charger.

**Look and language**
- Light, dark or the phone's theme; frosted glass you can tune; two layouts, a sidebar of chats or a chat list.
- English, German, French, Spanish, Portuguese, Hindi, Indonesian, Japanese and Korean.

**When something goes wrong**
- A plain line with one thing to do: not enough memory, a full context, a missing model, or a model that needs a
  Hugging Face token.

## Privacy

No account, no analytics, no advertising and no crash reporting. The developer receives nothing unless you choose to
send a report of a reply. The [privacy policy](../PRIVACY.md) has the details.

## Questions and problems

Ask in [Discussions](https://github.com/whyisitworking/llama-bro/discussions). If a model misbehaves on your phone, a
[device report](https://github.com/whyisitworking/llama-bro/issues/new?template=device-report.yml) helps the most.

## For developers

The app is built on the SDK's public API alone and is its largest consumer, so its tests double as integration tests
of that API. Its design, with the reason for each feature, is [docs/design/demo-app.md](../docs/design/demo-app.md).
The decisions behind the features above: first run and the Models page (D130); voice mode (D100, D191); dictation,
voice messages and reading aloud (D140, D141, D192, D193); the server (D163 to D166, D173, D174); the Library
(D167 to D172; [design](../docs/design/rag.md)); glass (D152 to D154, D176, D177).

### Structure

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

### Run

Open the repository root in Android Studio and run `:demo:app` on an arm64 device. See the [root README](../README.md)
for the toolchain. The app downloads models from Hugging Face on first use.

### Test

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
