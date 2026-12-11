package com.suhel.llamabro.conversation

import androidx.annotation.CheckResult
import com.suhel.llamabro.Endpoint
import com.suhel.llamabro.InternalLlamaBroApi
import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.Model
import com.suhel.llamabro.Typed
import com.suhel.llamabro.chat.ChatEvent
import com.suhel.llamabro.chat.ChatRequest
import com.suhel.llamabro.chat.Content
import com.suhel.llamabro.chat.FinishReason
import com.suhel.llamabro.chat.LbToolAbort
import com.suhel.llamabro.chat.LbToolError
import com.suhel.llamabro.chat.Message
import com.suhel.llamabro.chat.RequestOptions
import com.suhel.llamabro.chat.Tool
import com.suhel.llamabro.chat.ToolCall
import com.suhel.llamabro.countTokens
import com.suhel.llamabro.internal.ChatJson
import com.suhel.llamabro.internal.ErrorMapping
import com.suhel.llamabro.tokenCount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A chat history that behaves like llama.cpp's own web client (`tools/ui`,
 * [D8](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d8)): it builds each request from the
 * history, appends replies, and only ever appends, so the server reuses its cached prefix.
 *
 * Every request carries the conversation's [Builder.defaults]; one [send], [resume] or [regenerate] can change
 * them for its own requests only. One operation at a time: collecting [send], [resume], [regenerate], [approve],
 * [deny] or [compact] while another runs ([isBusy]) fails with [LlamaBroException.Busy]; creating the flow never
 * throws.
 *
 * This class is the facade: it holds the history and the state flows and runs one operation at a time. The rest
 * belongs to internal collaborators: [Compactor] summarises the history, [AgentLoop] runs the turns and the tools
 * ([D14](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d14),
 * [D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)), [ReplyStreamer] folds one model
 * request into the history, [PreEncoder] warms the server's cache in the background, and [MediaPrep] checks and reads a
 * message's media ([D84](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d84)).
 */
public class Conversation internal constructor(
    private val model: Model,
    private val system: String?,
    restored: List<Message>,
    builder: Builder,
) {
    private val settings = builder.build()

    private val _messages = MutableStateFlow(listOfNotNull(system?.let { Message.System(it) }) + restored)

    /** The full history, including the system message (first) and compaction nodes. */
    public val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    private val meter = ContextMeter(model.info.contextSize)

    /** Tokens in use of the context, from the last reply's timings. */
    public val contextUsage: StateFlow<ContextUsage> = meter.usage

    private val _reply = MutableStateFlow<Message.Assistant?>(null)

    /**
     * The assistant message streaming now (content and reasoning so far), null when no reply is streaming. When a
     * reply ends it moves to [messages] first, then this turns null, so a UI showing both never shows it twice
     * or not at all.
     */
    public val reply: StateFlow<Message.Assistant?> = _reply.asStateFlow()

    private val busy = MutableStateFlow(false)

    /** True while a send, resume, regenerate, approve, deny or compaction runs. */
    public val isBusy: StateFlow<Boolean> = busy.asStateFlow()

    @Volatile
    private var completionId: String? = null

    private val streamer = ReplyStreamer(model, _reply, meter, { completionId = it }, ::append)

    private val preEncoder = PreEncoder(model, settings.tools, meter)

    private val compactor =
        Compactor(
            model = model,
            settings = settings,
            history = { _messages.value },
            append = ::append,
            requestMessages = { requestMessages(it) },
            request = ::request,
            onCompletionId = { completionId = it },
            preEncoder = preEncoder,
        )

    private val loop =
        AgentLoop(
            registry = settings.tools,
            maxTurns = settings.maxTurns,
            history = { _messages.value },
            append = ::append,
            chat = { out, options -> streamer.stream(out, request(requestMessages(), options)) },
            awaitClosed = model::awaitClosed,
            // the tool results since the last reply are not in its measure yet
            beforeNextRequest = { out, options ->
                out.compactAtBudget(
                    options,
                    Compactor.Why.BeforeRequest,
                    pending = _messages.value.takeLastWhile { it !is Message.Assistant },
                )
            },
            afterAnswer = { out, options ->
                // a compaction pre-encodes the shortened history itself
                val compacted = out.compactAtBudget(options, Compactor.Why.AfterRun)
                if (!compacted && settings.preEncodeAfterReply) preEncoder.start(requestMessages())
            },
        )

    // computed from the history and the registry, so a restored conversation (whose builder is filled before it is
    // constructed) starts with the right value
    private val _pendingApproval = MutableStateFlow(loop.awaitingApproval)

    /**
     * The tool call waiting for [approve] or [deny]
     * ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)), null when none waits or
     * while an operation runs. It is derived from the history and the registered tools, so it is right after a restore.
     *
     * It is null while [isBusy]. An app reacting to it should start [approve] or [deny] once [isBusy] is false, for
     * example by observing both together: the operation that ended publishes the waiting call just before it clears
     * busy.
     */
    public val pendingApproval: StateFlow<ToolCall?> = _pendingApproval.asStateFlow()

    /**
     * Appends a user message and streams the reply. The message holds [attachments], then [text], the order llama.cpp's
     * own web client sends pictures and clips in. An empty [text] is left out when there are attachments.
     *
     * [attachments] are pictures and clips the model must be able to read ([com.suhel.llamabro.ModelInfo]'s
     * `supportsVision` and `supportsAudio`); otherwise, or for a missing file or audio that isn't WAV, MP3 or FLAC (by
     * MIME type, and by its first bytes for a file, a descriptor or bytes), the flow fails with
     * [LlamaBroException.InvalidRequest] and nothing is appended. A descriptor is read into bytes, and those checked,
     * before the message is appended, off the caller's thread; the app may close it once the message is in [messages]
     * ([D84](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d84)).
     *
     * Media that passes those checks can still fail the first request: a picture llama.cpp can't decode (HEIC, WebP),
     * or a file that went away. Then, before any token or tool call arrives, the flow fails with
     * [LlamaBroException.InvalidRequest] and the message is removed again, so the chat stays usable; it is removed only
     * while it is still the last message. Any other failure (a text-only send that hits `ContextExceeded`, say) keeps
     * the message, so [resume] can send it again.
     * @param options changes the [Builder.defaults] for this send's requests only (every turn of its tool loop).
     */
    @CheckResult
    public fun send(
        text: String,
        vararg attachments: Content,
        options: RequestOptions.Builder.() -> Unit = {},
    ): Flow<ChatEvent> {
        val parts = userParts(text, attachments)
        val opts = settings.defaults.copy(options)
        return exclusive {
            val user = Message.User(MediaPrep.forMessage(model, parts))
            compactAtBudget(opts, Compactor.Why.BeforeRequest, pending = listOf(user))
            append(user)
            try {
                turns(opts)
            } catch (e: LlamaBroException.InvalidRequest) {
                // media no Kotlin check knows (a HEIC picture, say) failed the first request before any token: the
                // message would fail every later one, so it leaves the chat, unless something came after it
                if (attachments.isNotEmpty() && ErrorMapping.isMediaError(e)) {
                    _messages.update { if (it.lastOrNull() === user) it.dropLast(1) else it }
                }
                throw e
            }
        }
    }

    /**
     * How many tokens the prompt of [send] with the same arguments would take now: the system prompt, the history since
     * the last compaction, the tools and the new message. Nothing is sent or appended, and it can be called while an
     * operation runs: it then counts the history as it is at that moment. [attachments] are checked and read as [send]
     * does; a descriptor is read here, so pass [send] one that can be read again.
     *
     * @throws LlamaBroException.InvalidRequest as [send] does for attachments it can't send, and for one that llama.cpp
     *   can't decode, here or in the history.
     * @see com.suhel.llamabro.countTokens
     */
    public suspend fun countTokens(
        text: String,
        vararg attachments: Content,
        options: RequestOptions.Builder.() -> Unit = {},
    ): Int {
        val user = Message.User(MediaPrep.forMessage(model, userParts(text, attachments)))
        val history = MediaPrep.readHistory(_messages) { model.read(it) }
        val messages = requestMessages(CompactionPlanner.modelView(history + user))
        return model.countTokens(request(messages, settings.defaults.copy(options)))
    }

    /** The tokens of the system prompt and of the tools, counted once: neither changes while a conversation lives. */
    @Volatile
    private var fixedParts: Pair<Int, Int>? = null

    /**
     * What fills the context now, part by part: the system prompt, the tools, the messages and the room left
     * (tools/ui's context gauge,
     * [D274](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d274)). The whole is
     * [contextUsage]. The system prompt and the tools' definitions are counted with the model's tokenizer the first
     * time this is called (two `POST /tokenize` requests, which read only the tokenizer and can run while an
     * operation does); later calls reuse the counts.
     *
     * @throws LlamaBroException when a count fails, as after the model closed. tools/ui shows an estimate then; here
     *   the caller decides what to show.
     */
    public suspend fun contextBreakdown(): ContextBreakdown {
        val (systemPrompt, tools) =
            fixedParts ?: run {
                val system = (_messages.value.firstOrNull() as? Message.System)?.text.orEmpty()
                val definitions = settings.tools.tools
                Pair(
                    // tools/ui counts neither a blank system prompt nor an empty tool list
                    if (system.isBlank()) 0 else model.tokenCount(system),
                    if (definitions.isEmpty()) 0 else model.tokenCount(ChatJson.tools(definitions).toString()),
                ).also { fixedParts = it }
            }
        return ContextBreakdown.of(meter.usage.value, systemPrompt, tools)
    }

    /**
     * A user message's content as tools/ui sends it (chat.service.ts), so a chat rebuilt that way keeps its prefix:
     * media first, and no empty text beside it.
     */
    private fun userParts(text: String, attachments: Array<out Content>): List<Content> =
        if (text.isEmpty() &&
            attachments.isNotEmpty()
        ) {
            attachments.toList()
        } else {
            attachments.toList() + Content.Text(text)
        }

    /**
     * [send], collected: the final reply as a [Typed.Value] (its content and reasoning), or [Typed.Incomplete] when
     * the reply isn't a complete answer: `Length` (cut at the output limit), `TurnLimit`, `ToolCallsPending`
     * (continue with [resume], after [addToolResult] for pending tools) or `ToolAborted` (a tool threw
     * [LbToolAbort]). Engine failures still throw.
     */
    public suspend fun ask(
        text: String,
        vararg attachments: Content,
        options: RequestOptions.Builder.() -> Unit = {},
    ): Typed<String> = collectReply(send(text, *attachments, options = options))

    /**
     * Sends the current history again: after `ContextExceeded` (and a compaction), a turn limit, or pending tool
     * results. First it finishes the last reply's tool calls that have no result yet, in order, as the loop would
     * have ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)): after
     * `Done(ToolAborted)` it runs the aborted call again. It stops with `Done(ToolCallsPending)`, without asking the
     * model, at a call that needs approval or when a call without a handler still has no result.
     */
    @CheckResult
    public fun resume(options: RequestOptions.Builder.() -> Unit = {}): Flow<ChatEvent> {
        val opts = settings.defaults.copy(options)
        return exclusive { turns(opts) }
    }

    /**
     * Runs the call waiting for approval ([pendingApproval]), then continues the turn as [resume] does: the reply's
     * later calls, then the model ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)).
     * @param options changes the [Builder.defaults] for this flow's requests only, as [resume]'s does.
     * @throws IllegalArgumentException (when collected) if [callId] isn't [pendingApproval]'s id.
     */
    @CheckResult
    public fun approve(callId: String, options: RequestOptions.Builder.() -> Unit = {}): Flow<ChatEvent> {
        val opts = settings.defaults.copy(options)
        // null when the approved call aborted: the loop has ended the flow with Done(ToolAborted)
        return exclusive { loop.approve(this, callId)?.let { turns(opts, from = it) } }
    }

    /**
     * Answers the call waiting for approval ([pendingApproval]) without running it: the model gets
     * `Error: denied by the user`, or `Error: <reason>`. Then continues the turn as [resume] does
     * ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)).
     * @param options changes the [Builder.defaults] for this flow's requests only, as [resume]'s does.
     * @throws IllegalArgumentException (when collected) if [callId] isn't [pendingApproval]'s id.
     */
    @CheckResult
    public fun deny(
        callId: String,
        reason: String? = null,
        options: RequestOptions.Builder.() -> Unit = {},
    ): Flow<ChatEvent> {
        val opts = settings.defaults.copy(options)
        return exclusive { turns(opts, from = loop.deny(this, callId, reason)) }
    }

    /**
     * Drops the replies after the last user message (with their tool calls and results) and asks again, as
     * tools/ui's regenerate does. The request repeats the original's messages, so the server's cache covers them.
     * @throws IllegalStateException (when collected) if there is no user message, or a compaction follows it.
     */
    @CheckResult
    public fun regenerate(options: RequestOptions.Builder.() -> Unit = {}): Flow<ChatEvent> {
        val opts = settings.defaults.copy(options)
        return exclusive {
            val history = _messages.value
            val lastUser = history.indexOfLast { it is Message.User }
            check(lastUser >= 0) { "nothing to regenerate: no user message" }
            check(history.subList(lastUser + 1, history.size).none { it is Message.Compaction }) {
                "can't regenerate: a compaction follows the last user message"
            }
            // atomic, as toJson may replace a history descriptor meanwhile (which never changes the list's size)
            _messages.update { it.subList(0, lastUser + 1) }
            turns(opts)
        }
    }

    /**
     * [regenerate], collected, as [ask] is [send] collected: the new reply as [Typed.Value], or [Typed.Incomplete] for
     * the reasons [ask] gives. Engine failures still throw.
     * @throws IllegalStateException if there is no user message, or a compaction follows it (as [regenerate]).
     */
    public suspend fun askAgain(options: RequestOptions.Builder.() -> Unit = {}): Typed<String> =
        collectReply(regenerate(options))

    /** Asks the server to stop thinking now (llama-server's `reasoning_end` control) for the reply streaming now. */
    public suspend fun endReasoning() {
        val id = completionId ?: return
        val body =
            buildJsonObject {
                put("id", id)
                put("action", "reasoning_end")
            }.toString()
        model.rawRequest(Endpoint.Control, body).collect()
    }

    /**
     * The history and settings as JSON; restore with `model.restoreConversation(json)`. Saved: the system prompt,
     * every message, [Builder.defaults], `maxTurns`, `preEncodeAfterReply`. Not saved: tools, whose handlers are
     * code; register them again when restoring.
     *
     * Media ([D84](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d84)): bytes are saved as
     * base64, and a file as its path, so the file must still be there when the chat is restored; if it is gone, every
     * request fails with [LlamaBroException.InvalidRequest] naming the path, and the app recovers by starting a
     * conversation from [messages] with that part removed or replaced (`model.conversation(system, history = …)`). A
     * descriptor in a `history` the conversation started from that no request has read yet is read here, on the calling
     * thread, and kept as bytes, so it is read only once.
     *
     * @throws LlamaBroException.InvalidRequest if such a descriptor is closed or can't be read.
     */
    public fun toJson(): String {
        val snapshot = MediaPrep.readHistory(_messages, model::readNow)
        val skip = if (system != null) 1 else 0
        return ConversationJson.encode(
            system,
            snapshot.drop(skip),
            settings,
            model::readNow,
        )
    }

    /**
     * The scope of `model.conversation { … }`: defaults, limits and tools. It is read once, when the conversation is
     * created ([D202](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d202)); using it
     * afterwards throws [IllegalStateException]. Another setting means a new conversation from [messages], or
     * `send(options = …)` for one send.
     */
    public class Builder internal constructor() {
        // every setter, register and build run under it, so a tool() racing build() sees the freeze or is in
        // before it, and never mutates the map build() is copying
        private val lock = Any()
        private var created = false

        private fun checkOpen() {
            check(!created) {
                "the conversation is created: configure it inside conversation { } or restoreConversation { }"
            }
        }

        /**
         * Sent with every request; unset options use the model's and llama-server's defaults.
         * @throws IllegalStateException when set after the conversation is created.
         */
        public var defaults: RequestOptions = RequestOptions.Default
            set(value) {
                synchronized(lock) {
                    checkOpen()
                    field = value
                }
            }

        /**
         * Changes [defaults] in place: `defaults { sampling { temperature = 0.7f }; stop("END") }`.
         * @throws IllegalStateException when called after the conversation is created.
         */
        public fun defaults(configure: RequestOptions.Builder.() -> Unit) {
            defaults = defaults.copy(configure)
        }

        /**
         * Model requests per send before `Done(TurnLimit)` (tools/ui `agenticMaxTurns`, default 100); at least 1
         * ([D203](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d203)), checked when the
         * conversation is created.
         * @throws IllegalStateException when set after the conversation is created.
         */
        public var maxTurns: Int = 100
            set(value) {
                synchronized(lock) {
                    checkOpen()
                    field = value
                }
            }

        /**
         * Pre-encode the history after each reply (tools/ui "Pre-fill KV cache after response", default off).
         * @throws IllegalStateException when set after the conversation is created.
         */
        public var preEncodeAfterReply: Boolean = false
            set(value) {
                synchronized(lock) {
                    checkOpen()
                    field = value
                }
            }

        /**
         * Lets the conversation [compact] itself with the defaults, as tools/ui's "Compact automatically" does
         * (default off, as there;
         * [D273](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d273)). The summary isn't
         * streamed as the reply: it appears in [messages] as a [Message.Compaction].
         *
         * At its budget ([autoCompactBudgetPercent] of the context, as the last request measured it), it compacts
         * before a [send]'s message goes out, between the requests of a tool loop, and after a turn ended with an
         * answer. That last compaction runs after the flow's `Done`, so the flow completes, and [isBusy] turns
         * false, once the summary is written. A compaction of this kind that fails is skipped.
         *
         * When a send, resume, regenerate, approve or deny still finds the history too long for the context
         * (`ContextExceeded`), it compacts once, keeping at most the latest step as written, and sends again in the
         * same flow. With nothing to compact ([canCompact] is false), or a history still too long, the flow fails
         * with `ContextExceeded` as it would without this.
         * @throws IllegalStateException when set after the conversation is created.
         */
        public var autoCompact: Boolean = false
            set(value) {
                synchronized(lock) {
                    checkOpen()
                    field = value
                }
            }

        /**
         * With [autoCompact] on, the share of the model's context, in percent from 1 to 100, the conversation may
         * fill before it compacts itself (default [Compaction.DEFAULT_BUDGET_PERCENT], as tools/ui). The threshold
         * also leaves room for a reply of the request's `maxTokens` when that is set.
         * @throws IllegalStateException when set after the conversation is created.
         */
        public var autoCompactBudgetPercent: Int = Compaction.DEFAULT_BUDGET_PERCENT
            set(value) {
                synchronized(lock) {
                    checkOpen()
                    field = value
                }
            }

        private val entries = linkedMapOf<String, ToolRegistry.Entry>()

        private fun register(tool: Tool, handler: (suspend (ToolCall) -> String)?, requiresApproval: Boolean) {
            synchronized(lock) {
                checkOpen()
                require(tool.name !in entries) { "tool registered twice: ${tool.name}" }
                // a call to a tool without a handler already stops for the app, so approving it would mean nothing
                require(handler != null || !requiresApproval) {
                    "tool ${tool.name} requires approval but has no handler"
                }
                entries[tool.name] = ToolRegistry.Entry(tool, handler, requiresApproval)
            }
        }

        /**
         * The settings the conversation keeps; the builder is closed from here on.
         * @throws IllegalArgumentException if [maxTurns] is below 1 or [autoCompactBudgetPercent] isn't 1 to 100.
         */
        internal fun build(): ConversationSettings =
            synchronized(lock) {
                require(maxTurns >= 1) { "maxTurns must be at least 1, was $maxTurns" }
                require(autoCompactBudgetPercent in 1..Compaction.PERCENT) {
                    "autoCompactBudgetPercent must be from 1 to 100, was $autoCompactBudgetPercent"
                }
                created = true
                ConversationSettings(
                    defaults,
                    maxTurns,
                    preEncodeAfterReply,
                    autoCompact,
                    autoCompactBudgetPercent,
                    ToolRegistry(entries.toMap()),
                )
            }

        /**
         * Registers a tool. With a [handler], the agent loop runs it and sends its result back. What a
         * handler throws decides what the model sees
         * ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)): an [LbToolError] sends
         * `Error: <message>` (as do [JsonArgs]' accessors, with `invalid arguments: …`), and its `cause`, if any,
         * reaches the app as `ChatEvent.ToolResult.error`; an [LbToolAbort] ends the turn with `Done(ToolAborted)`; any
         * other exception sends `Error: the tool failed` and reaches the app as `ChatEvent.ToolResult.error`, so its
         * text never enters the prompt. Without a handler, a call to it stops the loop with `Done(ToolCallsPending)`:
         * add results with [addToolResult], then [resume]. A call to a name never registered gets `Error: Unknown tool:
         * <name>` and the loop goes on.
         *
         * @param schema the parameters' JSON Schema object, as a string.
         * @param requiresApproval a call to it stops the loop with `Done(ToolCallsPending)` before the handler runs
         *   and shows as [pendingApproval]; [approve] runs it, [deny] answers the model instead
         *   ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)).
         * @throws IllegalArgumentException if [requiresApproval] is set without a [handler], or the name is taken.
         * @throws IllegalStateException when called after the conversation is created.
         */
        public fun tool(
            name: String,
            description: String,
            schema: String,
            requiresApproval: Boolean = false,
            handler: (suspend (JsonArgs) -> String)? = null,
        ) {
            val forCall: (suspend (ToolCall) -> String)? =
                handler?.let { h -> { call -> h(JsonArgs(call.argumentsJson)) } }
            register(Tool.function(name, description, schema), forCall, requiresApproval)
        }

        /**
         * Registers a tool whose handler takes the whole call: llamabro-typed's typed tools decode
         * [ToolCall.argumentsJson] themselves
         * ([D61](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d61)). The loop treats it as
         * [tool] does a handler.
         * @throws IllegalStateException when called after the conversation is created.
         */
        @InternalLlamaBroApi
        public fun toolForCall(tool: Tool, requiresApproval: Boolean, handler: suspend (ToolCall) -> String) {
            register(tool, handler, requiresApproval)
        }
    }

    /**
     * Summarises the history before the last steps, the way tools/ui does (stores/chat/index.svelte.ts compaction). It
     * keeps at most [preservedSteps] steps as written, and fewer when they would take more than a fifth of the model's
     * context ([D272](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d272)). The summary
     * request is the chat's own request cut before the kept steps plus [instruction], so the server reuses its cached
     * prefix. On success a [Message.Compaction] is appended, with what the summarised tool calls acted on, and the
     * shortened history is pre-encoded in the background (cancelled by the next send).
     *
     * @throws com.suhel.llamabro.LlamaBroException.CompactionTruncated if the summary hit the output limit; the
     *   history is unchanged.
     * @throws IllegalStateException if no step lies before the kept ones (nothing to compact), or a tool call of
     *   the last reply still has no result (waiting for approval, or a manual tool): approve, deny or answer it first.
     */
    @CheckResult
    public fun compact(
        preservedSteps: Int = Compaction.DEFAULT_PRESERVED_STEPS,
        instruction: String = Compaction.DEFAULT_PROMPT,
    ): Flow<ChatEvent> {
        require(preservedSteps >= 0) { "preservedSteps must be >= 0" }
        return exclusive { compactor.compact(this, preservedSteps, instruction, Compactor.Why.Asked) }
    }

    /**
     * Whether [compact] with [preservedSteps] has anything to summarise (tools/ui `canCompact`), e.g. to enable a
     * Compact button. A step is a user message, or an assistant message with its tool results. False while a
     * tool call of the last reply has no result, since a compaction would drop it
     * ([D62](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d62)).
     */
    public fun canCompact(preservedSteps: Int = Compaction.DEFAULT_PRESERVED_STEPS): Boolean =
        compactor.canCompact(preservedSteps)

    /**
     * Adds the result of a pending tool call (after `Done(ToolCallsPending)`); then call [resume].
     * @throws LlamaBroException.Busy while a send, resume, regenerate, approve, deny or compaction runs.
     */
    public fun addToolResult(toolCallId: String, result: String) {
        if (!busy.compareAndSet(false, true)) throw LlamaBroException.Busy()
        try {
            val known = _messages.value.any { m -> m is Message.Assistant && m.toolCalls.any { it.id == toolCallId } }
            require(known) { "no tool call with id $toolCallId" }
            require(_messages.value.none { it is Message.ToolResult && it.toolCallId == toolCallId }) {
                "tool call $toolCallId already has a result"
            }
            append(Message.ToolResult(toolCallId, result))
            // the app may answer the waiting call itself, or a manual call before it
            _pendingApproval.value = loop.awaitingApproval
        } finally {
            busy.value = false
        }
    }

    /**
     * The agent loop, with one compaction and retry on `ContextExceeded` when [Builder.autoCompact] is on. That
     * compaction keeps at most the latest step as written (tools/ui `recoverFromOverflow`): the sizes that let the
     * request go out were guessed too low.
     */
    private suspend fun FlowCollector<ChatEvent>.turns(options: RequestOptions, from: Int = 0) {
        // one count for the flow: the run after the compaction goes on from the replies already had
        val made = Turns()
        try {
            loop.run(this, options, from, made)
        } catch (e: LlamaBroException.ContextExceeded) {
            val why = Compactor.Why.Overflow
            if (!settings.autoCompact || !compactor.canCompact(Compaction.DEFAULT_PRESERVED_STEPS, why)) throw e
            compactor.compact(this, Compaction.DEFAULT_PRESERVED_STEPS, Compaction.DEFAULT_PROMPT, why)
            loop.run(this, options, turns = made)
        }
    }

    /**
     * With [Builder.autoCompact] on, compacts the history once it has reached its budget of the context (tools/ui
     * `compactBeforeSend`, `compactBeforeStep` and `autoCompactAfterRun`,
     * [D273](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d273)): what the last request
     * measured, plus an estimate of the [pending] messages it has not read. Nothing happens while no request has
     * measured the history as it is, or with nothing to compact. A compaction that fails leaves the history as it
     * was, since the request that follows may still fit. Returns whether it compacted.
     */
    private suspend fun FlowCollector<ChatEvent>.compactAtBudget(
        options: RequestOptions,
        why: Compactor.Why,
        pending: List<Message> = emptyList(),
    ): Boolean {
        val used = meter.tokens?.takeIf { settings.autoCompact } ?: return false
        val threshold =
            CompactionPlanner.threshold(
                model.info.contextSize,
                settings.autoCompactBudgetPercent,
                options.sampling.maxTokens ?: 0,
            )
        val due = used + CompactionPlanner.estimateTokens(pending) >= threshold
        if (!due || !compactor.canCompact(Compaction.DEFAULT_PRESERVED_STEPS, why)) return false
        return try {
            compactor.compact(this, Compaction.DEFAULT_PRESERVED_STEPS, Compaction.DEFAULT_PROMPT, why)
        } catch (_: LlamaBroException) {
            false
        }
    }

    private fun exclusive(block: suspend FlowCollector<ChatEvent>.() -> Unit): Flow<ChatEvent> =
        flow {
            if (!busy.compareAndSet(false, true)) throw LlamaBroException.Busy()
            _pendingApproval.value = null // nothing can be approved while an operation runs
            try {
                model.preEncodeSlot.cancel()
                MediaPrep.readHistory(_messages) { model.read(it) }
                block()
            } finally {
                completionId = null
                _reply.value = null
                _pendingApproval.value = loop.awaitingApproval
                busy.value = false
            }
        }

    /** Atomic: [toJson], which isn't behind [busy], may replace a history descriptor at the same time. */
    private fun append(m: Message) {
        _messages.update { it + m }
        if (m is Message.Compaction) meter.compacted()
    }

    /**
     * What is sent: the model view after the last compaction (tools/ui sliceAtLastCompaction), with empty system
     * messages dropped (chat.service.ts normalizeMessagesForApi).
     */
    private fun requestMessages(view: List<Message> = CompactionPlanner.modelView(_messages.value)): List<Message> =
        CompactionPlanner.forRequest(view).filterNot { it is Message.System && it.text.isBlank() }

    private fun request(messages: List<Message>, options: RequestOptions): ChatRequest =
        ChatRequest(messages, settings.tools.tools, options)

    /** [flow] collected: this turn's last reply, after its user message, so an older reply never counts. */
    private suspend fun collectReply(flow: Flow<ChatEvent>): Typed<String> {
        // collected for its effect on `messages`; lastOrNull still drains the flow
        val done = flow.filterIsInstance<ChatEvent.Done>().lastOrNull()
        val history = messages.value
        val reply =
            history
                .subList(history.indexOfLast { it is Message.User } + 1, history.size)
                .lastOrNull { it is Message.Assistant } as Message.Assistant?
        val content = reply?.content.orEmpty()
        val reason = done?.reason ?: FinishReason.Stop
        return if (reason in INCOMPLETE) {
            Typed.Incomplete(reason, content)
        } else {
            Typed.Value(content, content, reply?.reasoning)
        }
    }
}

/** The reasons `ask` reports as [Typed.Incomplete]: the turn ended without a final answer. */
private val INCOMPLETE =
    setOf(
        FinishReason.Length,
        FinishReason.TurnLimit,
        FinishReason.ToolCallsPending,
        FinishReason.ToolAborted,
    )
