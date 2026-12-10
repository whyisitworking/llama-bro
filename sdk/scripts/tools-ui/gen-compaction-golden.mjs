// Golden outputs of llama.cpp's own Llama Chat compaction code (ui/apps/chat/src/lib/utils/compaction.ts) for 400
// seeded random message lists. CompactionGoldenTest replays every case through the Kotlin port; regenerate after a
// llama.cpp upgrade and a diff shows exactly what upstream changed.
//   TOOLS_UI_LIB=<llama.cpp>/ui/apps/chat/src/lib node --experimental-transform-types gen-compaction-golden.mjs > golden.json
import { register } from 'node:module';
import { checkParseToolCalls } from './hooks.mjs';

register('./hooks.mjs', import.meta.url);
checkParseToolCalls();
const LIB = process.env.TOOLS_UI_LIB;
const {
    sliceAtLastCompaction, compactionCut, canCompactMessages, compactionThreshold, estimateTokens, keptSteps,
    overflowKeptSteps, shouldAutoCompact, toolActivityOf,
} = await import(`${LIB}/utils/compaction.ts`);
const { COMPACTION } = await import(`${LIB}/constants/compaction.constants.ts`);
const { formatToolActivity } = await import(`${LIB}/../../../../lib/harness/src/index.ts`);

// mulberry32: small seeded PRNG, so the corpus is the same on every run
let seed = 0x5eed;
const rand = () => {
    seed = (seed + 0x6d2b79f5) | 0;
    let t = seed;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
};
const pick = (weights) => {
    let r = rand() * weights.reduce((a, [, w]) => a + w, 0);
    for (const [v, w] of weights) if ((r -= w) < 0) return v;
    return weights[weights.length - 1][0];
};

const cases = [];
let n = 0;
for (let c = 0; c < 400; c++) {
    const messages = [];
    if (rand() < 0.3) messages.push({ id: `m${n}`, role: 'system', type: 'system', content: `system ${n++}` });
    const len = Math.floor(rand() * 13);
    for (let i = 0; i < len; i++) {
        const kind = pick([['user', 35], ['assistant', 30], ['tool', 15], ['compaction', 20]]);
        const id = `m${n++}`;
        if (kind === 'compaction') {
            const r = rand();
            const summary = r < 0.2 ? '' : r < 0.25 ? `keep $& and $$ literal ${id}` : `summary ${id}`;
            const node = { id, role: 'user', type: 'compaction', content: summary };
            if (rand() >= 0.3) node.kept = Math.floor(rand() * 7);
            messages.push(node);
        } else {
            messages.push({ id, role: kind, type: 'text', content: `${kind} ${id}` });
        }
    }
    const preserve = Math.floor(rand() * 7);
    const view = sliceAtLastCompaction(messages);
    cases.push({
        messages,
        preserve,
        viewIsInput: view === messages,
        view: view.map((m) => ({ type: m.type, role: m.role, content: m.content, kept: m.kept })),
        cut: compactionCut(view, preserve),
        canCompact: canCompactMessages(messages, preserve),
    });
}

// A second seeded corpus, so the cases above stay as they were: 200 message lists whose assistant messages call
// tools, for what a compaction records beside its summary (toolActivityOf, formatToolActivity), the view that frames
// it, and the steps a compaction keeps as written (estimateTokens, keptSteps, overflowKeptSteps).
seed = 0xac7;
const oneOf = (items) => items[Math.floor(rand() * items.length)];
const PATHS = ['src/main.kt', 'README.md', 'docs/a b.md', '.', '', '/abs/x.py', '~/notes.txt', 'src/été.kt', 'a"b.txt', 'dir\\file'];
const PATTERNS = ['TODO', 'fun \\w+', "it's", '**', ' ', 'a`b'];
const COMMANDS = [
    'ls -la', 'git status', 'echo `date`', '`', 'cat a.txt\n  | grep  x\t| wc -l', '   ', 'x'.repeat(121), 'y'.repeat(120),
    'printf "%s"\u00a0nbsp', 'ok ``` fence', 'tail -f log`',
];
const TOOLS = [
    'read_file', 'write_file', 'edit_file', 'grep_search', 'file_glob_search', 'exec_shell_command', 'get_info',
    'get_weather', 'search_docs', '7', '12', 'remember',
];
// arguments as a model writes them: mostly whole JSON, sometimes spaced, nested, mistyped, cut short or not JSON
function randArgs(name) {
    const r = rand();
    if (r < 0.04) return '';
    // not JSON: JSON.parse refuses each, and what a more lenient parser would read from it must not be listed
    if (r < 0.1) {
        return oneOf([
            '[]', '"text"', 'null', '{"path": src}', '{"path":"a\tb"}', "{'path':'x'}", '{"path":"a",}',
            '{"pattern":"TODO","n": 01}', '{"command":"ls","x": NaN}', '{"include":"*.kt","x": yes}',
            '{"pattern":"a\tb"}', '{"command":"a\tb"}',
        ]);
    }
    const args = {};
    const pathKey = oneOf(['path', 'path', 'file_path', 'filePath']);
    if (rand() < 0.8) args[pathKey] = rand() < 0.08 ? 7 : oneOf(PATHS);
    if (name === 'grep_search' || rand() < 0.1) args.pattern = oneOf(PATTERNS);
    if (name === 'file_glob_search' || rand() < 0.1) args.include = oneOf(['**', '*.kt', 'src/**/*.md', '']);
    if (name === 'exec_shell_command' || rand() < 0.1) args.command = rand() < 0.05 ? 3 : oneOf(COMMANDS);
    if (name === 'write_file') args.content = 'line one\nline "two"\n'.repeat(Math.floor(rand() * 4));
    if (rand() < 0.1) args.meta = { path: 'nested/inner.txt', command: 'inner' };
    if (rand() < 0.1) args.query = 'weather in Paris';
    let text = rand() < 0.2 ? JSON.stringify(args, null, oneOf([1, '\t'])) : JSON.stringify(args);
    if (rand() < 0.1) text = text.replace('":', '" : ');
    if (rand() < 0.12) text = text.slice(0, Math.floor(rand() * (text.length + 1)));
    return text;
}
function randCalls() {
    const calls = [];
    const count = 1 + Math.floor(rand() * 4);
    for (let i = 0; i < count; i++) {
        const name = oneOf(TOOLS);
        calls.push({ id: `c${n++}`, type: 'function', function: { name, arguments: randArgs(name) } });
    }
    return calls;
}
// what an earlier compaction recorded: long lists and counts past what a list shows
function randActivity() {
    const many = (prefix, max) => Array.from({ length: Math.floor(rand() * max) }, (_, i) => `${prefix}${i}`);
    // one node in six holds more than a list shows (TOOL_ACTIVITY_MAX_LISTED)
    const most = rand() < 0.17 ? 45 : 5;
    const commands = many('cmd ', 12).slice(-10);
    const tools = {};
    for (const name of many('tool_', most)) tools[name] = 1 + Math.floor(rand() * 3);
    if (rand() < 0.3) tools[oneOf(TOOLS)] = 2;
    return {
        commandCount: commands.length + Math.floor(rand() * 5),
        commands,
        modified: many('m/file', most),
        read: many('r/file', most),
        searched: many("'q", 4),
        tools,
    };
}
const row = (m) => ({ type: m.type, role: m.role, content: m.content, kept: m.kept });
const activityCases = [];
for (let c = 0; c < 200; c++) {
    const messages = [];
    if (rand() < 0.3) messages.push({ id: `m${n}`, role: 'system', type: 'system', content: `system ${n++}` });
    const len = Math.floor(rand() * 14);
    for (let i = 0; i < len; i++) {
        const kind = pick([['user', 30], ['assistant', 35], ['tool', 20], ['compaction', 15]]);
        const id = `m${n++}`;
        const content = `${kind} ${id} ` + 'w'.repeat(Math.floor(rand() * 60));
        if (kind === 'compaction') {
            const node = { id, role: 'user', type: 'compaction', content: rand() < 0.15 ? '' : `summary ${id}` };
            if (rand() >= 0.3) node.kept = Math.floor(rand() * 7);
            if (rand() < 0.7) node.toolActivity = randActivity();
            messages.push(node);
        } else if (kind === 'assistant') {
            const message = { id, role: kind, type: 'text', content };
            if (rand() < 0.3) message.reasoningContent = 'r'.repeat(Math.floor(rand() * 40));
            if (rand() < 0.6) message.toolCalls = JSON.stringify(randCalls());
            messages.push(message);
        } else {
            messages.push({ id, role: kind, type: 'text', content });
        }
    }
    const activity = toolActivityOf(messages);
    const view = sliceAtLastCompaction(messages);
    const maxSteps = Math.floor(rand() * 7);
    const tailTokens = rand() < 0.3 ? null : Math.floor(rand() * 120);
    const kept = keptSteps(view, maxSteps, tailTokens);
    activityCases.push({
        messages,
        activity,
        activityText: formatToolActivity(activity),
        view: view.map(row),
        tokens: estimateTokens(messages),
        maxSteps,
        tailTokens,
        kept,
        overflowKept: overflowKeptSteps(view, kept),
    });
}

// The context size a conversation compacts itself at, over the values the SDK accepts: a known context size, a
// budget of 1 to 100 percent and a response limit of 0 (none) or more.
seed = 0xb0d6e7;
const thresholdCases = [];
for (let c = 0; c < 200; c++) {
    const contextTotal = oneOf([1, 512, 2048, 4096, 8192, 32768, 131072, 1 + Math.floor(rand() * 200000)]);
    const budgetPercent = oneOf([1, 50, 80, 99, 100, 1 + Math.floor(rand() * 100)]);
    const maxTokens = oneOf([0, 1, 256, 1024, contextTotal - 1, contextTotal, contextTotal + 1, Math.floor(rand() * 9000)]);
    const threshold = compactionThreshold(contextTotal, budgetPercent, maxTokens);
    const used = oneOf([0, threshold - 1, threshold, threshold + 1, Math.floor(rand() * contextTotal)]);
    thresholdCases.push({ contextTotal, budgetPercent, maxTokens, threshold, used, compact: shouldAutoCompact(used, threshold) });
}

// the first corpus keeps its layout; the newer ones go one case a line, so a diff still names the case that changed
const head = JSON.stringify({
    source: 'llama.cpp ui/apps/chat/src/lib/utils/compaction.ts',
    contextTemplate: COMPACTION.CONTEXT_TEMPLATE,
    defaultPrompt: COMPACTION.DEFAULT_PROMPT,
    defaultPreservedSteps: COMPACTION.DEFAULT_PRESERVED_STEPS,
    defaultBudgetPercent: COMPACTION.DEFAULT_BUDGET_PERCENT,
    retainedContextPercent: COMPACTION.RETAINED_CONTEXT_PERCENT,
    overflowKeptSteps: COMPACTION.OVERFLOW_KEPT_STEPS,
    charsPerToken: COMPACTION.CHARS_PER_TOKEN,
    cases,
}, null, 1);
const lines = (items) => `[\n${items.map((item) => `  ${JSON.stringify(item)}`).join(',\n')}\n ]`;
process.stdout.write(
    `${head.slice(0, -2)},\n "activityCases": ${lines(activityCases)},\n "thresholdCases": ${lines(thresholdCases)}\n}\n`,
);
