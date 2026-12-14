<!-- The How it works page's opening and the diagram's words (D289). The text under the diagram is the SDK guide's
     "How it works" section. -->

## intro: How Llama Bro works
Llama Bro runs llama-server's own engine inside your app's process. Your Kotlin code calls it directly, with no HTTP and no port, and it runs on the fastest chip that works.

## app: Your app
Kotlin and coroutines: `conversation()`, `generate<T>()`, `voiceSession()`.

## sdk: Llama Bro SDK
Chat, tools, typed output, media, memory fit and downloads.

## core: llama-server's core, in-process
llama.cpp, built from source with measured patches, answering as upstream's llama-server does.

## chips: Tried in order
A model loads on the NPU, else the GPU, else the CPU, skipping any that fails.
