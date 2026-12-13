# The story

How Llama Bro started, from a first reply on a phone to the 2.0.0-alpha rebuild and what came after, told by its
maintainer.

<!-- one row per milestone; newest at the bottom -->

| | |
|--:|---|
| **Early 2026** | **Hooked.** I was pulling open models from Hugging Face and running them on my Mac, and every road led to llama.cpp: almost every architecture, on almost every chip. I build Android apps for a living, and phones are powerful now. Could mine do this too? |
| **March 11** | **Into an app.** Guides showed llama.cpp running on a phone through Termux or adb. They proved it could be done, but no normal person opens a terminal to talk to a model. I wanted it inside an app, so I wired llama.cpp in through the NDK. |
| **Days later** | **The first reply.** A build loaded a model and printed an answer. I couldn't believe the phone in my hand could do that. |
| **March 13–26** | **0.1 to 1.2.3.** Seventeen releases in two weeks. |
| **April onward** | **Stalled.** The layer I'd written around llama.cpp was too thin to grow past the basics, and I'd started a new job. The project sat on my GitHub. |
| **Later that year** | **An interview.** An interviewer had found it in my portfolio and asked me for the story, and it reminded me the project existed. I remembered exactly where v1 had broken down, so first I built a small proof of concept, NPUFun, to answer one question: can a phone's NPU run these models? On my OnePlus 13, it could. |
| **November 3** | **Rebuilt.** Not a wrapper this time: llama-server's own engine runs inside the app's process and answers exactly as the server does. |
| **From November 3** | **Not alone this time.** I rebuilt it with Claude. Claude wrote the code, ran the tests and chased the bugs; I chose what to build, read every measurement and made the calls. It felt less like using a tool and more like working with a friend who never got tired. Twenty days later 2.0.0-alpha was on Maven Central. The rules we work by are in [AGENTS.md](AGENTS.md). |
| **November 5** | **The NPU, from an app.** My first answer from the NPU in an ordinary app, not a shell. |
| **November 6** | **"8888888…"** The GPU's answer to every question, until I found the kernel behind it. |
| **November 13** | **The cooler.** The phone ran so hot during benchmarks that it has worn a cooler on its back for every run since. |
| **November 18** | **600 replies.** The voice model sometimes wouldn't stop talking. Going through 600 replies found the pattern. |
| **November 23** | **2.0.0-alpha.** On Maven Central. |
| **November 26** | **2.1.0-alpha.** The phone became a server: a laptop on the same Wi-Fi talks to the model it holds, and the model can answer from your own documents. |
| **December 5** | **2.2.1-alpha.** llama.cpp's NPU backend moved to 8-bit math, and the phone read prompts about 70% faster overnight. |
| **Next** | The [roadmap](ROADMAP.md). |
