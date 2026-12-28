#!/usr/bin/env python3
"""The demo app end to end on the phone, with real models from huggingface.co, driven from outside.

usage: real_model_e2e.py [--serial S] [--only 1,2,3] [--out DIR] [--fresh APK]

Steps (each timed, screenshotted, and asserted on structure, not on the model's words):
  1  first open -> Qwen3.5 0.8B -> Get -> send before the download ends -> a reply; seconds from first open to the first token
  2  think it through at Quick and at Deep: the fold "Thought for <n> s"
  3  an image to Qwen3.5 0.8B, in a new chat: the reply names its colour
  4  get Gemma 3 4B; force-stop during the download; relaunch: it resumes (the hub's log shows a 206) and finishes
  5  switch to Gemma 3 4B mid-chat (the divider and a reply); edit the first message; regenerate
  6  Chat list layout; find the chat by search; share a reply (the share sheet appears)
  7  remove Gemma 3 4B: its chat shows the missing-model line
  8  the main screens in the system, light and dark themes, a picture of each
Airplane mode is never toggled. Pictures of the photo picker are never kept (it shows the phone's own gallery).
"""
import argparse
import json
import os
import re
import struct
import subprocess
import sys
import time
import zlib
from pathlib import Path

from phone import Phone

PACKAGE = "com.suhel.llamabro.demo.debug"  # the debug build, beside any installed release
results = {}
log_lines = []


def say(message: str):
    line = f"[{time.strftime('%H:%M:%S')}] {message}"
    print(line, flush=True)
    log_lines.append(line)


# ---- helpers on top of the driver ------------------------------------------------------------------------------
def composer_field(p: Phone):
    return p.wait(30, what="the message box", cls="EditText")


def type_in_composer(p: Phone, text: str, append: bool = False):
    """Types [text] into the message box (after what it holds, when [append]) and reads the box back: `adb input text`
    can drop or reorder characters (the keyboard's suggestions meet fast injected keys), so a mismatch clears the box and
    types the whole line again."""
    target = composer_field(p).text + text if append else text
    for attempt in range(4):
        p.tap(composer_field(p))
        time.sleep(0.4)
        p.key("KEYCODE_MOVE_END")
        p.shell("input keyevent " + " ".join(["KEYCODE_DEL"] * (len(composer_field(p).text) + 10)))
        p.type_text(target)
        time.sleep(0.7)
        now = composer_field(p).text
        if now == target:
            return
        say(f"  typing came out as {now!r}, not {target!r}: again")
    raise AssertionError(f"could not type {target!r} into the message box")


def send(p: Phone):
    p.tap_desc("Send")


def reply_started(p: Phone):
    nodes = p.dump()
    return bool(p.match(nodes, tag="streaming_reply") or p.match(nodes, tag="reply_message"))


STUCK_AFTER_S = 100  # a Qwen3.5 0.8B reply is done in well under this; a streaming screen is also hard to dump, so Stop is looked for patiently


def wait_reply_done(p: Phone, timeout: float, replies_before: int = 0) -> int:
    """Waits for a reply to appear and the answer to finish; returns the replies on screen.

    Done is: Stop was seen (a reply was coming) and Send is back, on two polls in a row. The count of reply rows on screen
    is no guide on its own: a long reply scrolls the earlier ones out of the list, so it may never rise. A reply so quick
    that Stop was never seen is caught by the count, when it does rise.
    """
    started = time.monotonic()
    deadline = started + timeout
    seen_busy = False
    quiet = 0
    while time.monotonic() < deadline:
        nodes = p.dump()
        if nodes:  # a failed dump (the screen is changing too fast) is no evidence either way
            replies = len(p.match(nodes, tag="reply_message"))
            busy = bool(p.match(nodes, desc="Stop", exact=True))
            seen_busy = seen_busy or busy
            if replies > replies_before and not busy and not p.match(nodes, tag="streaming_reply"):
                return replies
            # Stop may never be caught by a poll when a reply is quick: after a few seconds, Send back and no Stop is enough
            settled = seen_busy or time.monotonic() - started > 8
            quiet = quiet + 1 if (settled and not busy and p.match(nodes, desc="Send", exact=True)) else 0
            if quiet >= 2:
                return replies
        time.sleep(1.5)
    raise TimeoutError("the reply did not finish")


def text_within(nodes, container) -> str:
    """The text of the nodes drawn inside [container]'s bounds (a row's own text is in its children)."""
    x1, y1, x2, y2 = container.bounds
    inside = [n for n in nodes if n.text and n.bounds[0] >= x1 and n.bounds[2] <= x2 and n.bounds[1] >= y1 and n.bounds[3] <= y2]
    return " ".join(n.text for n in inside)


def press_stop(p: Phone) -> bool:
    """Presses Stop on a reply still coming and waits for it to end. Returns False when the reply finished on its own
    first: Stop gone and Send back, which can happen between a wait running out and the press."""
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        nodes = p.dump()
        stop = p.match(nodes, desc="Stop", exact=True)
        if stop:
            p.tap(stop[0])
            assert p.gone(60, desc="Stop", exact=True), "Stop did not end the reply"
            return True
        if nodes and p.match(nodes, desc="Send", exact=True):
            return False
        time.sleep(0.5)
    raise TimeoutError("saw neither Stop nor Send within 60 s")


def finish_or_stop(p: Phone, label: str, replies_before: int = 0, timeout: float = STUCK_AFTER_S) -> bool:
    """Waits for the reply to finish. A reply still coming after [timeout] is a small model that will not stop (F113):
    that is recorded as partial, Stop is pressed and must end it, and the journey goes on. Returns whether it finished."""
    try:
        wait_reply_done(p, timeout, replies_before)
        return True
    except TimeoutError:
        p.shot(f"{label}-still-going")
        if not press_stop(p):
            return True  # it finished as the wait ran out
        results[f"{label}_partial"] = True
        say(f"  {label}: still going after {timeout:.0f} s; Stop pressed and ended it (partial)")
        return False


def count_replies(p: Phone) -> int:
    return len(p.match(p.dump(), tag="reply_message"))


def fresh_install(p: Phone, apk: str):
    p.adb("uninstall", PACKAGE, check=False)
    p.adb("install", "-g", "-r", apk)
    say(f"installed {Path(apk).name} on {p.serial}")




# ---- the steps -------------------------------------------------------------------------------------------------
def step1(p: Phone):
    say("step 1: first open (Models) -> Qwen3.5 0.8B -> Get -> ask before the download ends")
    p.force_stop()
    p.logcat_clear()
    opened = time.monotonic()
    p.start()
    # a fresh install starts on the Models page, whose empty state first run is (models-page design §2)
    p.wait(60, what="the Models page", tag="models")
    p.shot("1-first-run")
    p.tap(p.wait(20, text="Qwen3.5 0.8B", exact=True))
    get = p.wait(30, what="the card's Get", tag="get_button")
    p.shot("1-swift-sheet")
    p.tap(get)
    say("tapped Get on Qwen3.5 0.8B's card")
    # the chat opens with the question held until the model is on the phone
    type_in_composer(p, "What can you do?")
    send(p)
    asked = time.monotonic()
    p.wait(30, what="the held note", text="will answer the moment it's here")
    p.shot("1-held")
    say(f"question held {asked - opened:.1f} s after first open; waiting for the download and the first token")
    first_token = None
    deadline = time.monotonic() + 15 * 60
    while time.monotonic() < deadline:
        if reply_started(p):
            first_token = time.monotonic()
            break
        time.sleep(1)
    if first_token is None:
        raise TimeoutError("no reply within 15 minutes")
    results["first_open_to_first_token_s"] = round(first_token - opened, 1)
    results["question_to_first_token_s"] = round(first_token - asked, 1)
    say(f"first token {first_token - opened:.1f} s after first open")
    finish_or_stop(p, "step1", 0, 300)
    done = time.monotonic()
    results["first_open_to_finished_reply_s"] = round(done - opened, 1)
    nodes = p.dump()
    replies = p.match(nodes, tag="reply_message")
    p.shot("1-answered")
    assert replies, "no reply row"
    reply_text = text_within(nodes, replies[-1])
    results["step1_reply_chars"] = len(reply_text)
    assert len(reply_text.strip()) >= 3, f"the reply is empty: {reply_text!r}"
    say(f"step 1 done: reply finished {done - opened:.1f} s after first open")


THINK_QUESTION = "How many R letters are in strawberry? Think it through."
THINK_BULB = re.compile(r"Think(\s· .+)?")
THOUGHT_FOLD = re.compile(r"Thought for \d+ s")


DOWNLOAD_PROGRESS = re.compile(r"[\d.]+ of [\d.]+\s(KB|MB|GB)\b")


def downloading(nodes: list) -> list:
    """The progress lines of downloads under way, as the Models page's strip shows them."""
    return [n.text for n in nodes if DOWNLOAD_PROGRESS.search(n.text)]


def wait_for(p: Phone, timeout: float, what: str, seen) -> list:
    """Dumps the screen until [seen] finds something in it."""
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        found = seen(p.dump())
        if found:
            return found
        time.sleep(1)
    raise TimeoutError(f"did not see {what} within {timeout:.0f} s")


CLEAR_PX = 120


def press_in_chat(p: Phone, pick) -> None:
    """Long-presses the message [pick] finds in the chat's nodes, on a part of it that is clear of the bars floating
    over the list (the top bar and the message bar draw over it). A message too little of which is clear is scrolled
    into view first, and found again, as a list still settling moves it."""
    for _ in range(6):
        time.sleep(1)  # the list may still be settling after a reply
        nodes = p.dump()
        node = pick(nodes)
        top = max((n.bounds[3] for n in p.match(nodes, tag="model_title")), default=0)
        bottom = min((n.bounds[1] for n in p.match(nodes, tag="composer")), default=10**6)
        y1, y2 = max(node.bounds[1], top), min(node.bounds[3], bottom)
        if y2 - y1 >= CLEAR_PX:
            # on the message's own text: its row is as wide as the list, and a short message's bubble is not
            x1, x2 = node.bounds[0], node.bounds[2]
            words = [n for n in nodes if n.text and x1 <= n.bounds[0] and n.bounds[2] <= x2
                     and y1 <= (n.bounds[1] + n.bounds[3]) // 2 <= y2]
            assert words, "the message shows no text to press"
            p.long_press(words[0])
            return
        w, h = p.screen_size()
        # above the clear band, drag the list down to bring it lower; below it, up
        dy = h // 5 if node.bounds[3] <= top + CLEAR_PX else -h // 5
        p.swipe(w // 2, h // 2, w // 2, h // 2 + dy)
    raise AssertionError("the message never came clear of the bars")


def model_row(p: Phone, name: str, timeout: float = 20):
    """A model's row under "Add one for…" on the Models page, titled "<purpose> · <name>" (or the name alone)."""
    title = re.compile(r"(.+\s·\s)?" + re.escape(name))
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        row = next((n for n in p.dump() if title.fullmatch(n.text)), None)
        if row:
            return row
        time.sleep(1)
    raise TimeoutError(f"did not see the {name} row within {timeout:.0f} s")
FOLD_SCROLLS = 40


def thought_fold(p: Phone, question: str) -> list:
    """The last reply's "Thought for <n> s" fold. It heads the reply, so a reply longer than the screen has it above
    the screen: scroll back up through the reply until the fold shows, or the [question] it answers does (then the
    reply has no fold), then down again to the latest, where the steps go on."""
    hide_keyboard(p)
    w, h = p.screen_size()
    scrolls = 0
    while True:
        nodes = p.dump()
        fold = [n for n in nodes if THOUGHT_FOLD.search(n.text + n.desc)]
        asked = any(question in text_within(nodes, n) for n in p.match(nodes, tag="user_message"))
        if fold or asked or scrolls == FOLD_SCROLLS:
            break
        p.swipe(w // 2, h * 35 // 100, w // 2, h * 70 // 100)
        scrolls += 1
        time.sleep(0.6)
    for _ in range(scrolls + 2):
        p.swipe(w // 2, h * 70 // 100, w // 2, h * 35 // 100)
        time.sleep(0.3)
    return fold


def set_think(p: Phone, level: str):
    """Opens the Think menu from the bulb in the bar's button row and picks [level]. The bulb is named "Think" or
    "Think · Quick" exactly: a reply's "Thinking" fold also starts with "Think", so a substring match can find the fold."""
    deadline = time.monotonic() + 20
    while not (bulb := next((n for n in p.dump() if THINK_BULB.fullmatch(n.desc)), None)):
        if time.monotonic() > deadline:
            raise TimeoutError("did not see the Think bulb within 20 s")
        time.sleep(1)
    p.tap(bulb)
    p.wait(20, text="Think before answering")
    p.tap_text(level, exact=True)
    time.sleep(1.2)


def step2(p: Phone, out: Path):
    say("step 2: think it through at Quick and at Deep")
    for level in ("Quick", "Deep"):
        set_think(p, level)
        before = count_replies(p)
        type_in_composer(p, THINK_QUESTION)
        send(p)
        started = time.monotonic()
        stopped = False
        try:
            wait_reply_done(p, STUCK_AFTER_S, before)
        except TimeoutError:
            # a reply still coming after STUCK_AFTER_S is a model that does not stop (F113): keep the evidence, press
            # Stop (which the journey also needs to work), and go on; the step is then only partly done. A reply that
            # finished as the wait ran out is read like any other
            nodes = p.dump()
            text = " ".join(n.text for n in nodes if n.text)
            p.shot(f"2-think-{level.lower()}-still-going")
            (out / f"2-think-{level.lower()}-still-going.txt").write_text(text)
            stopped = press_stop(p)
        if stopped:
            p.shot(f"2-think-{level.lower()}-stopped")
            results[f"think_{level.lower()}_still_going_after_s"] = STUCK_AFTER_S
            results[f"think_{level.lower()}_stop_worked"] = True
            results[f"think_{level.lower()}_partial"] = True
            after = p.dump()
            assert any(
                re.match(r"(Thinking|Thought for|Stopped)", n.text) for n in after
            ), "no thought fold or 'Stopped' after Stop"
            say(f"  {level}: still going after {STUCK_AFTER_S} s; Stop pressed and ended it")
            continue
        took = time.monotonic() - started
        fold = thought_fold(p, THINK_QUESTION)
        p.shot(f"2-think-{level.lower()}")
        results[f"think_{level.lower()}_reply_s"] = round(took, 1)
        results[f"think_{level.lower()}_fold"] = fold[0].text or fold[0].desc if fold else None
        assert fold, f"no 'Thought for <n> s' fold at {level}"
        say(f"  {level}: reply in {took:.1f} s, fold '{fold[0].text or fold[0].desc}'")
    set_think(p, "Off")


def make_png(path: Path, w=640, h=480, rgb=(30, 90, 200)):
    row = b"\x00" + bytes(rgb) * w
    raw = row * h
    def chunk(t, d):
        c = struct.pack(">I", len(d)) + t + d
        return c + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


def new_chat(p: Phone, model: str):
    """A new, empty chat on [model]. New chat is in the Sidebar layout's chat header, and on the Chat list's page."""
    hide_keyboard(p)
    if p.find(tag="chat_screen") and not p.find(desc="New chat"):
        p.back()  # the Chat list layout's chat: its list has New chat
        p.wait(15, what="the Chat list", tag="chat_list")
    p.tap(p.find(desc="New chat") or p.wait(15, text="New chat", exact=True))
    p.wait(15, what="a new chat", tag="chat_screen")
    assert p.gone(15, tag="reply_message"), "the new chat still shows an earlier chat's replies"
    if not p.find(text=model, exact=True):
        p.tap(p.wait(20, tag="model_title"))
        p.tap(p.wait(20, text=model, exact=True))
        p.wait(15, what=f"{model} in the chat's header", text=model, exact=True)


def step3(p: Phone, out: Path):
    say("step 3: an image to Qwen3.5 0.8B, in a new chat")
    # a chat of its own: after a long chat this small model now and then denies seeing the picture (F254)
    new_chat(p, "Qwen3.5 0.8B")
    set_think(p, "Off")
    png = out / "e2e-blue.png"
    make_png(png)
    p.adb("push", str(png), "/sdcard/Pictures/e2e-blue.png")
    p.shell("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/e2e-blue.png >/dev/null 2>&1")
    time.sleep(3)
    try:
        before = count_replies(p)
        # the + opens "Add to your message"; its Photo opens the picker
        p.tap_desc("Add to your message")
        p.wait(20, what="the Add menu", tag="attach_menu")
        p.tap_text("Photo", exact=True)
        # the picker shows the phone's own gallery: no picture of it is kept
        first = p.wait(30, what="a picture in the picker", desc="Photo taken on")
        p.tap(first)
        done = p.find(text="Done") or p.wait(5, what="Done", text="Done")
        p.tap(done)
        p.wait(20, what="the attached photo", desc="Attached photo")
        p.shot("3-attached")
        type_in_composer(p, "What colour is this picture?")
        send(p)
        finish_or_stop(p, "step3", before)
        p.shot("3-answered")
        # a reply arriving is not enough: the model must name the picture's colour (F119, F120)
        nodes = p.dump()
        replies = p.match(nodes, tag="reply_message")
        reply = text_within(nodes, replies[-1]).lower() if replies else ""
        results["step3_names_blue"] = re.search(r"\bblue\b", reply) is not None
        assert results["step3_names_blue"], f"step 3: the reply does not name the picture's colour (blue): {reply!r}"
        say("step 3 done: the reply names the picture's colour")
    finally:
        p.shell("content delete --uri content://media/external/images/media --where \"_display_name LIKE 'e2e-blue%'\"", check=False)
        p.shell("rm -f /sdcard/Pictures/e2e-blue.png", check=False)


def step4(p: Phone):
    say("step 4: get Gemma 3 4B, force-stop during the download, relaunch, resume")
    p.tap(p.wait(20, tag="model_title"))
    p.wait(20, text="On this phone")
    p.tap_text("Get more models")
    p.wait(20, what="Models", tag="models")
    p.tap(model_row(p, "Gemma 3 4B"))
    get = p.wait(30, what="the card's Get", tag="get_button")
    p.shot("4-writer-sheet")
    p.tap(get)
    # the download starts; wait for a few percent, then kill the app
    wait_for(p, 60, "the download under way", downloading)
    time.sleep(25)
    progress = downloading(p.dump())
    before_gb = gb_here(progress)
    p.shot("4-downloading")
    say(f"force-stopping during the download ({progress[:2]})")
    p.logcat_clear()
    # the hub's log, streamed to a file until the download ends: logcat's ring buffer (256 KiB) can let the resume's
    # request roll off before anything reads it
    hub_log = p.shots.parent / "4-hub.log"
    with open(hub_log, "w") as sink:
        streamer = subprocess.Popen(
            ["adb", "-s", p.serial, "logcat", "-v", "time", "-s", "LlamaBroHub"], stdout=sink, stderr=subprocess.DEVNULL
        )
        try:
            p.force_stop()
            time.sleep(3)
            p.start()
            time.sleep(10)
            resumed_gb = finish_on_models_page(p)
        finally:
            streamer.terminate()
            streamer.wait(10)
    # the hub logs each request as "GET <url> <status> Range: bytes=<from>-": a resume asks from past the start
    got206 = [line for line in hub_log.read_text().splitlines() if re.search(r" 206 Range: bytes=[1-9]\d*-", line)]
    results["resume_206_lines"] = len(got206)
    results["resume_log_sample"] = got206[:2]
    results["resume_gb_before_and_after"] = [before_gb, resumed_gb]
    p.shot("4-writer-arrived")
    assert got206, f"the hub's log shows no ranged 206 after the relaunch (see {hub_log.name})"
    # and the page picks up where it was, not from 0
    assert None in (before_gb, resumed_gb) or resumed_gb >= before_gb, f"it restarted: {before_gb} -> {resumed_gb} GB"
    say(f"step 4 done: resumed with a ranged 206 ({before_gb} -> {resumed_gb} GB), Gemma 3 4B is on the phone")


def gb_here(progress: list):
    """How much of a download is here, in GB, from the strip's "0.6 of 3.3 GB · …"; None when no line says."""
    for line in progress:
        m = re.match(r"([\d.]+) of [\d.]+\sGB", line)
        if m:
            return float(m.group(1))
    return None


def finish_on_models_page(p: Phone):
    """Waits on the Models page for the download to finish. Returns how much of it the page first showed as here after
    the relaunch, in GB (None if it never said)."""
    nodes = p.dump()
    if not p.match(nodes, tag="models"):
        open_drawer(p)
        tap_main(p, "Models")
    p.wait(30, what="Models", tag="models")
    first_seen = None
    deadline = time.monotonic() + 20 * 60
    while time.monotonic() < deadline:
        nodes = p.dump()
        if first_seen is None:
            first_seen = gb_here(downloading(nodes))
        # done: nothing is downloading, and the model is on the phone
        if p.match(nodes, text="Gemma 3 4B", exact=True) and not downloading(nodes):
            return first_seen
        time.sleep(5)
    raise TimeoutError("Gemma 3 4B did not finish after the relaunch")


def step5(p: Phone):
    say("step 5: switch to Gemma 3 4B mid-chat; edit the first message; regenerate")
    if not p.find(tag="chat_screen"):
        # from the library: back to the chat
        p.back()
        p.wait(20, what="the chat", tag="chat_screen")
    # a chat on Qwen3.5 0.8B first, so that Gemma 3 4B is a switch in the middle of a chat
    p.tap_desc("New chat")
    time.sleep(2)
    if not p.find(text="Qwen3.5 0.8B", exact=True):
        p.tap(p.wait(20, tag="model_title"))
        p.tap(p.wait(20, text="Qwen3.5 0.8B", exact=True))
        time.sleep(1.5)
    type_in_composer(p, "Say hi in three words.")
    send(p)
    finish_or_stop(p, "step5-swift", 0)
    before = count_replies(p)
    p.tap(p.wait(20, tag="model_title"))
    p.tap(p.wait(20, text="Gemma 3 4B", exact=True))
    p.wait(20, what="the switch divider", text="Switched to Gemma 3 4B")
    p.shot("5-switched")
    type_in_composer(p, "Say hello in five words.")
    send(p)
    finish_or_stop(p, "step5-writer", before, 300)
    p.shot("5-writer-replied")
    # edit the first message: long-press it, Edit, change, send
    press_in_chat(p, lambda nodes: p.match(nodes, tag="user_message")[0])
    p.tap_text("Edit", exact=True)
    p.wait(20, what="the edit line", text="Editing your message")
    type_in_composer(p, " Then add one sentence about why.", append=True)
    send(p)
    before = count_replies(p)
    time.sleep(3)
    finish_or_stop(p, "step5-edit", 0, 300)
    p.shot("5-edited")
    assert p.gone(10, text="Editing your message"), "the edit line did not go away"
    nodes = p.dump()
    first_user = p.match(nodes, tag="user_message")[0]
    edited = text_within(nodes, first_user)
    results["edited_message"] = edited
    assert "Then add one sentence about why." in edited, f"the edit did not reach the message: {edited!r}"
    # regenerate the last reply: the reply it replaces is read first, so that a regenerate that did something shows either
    # a reply coming (Stop) or a different reply (a quick model can answer between two polls)
    def last_reply_text() -> str:
        nodes = p.dump()
        replies = p.match(nodes, tag="reply_message")
        return text_within(nodes, replies[-1]) if replies else ""

    before_text = last_reply_text()
    regen = p.wait(30, what="Regenerate", desc="Regenerate reply", exact=True)
    p.tap(regen)
    deadline = time.monotonic() + 90
    started = False
    while time.monotonic() < deadline and not started:
        nodes = p.dump()
        if nodes and (p.match(nodes, desc="Stop", exact=True) or (last_reply_text() not in ("", before_text))):
            started = True
        else:
            time.sleep(1)
    results["regenerate_started"] = started
    assert started, "the regenerate did nothing: no reply coming and the reply is unchanged"
    finish_or_stop(p, "step5-regenerate", 0, 300)
    p.shot("5-regenerated")
    say("step 5 done: the divider, a reply from Gemma 3 4B, an edit and a regenerate")


def hide_keyboard(p: Phone):
    if "mInputShown=true" in p.shell("dumpsys input_method | grep mInputShown", check=False):
        p.back()
        time.sleep(1)


def go_top(p: Phone):
    """Back until a main screen's tabs show (Chat list layout) or the chat's own header does. A dump that fails (the screen
    is changing) is no reason to press Back; and if Back took us out of the app, the app is started again."""
    hide_keyboard(p)
    for _ in range(6):
        if PACKAGE not in p.top_activity():
            p.start()
            time.sleep(3)
        nodes = p.dump()
        if not nodes:
            time.sleep(1)
            continue
        if p.match(nodes, desc="Close sheet"):
            p.tap_desc("Close sheet")
        elif p.match(nodes, text="Settings", exact=True) or p.match(nodes, desc="Chats"):
            return
        else:
            p.back()
        time.sleep(1)


def open_drawer(p: Phone):
    """Gets to where Models and Settings are: the bottom bar of the Chat list layout (text tabs), else the Sidebar
    layout's drawer, whose actions are icons at its foot, known by their descriptions ("Models, 2 on this phone")."""
    go_top(p)
    if p.find(tag="chat_screen") and p.find(desc="Back", exact=True):  # the Chat list layout's chat has a back arrow
        p.tap_desc("Back")
        p.wait(10, what="the Chat list", tag="chat_list")
    if p.find(text="Settings", exact=True) and not p.find(desc="Chats") and not p.find(tag="chat_screen"):
        return  # the bottom bar is showing
    if not p.find(desc=DRAWER_MODELS):
        p.tap_desc("Chats")
        p.wait(10, what="the drawer", desc=DRAWER_MODELS)


DRAWER_MODELS = "Models, "  # the drawer's Models icon: "Models, <count> on this phone" (desc matches a substring)


def tap_main(p: Phone, name: str):
    """Taps Models or Settings where open_drawer left them: a bottom bar tab by its text, else the drawer's icon."""
    tab = p.find(text=name, exact=True)
    p.tap(tab) if tab else p.tap_desc(DRAWER_MODELS if name == "Models" else name)


def step6(p: Phone):
    say("step 6: Chat list layout, find the chat by search, share a reply")
    open_drawer(p)
    tap_main(p, "Settings")
    p.tap_text("Appearance")
    p.tap(p.wait(20, tag="layout_chat_list"))
    time.sleep(2)
    p.back()
    time.sleep(1.5)
    if not p.find(cls="EditText"):
        # the Chat list layout's bottom bar, else one more back (the sidebar layout)
        bar = p.find(text="Chats", exact=True)
        p.tap(bar) if bar else p.back()
    field = p.wait(30, what="the Chat list's search", cls="EditText")
    p.shot("6-chat-list")
    p.tap(field)
    p.key("KEYCODE_MOVE_END")
    p.shell("input keyevent " + " ".join(["KEYCODE_DEL"] * 30))  # whatever an earlier try left in the field
    p.type_text("strawberry")
    time.sleep(1.5)
    # the chat's title is its first message (on a fresh install "What can you do?"), the search finds it by any message
    hit = None
    for _ in range(20):
        rows = [n for n in p.dump() if re.search(r"R letters|What can you do", n.text)]
        if rows:
            hit = rows[0]
            break
        time.sleep(1)
    assert hit, "the search found no chat for 'strawberry'"
    p.shot("6-search")
    p.tap(hit)
    p.wait(30, what="the chat", tag="chat_screen")
    # a reply with text (the stopped one before it has none)

    def last_with_text(nodes):
        # a reply's own words, without its time ("2:35 pm") or a note such as "Stopped"
        def words(n):
            return re.sub(r"\d{1,2}:\d{2}\s?(am|pm)|Stopped", "", text_within(nodes, n), flags=re.I).strip()

        with_text = [n for n in p.match(nodes, tag="reply_message") if len(words(n)) >= 3]
        assert with_text, "no finished reply with text to share"
        return with_text[-1]

    press_in_chat(p, last_with_text)
    p.shot("6-message-menu")
    p.tap_text("Share")
    time.sleep(4)
    top = p.top_activity()
    chooser = "Chooser" in top or "ResolverActivity" in top or "Share" in top
    p.shot("6-share-sheet")
    results["share_top_activity"] = top[-80:]
    assert chooser, f"no share sheet: {top}"
    p.back()
    say("step 6 done: the share sheet appeared")


def step7(p: Phone, model: str = "Gemma 3 4B"):
    say(f"step 7: remove {model}; its chat shows the missing-model line")
    open_drawer(p)
    tap_main(p, "Models")
    p.wait(20, what="Models", tag="models")
    writer = p.wait(20, text=model, exact=True)
    x, y = writer.center
    p.swipe(1300, y, 200, y, 400)
    p.wait(20, text=f"Remove {model}?")
    p.shot("7-remove-ask")
    p.tap_text("Remove", exact=True)
    assert p.gone(30, text=model, exact=True), f"{model} is still listed"
    p.back()
    p.wait(20, what="the Chat list", tag="chat_list")
    # the chat that used Gemma 3 4B (step 5's); the search from step 6 may still filter the list
    field = p.find(cls="EditText")
    if field and field.text:
        p.tap(field)
        p.key("KEYCODE_MOVE_END")
        p.shell("input keyevent " + " ".join(["KEYCODE_DEL"] * 30))
        hide_keyboard(p)
    # the chat's title is the model's summary of it; its preview names the model that wrote the last reply, and only
    # step 5's chat had Gemma 3 4B reply
    previews = wait_for(p, 20, f"the chat {model} replied in", lambda nodes: [n for n in nodes if n.text.startswith(f"{model}:")])
    p.tap(previews[0])
    line = p.wait(30, what="the missing-model line", text="isn't on this phone")
    p.shot("7-missing")
    say(f"step 7 done: '{line.text}'")


CHAT_PREVIEW = re.compile(r"(Gemma 3 4B|Qwen3\.5 0\.8B): ")


def tour(p: Phone, suffix: str):
    """The screens a person lands on most, pictured in the theme now showing (Chat list layout, bottom bar)."""
    open_drawer(p)
    p.tap_text("Chats", exact=True)
    p.wait(15, what="the Chat list", cls="EditText")
    p.shot(f"8-chat-list-{suffix}")
    # a chat row's preview starts with the model that wrote its last reply
    chats = wait_for(p, 15, "a chat", lambda nodes: [n for n in nodes if CHAT_PREVIEW.match(n.text)])
    p.tap(chats[0])
    p.wait(20, what="the chat", tag="chat_screen")
    time.sleep(1)
    p.shot(f"8-chat-{suffix}")
    p.tap_desc("Back")
    open_drawer(p)
    tap_main(p, "Models")
    p.wait(15, what="Models", tag="models")
    # the page lists the models on the phone and, under "Add one for…", the ones to get
    p.shot(f"8-models-{suffix}")
    # Gemma 3 4B, which step 7 removed, is offered again
    p.tap(model_row(p, "Gemma 3 4B", timeout=15))
    p.wait(15, what="the Gemma 3 4B sheet", tag="get_button")
    time.sleep(1)
    p.shot(f"8-writer-sheet-{suffix}")
    go_top(p)
    open_drawer(p)
    tap_main(p, "Settings")
    p.wait(15, what="Settings", text="Appearance")
    p.shot(f"8-settings-{suffix}")


def set_theme(p: Phone, name: str):
    open_drawer(p)
    tap_main(p, "Settings")
    p.tap_text("Appearance")
    p.tap(p.wait(15, what="the theme switch", tag="theme_switch"))  # focus the control
    seg = [n for n in p.match(p.dump(), text=name, exact=True)]
    assert seg, f"no {name} theme segment"
    p.tap(seg[0])
    time.sleep(1.5)
    p.back()


def step8(p: Phone):
    say("step 8: the main screens in both themes")
    tour(p, "system")
    set_theme(p, "Light")
    tour(p, "light")
    set_theme(p, "Dark")
    tour(p, "dark")
    set_theme(p, "System")
    say("step 8 done: pictures in the system, light and dark themes")


STEPS = {1: step1, 2: step2, 3: step3, 4: step4, 5: step5, 6: step6, 7: step7, 8: step8}
# what a step works on that an earlier one makes: step 1's model and chat, step 4's Gemma 3 4B, step 5's chat with it
NEEDS = {2: [1], 3: [1], 5: [4], 6: [1], 7: [4, 5]}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", default=os.environ.get("DEMO_DEVICE"), required="DEMO_DEVICE" not in os.environ)
    ap.add_argument("--only", default="1,2,3,4,5,6,7,8")
    ap.add_argument("--out", default="/tmp/e2e")
    ap.add_argument("--fresh", help="uninstall and install this APK first")
    args = ap.parse_args()
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    p = Phone(args.serial, PACKAGE, out / "shots")
    if args.fresh:
        fresh_install(p, args.fresh)
    if not args.only.startswith("1"):
        p.start()  # a step other than the first starts from a running app
        time.sleep(4)
    chosen = [int(x) for x in args.only.split(",")]
    # every step runs, so one run shows every failure: after one fails the app goes back to a main screen, and a step
    # whose earlier step failed is skipped, as what it works on isn't there
    failed: dict = {}
    skipped: dict = {}
    for n in chosen:
        missing = [m for m in NEEDS.get(n, []) if m in failed or m in skipped]
        if missing:
            skipped[n] = f"step {n}: skipped, as step {', '.join(map(str, missing))} didn't finish"
            say(skipped[n])
            continue
        started = time.monotonic()
        try:
            if n in (2, 3):
                STEPS[n](p, out)
            else:
                STEPS[n](p)
            results[f"step{n}_seconds"] = round(time.monotonic() - started, 1)
        except Exception as e:  # noqa: BLE001
            failed[n] = f"step {n}: {type(e).__name__}: {e}"
            say("FAILED " + failed[n])
            if n != 3:  # step 3 is in the photo picker, which shows the phone's own gallery: no picture of it is kept
                p.shot(f"FAILED-step{n}")
            try:
                go_top(p)
            except Exception as again:  # noqa: BLE001
                say(f"  could not get back to a main screen after step {n}: {again}")
    results["failed"] = list(failed.values())
    results["skipped"] = list(skipped.values())
    (out / "results.json").write_text(json.dumps(results, indent=2))
    (out / "log.txt").write_text("\n".join(log_lines))
    say("results: " + json.dumps(results))
    passed = [n for n in chosen if n not in failed and n not in skipped]
    say(f"{len(passed)} of {len(chosen)} steps passed; failed: {sorted(failed) or 'none'}; skipped: {sorted(skipped) or 'none'}")
    sys.exit(1 if failed or skipped else 0)


if __name__ == "__main__":
    main()
