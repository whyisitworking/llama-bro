// Node module hooks that let Llama Chat's TypeScript (llama.cpp ui/apps/chat; tools/ui before b12479) run without its
// build (the differential tests): `#lib/...` aliases point at the one module each needs, and extensionless relative
// imports get `.ts`. Read-only: the llama.cpp checkout is never written to.
import { existsSync, readFileSync } from 'node:fs';
import { fileURLToPath, pathToFileURL } from 'node:url';

const LIB = process.env.TOOLS_UI_LIB; // <llama.cpp>/ui/apps/chat/src/lib
const lib = (path) => pathToFileURL(`${LIB}/${path}`).href;
// the harness (ui/lib/harness), which Llama Chat reads through its package name
const HARNESS = pathToFileURL(`${LIB}/../../../../lib/harness/src/index.ts`).href;
const COMPACTION_TS = lib('utils/compaction.ts');

// the enums barrel imports the whole UI; compaction.ts needs one module of it
const ALIASES = {
    '#lib/enums/index.ts': 'enums/chat.enums.ts',
};

// What stands in for modules that import the whole UI. Each is as small as what compaction.ts reads from it.
const SHIMS = {
    // the constants barrel: compaction.ts reads these two
    'tools-ui:constants':
        `export { COMPACTION } from ${JSON.stringify(lib('constants/compaction.constants.ts'))};\n` +
        `export { NEWLINE } from ${JSON.stringify(lib('constants/special-characters.constants.ts'))};\n`,
    // Llama Chat's phraser adds its browser tools to the harness's; the SDK ports the harness's own, which knows
    // llama-server's tools by name and counts every other tool
    'tools-ui:tool-call-phrasing':
        `import { createTracePhraser } from ${JSON.stringify(HARNESS)};\n` +
        'export const { collectToolActivity } = createTracePhraser();\n',
    // utils/agentic.ts imports the whole UI for other functions; parseToolCalls is copied, and
    // checkParseToolCalls() below fails the run when upstream's changes
    'tools-ui:agentic':
        'export function parseToolCalls(toolCallsJson) {\n' +
        '    if (!toolCallsJson) return [];\n' +
        '    try {\n' +
        '        const parsed = JSON.parse(toolCallsJson);\n' +
        '        return Array.isArray(parsed) ? parsed : [];\n' +
        '    } catch {\n' +
        '        return [];\n' +
        '    }\n' +
        '}\n',
};
const FROM_COMPACTION = {
    './agentic': 'tools-ui:agentic',
    './tool-call-phrasing': 'tools-ui:tool-call-phrasing',
};

// the lines of upstream's parseToolCalls that decide its result; the rest of it is a cache
const PARSE_TOOL_CALLS_LINES = [
    'export function parseToolCalls(toolCallsJson?: string): ApiChatCompletionToolCall[] {',
    'if (!toolCallsJson) return [];',
    'const parsed = JSON.parse(toolCallsJson);',
    'result = Array.isArray(parsed) ? parsed : [];',
    'result = [];',
];

/** Throws when upstream's parseToolCalls no longer reads as the copy above does. */
export function checkParseToolCalls() {
    const source = readFileSync(`${LIB}/utils/agentic.ts`, 'utf8');
    const start = source.indexOf(PARSE_TOOL_CALLS_LINES[0]);
    const body = start < 0 ? '' : source.slice(start, source.indexOf('\n}\n', start));
    let at = 0;
    for (const line of PARSE_TOOL_CALLS_LINES) {
        at = body.indexOf(line, at);
        if (at < 0) throw new Error(`tools-ui hooks: utils/agentic.ts parseToolCalls changed (no "${line}"): update the copy`);
        at += line.length;
    }
}

export async function resolve(specifier, context, next) {
    if (specifier === '#lib/constants/index.ts') return { url: 'tools-ui:constants', shortCircuit: true };
    if (specifier === '@ggml-org/llama-harness') return { url: HARNESS, shortCircuit: true };
    if (context.parentURL === COMPACTION_TS && FROM_COMPACTION[specifier]) {
        return { url: FROM_COMPACTION[specifier], shortCircuit: true };
    }
    if (ALIASES[specifier]) return { url: lib(ALIASES[specifier]), shortCircuit: true };
    if (specifier.startsWith('#lib/')) throw new Error(`tools-ui hooks: no alias for ${specifier}`);
    if (specifier.startsWith('.') && context.parentURL?.endsWith('.ts')) {
        const base = fileURLToPath(new URL(specifier, context.parentURL));
        // an extensionless import, or the harness's `./x.js` for a source file `./x.ts`
        const ts = base.endsWith('.js') ? `${base.slice(0, -3)}.ts` : `${base}.ts`;
        if (!existsSync(base) && existsSync(ts)) return { url: pathToFileURL(ts).href, shortCircuit: true };
    }
    return next(specifier, context);
}

export async function load(url, context, next) {
    if (SHIMS[url]) return { format: 'module', source: SHIMS[url], shortCircuit: true };
    return next(url, context);
}
