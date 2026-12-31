# How to work on Llama Bro

This file is for any coding agent and any contributor. It holds the method that proved fastest for the best result
over the v2 work. The project's map, commands and style are in [CLAUDE.md](CLAUDE.md); setup and pull requests are
in [CONTRIBUTING.md](CONTRIBUTING.md). Change this file only between pieces of work, by an edit here, never by a
parallel note.

## Research

- Read before you change anything. Read `git log` for the lines you'll touch, and the `D<n>` and `F<n>` entries they
  cite. A change that reverses a decision or reopens a finding needs the maintainer's yes.
- Upstream llama.cpp is the baseline. Where llama-server, its UI code or its downloader defines a behaviour, compare
  with it, byte for byte where a check exists. A difference is a finding, not a judgement call.
- Every fact you rely on gets a source: `file:line`, a commit, a run's output or a cited page. Mark anything you
  couldn't check as unverified. Never write a value, path, API or cause from memory.
- Before a long test, say what decision it settles. If reasoning or upstream's default settles it, skip the test.
- Time-box an investigation at about 30 minutes. Then bring the measurements and a choice: fix now, with an estimate,
  or defer, with the risk.
- Measure one change at a time, on the same device, in the same state. Keep every measurement.
- Never build or run an earlier version, ever, for any reason (D298). Compare a new build only with the saved values in
  [research/bench/speed-record.md](research/bench/speed-record.md), and save its own there.

## Plan

Write the plan before the code when the work is more than one commit. It contains:

1. **Facts the plan rests on**, each with its source. Check them again just before you build: the code and upstream
   move.
2. **Steps ordered by risk and impact.** Each step is one change with an exit condition. If a step fails its exit
   condition, stop and report.
3. **Which checks it needs:** its rows in [CONTRIBUTING.md](CONTRIBUTING.md), "Checks", and what is left out.
4. **An estimate in two parts,** building and verifying, as ranges. Verifying has cost as much as building. At 1.5
   times the estimate, or when the scope grows, stop and report what's done, what's left and the new estimate.
5. **Risks**, with the unverified ones named.

Slow, shared resources (a Gradle checkout, a device, a long build) take one run at a time. While one runs, do work that
needs none of them; never wait idle.

Anything visible gets a picture (light and dark) and the maintainer's yes before it's built. Demo UI uses the one
pattern [docs/design/design-system.md](docs/design/design-system.md) gives for the situation. If none fits, or two
could, ask.

## Build

- One behaviour per commit. Never combine planned commits into one change, and never mix a behaviour with a
  tidy-up.
- After each commit, run only the checks of the areas it touched (the plan's table). Commit, then move on.
- Fix the cause, not the instance. Before fixing a list of problems, find what they share. Search for every place with
  the same cause and fix them together.
- If the same part needs a third fix round, or a fix adds a new bug, stop patching and review that part's design.
  A fix that needs a restricted API, a retry, a flag pair or a timer to keep state in step is a sign to look for a
  single owner of that state.
- Never loosen a check to make it pass: no raised limit, skipped test or special case. If the check itself is wrong,
  fix it and say why.
- Code: declarative and idiomatic Kotlin (`combine`/`stateIn`, sealed states, `use`/`require`), small composables,
  stateless screens. Comments say why. Judge a change by its whole diff against `main`: a file that doubles during
  fixes needs a design review.

## Test

- Every fix ships with a test whose assertion fails without the fix. Show it failing. A timeout or a hang is not
  proof. A demo fix's test goes in the requirement map (`demo/requirements.md`, checked by
  `demo/scripts/map_check.py`). An SDK fix's test is named in its commit and in its `D<n>` or `F<n>`.
- Iterate on the smallest slice: one test, one step, one screen. Before the work is called done, run once what it can
  break: its rows in [CONTRIBUTING.md](CONTRIBUTING.md), "Checks" (D301). After a failure, rerun only the failed tests
  and what the fix touched. There is no full pass.
- Ratchets only tighten. Budgets, coverage floors and test counts never drop. A skipped test is never left skipped.
  Every benchmark result is recorded with its date, commit and device state.
- Run every check all the way through, collect every failure, group them by cause, and fix them together. No script,
  gate or journey stops at its first failure.
- Look before fixing. Read the actual log, stack, screen dump or trace. Never guess a tag, a label, a cause or a
  limit from the code.
- Tests wait on signals, not clocks (`docs/testing.md`). Every run has a time limit, and every test releases what it
  holds in `finally`.
- A flaky test is a race until proven otherwise. Find the cause; never add retries.
- Keep the checks in step with what they check. When a script names parts of the app (tags, labels, files,
  benchmark names), a host check confirms those names still exist.
- Turn every incident into a cheap automatic guard the day it happens: a lint rule, a host check in the `scripts`
  step, or a test.
- Before a long run, clear what earlier runs left. After it, stop what you started, by recorded PID or process group.

## Review

- Review the whole diff with fresh eyes, not only the latest fixes. Ask what could be deleted or made simpler.
- A review finding that contradicts a recorded decision isn't a finding.
- Only crashes, lost data, privacy or security problems, broken main features and failing required tests block. Put
  the rest on a list for the maintainer.

## Record

- Every decision is a `D<n>` in [docs/decisions.md](docs/decisions.md) and every finding is an `F<n>` in
  [docs/research/findings.md](docs/research/findings.md). Add them at the end, never renumber, and cite them from the
  code and the commit.
- A finding states what was found, the evidence, what wasn't measured, and what it means.
- Nothing fixed is left implicit. The reason goes in the commit message, with its `D<n>`/`F<n>` and the test that
  guards the fix, and in a code comment that cites the entry.
- A handoff is short: where things stand, what's verified, what isn't, what's next. Point to the registers; don't
  repeat them.
- Never claim done, unchanged or proven without checking. Say what isn't verified.

## Ask

- Trade-offs, anything visible, scope changes and rule changes are the maintainer's to decide. Bring the evidence and
  one recommendation, and batch your questions into one ask.
- Don't ask what you can find out yourself.
- Spend little. Read only the part of a file you need (grep, a line range), and don't read again what you already
  have. Keep updates short: what changed, where it stands, what's left, what you need.
- Never post anything to an outside service (issue, comment, pull request, upstream) unless the maintainer asks for
  that specific post.
