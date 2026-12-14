<!-- The Use cases page (D289): six apps the shipped modules make possible. Each links to the guide page that shows
     how; a number here is a bench: marker, checked against the run like the README's. -->

## intro: What you can build with Llama Bro
Six apps the shipped modules make possible today. Each needs only the modules named, and each links to the guide page that shows how.

## documents: Ask your documents, offline
Import a handbook or a contract. The model answers from it and cites the passages it used.
Modules: `llamabro-rag` `llamabro`
Guide: [On-device RAG on Android](../../sdk/README.md#your-own-documents)

## voice: A voice assistant with no cloud
Speech in and speech out in one session, with interruption. The first audio comes <!-- bench:voice.extra.firstAudioMs/1000 -->0.33<!-- /bench --> s after the person stops.
Modules: `llamabro`
Guide: [A spoken conversation](../../sdk/README.md#a-spoken-conversation)

## data: Photos and text into data
A receipt, a menu or a message, turned into your own data class, held to its schema by a grammar.
Modules: `llamabro-typed`
Guide: [Structured output](../../sdk/README.md#typed-output-and-tools)

## tools: An assistant that acts in your app
Kotlin functions the model can call, with your approval for the ones that change things.
Modules: `llamabro-typed`
Guide: [Tool calling](../../sdk/README.md#tools)

## server: The phone as a model server
A laptop on the same Wi-Fi uses the phone's model through llama-server's own HTTP API.
Modules: `llamabro-server`
Guide: [llama-server over Wi-Fi](../../sdk/README.md#serving-on-wi-fi)

## transcription: Transcription with no signal
Speech to text, from a file or live, for field notes and interviews.
Modules: `llamabro`
Guide: [Live transcription](../../sdk/README.md#live-transcription)
