# Security

If you find a security problem in Llama Bro (the SDK, its server module or the demo app), please report it privately,
not in a public issue: use [Report a vulnerability](https://github.com/whyisitworking/llama-bro/security/advisories/new)
on the repository's Security tab. Only the maintainer sees the report, and the conversation about it stays private until
a fix is out.

Please include:

- what is affected: the module and its version, or the demo app's version (Settings › About);
- how to reproduce it, as small as you can make it;
- what it lets someone do.

**Versions.** Llama Bro is in alpha. A fix goes into the next release; older versions are not patched.

**llama.cpp.** A problem in llama.cpp itself is reported to llama.cpp, as its
[security policy](https://github.com/ggml-org/llama.cpp/blob/master/SECURITY.md) says. If it reaches apps through Llama
Bro, a report here is welcome too, so the SDK can take the fix or work around it.

**Running models.** That policy's advice on untrusted models, inputs and networks applies to Llama Bro as well. In
particular, `llamabro-server` with no `apiKey` answers every request that reaches its port. By default it listens on
the device only (`127.0.0.1`); set a key, as the demo does, before binding it to a network (`0.0.0.0`).
