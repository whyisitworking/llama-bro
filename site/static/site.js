// Copy buttons, the features' tabs, the hero's conversations and the charts' tooltips. The page reads fully without it.

document.addEventListener("click", async (event) => {
  const button = event.target.closest(".copy");
  if (!button) return;
  const text = button.dataset.copy ?? button.parentElement.querySelector("pre code").innerText;
  try {
    await navigator.clipboard.writeText(text.trimEnd());
    const label = button.lastChild;
    const was = label.textContent;
    button.classList.add("done");
    label.textContent = "Copied";
    setTimeout(() => { label.textContent = was; button.classList.remove("done"); }, 1600);
  } catch { /* the code stays selectable */ }
});

const bar = document.querySelector(".topbar");
const menu = bar?.querySelector(".menu-btn");
menu?.addEventListener("click", () => {
  const open = bar.classList.toggle("open");
  menu.setAttribute("aria-expanded", open);
});
document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && bar?.classList.contains("open")) { bar.classList.remove("open"); menu.setAttribute("aria-expanded", false); menu.focus(); }
});

const tabs = [...document.querySelectorAll('.flist [role="tab"]')];
const select = (tab, focus) => {
  tabs.forEach((t) => {
    const on = t === tab;
    t.setAttribute("aria-selected", on);
    t.tabIndex = on ? 0 : -1;
    document.getElementById(t.getAttribute("aria-controls")).hidden = !on;
  });
  if (focus) tab.focus();
};
if (tabs.length) select(tabs[0]);  // without the script every panel shows, one under another
tabs.forEach((tab, i) => {
  tab.addEventListener("click", () => { select(tab); tab.scrollIntoView({ block: "nearest", inline: "center" }); });
  tab.addEventListener("mouseenter", () => matchMedia("(hover: hover)").matches && select(tab));
  tab.addEventListener("keydown", (e) => {
    const step = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key];
    if (step) { e.preventDefault(); select(tabs[(i + step + tabs.length) % tabs.length], true); }
  });
});

// The phone's conversations, each streamed a token at a time at the speed measured on the phone, held, then the next,
// round and round. It rests while off screen or in a background tab; the caption's button pauses it, and with reduced
// motion it starts paused and shows whole replies.
const replay = document.getElementById("replay");
if (replay) {
  const conversations = JSON.parse(document.getElementById("conversations").textContent);
  const convo = replay.querySelector(".convo");
  const bubble = replay.querySelector(".bubble");
  const reply = replay.querySelector(".reply");
  const title = replay.querySelector(".chip.title .t");
  const toggle = replay.querySelector(".replay-toggle");
  const still = matchMedia("(prefers-reduced-motion: reduce)").matches;
  const tokenTime = 1000 / Number(reply.dataset.tps);
  const escape = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;");
  const tokenize = (text) => text.match(/\*\*|\n|[^\s*]{1,4}\s*|\s+/g);
  let index = 0, tokens = tokenize(conversations[0].text), shown = tokens.length, phase = "hold";
  let playing = !still, onScreen = true, timer = 0;

  const draw = () => {
    let s = escape(tokens.slice(0, shown).join(""));
    s = s.replace(/\*\*(.+?)\*\*/g, "<b>$1</b>").replace(/\*\*/g, "").replace(/\n/g, "<br>");
    reply.innerHTML = s + (shown < tokens.length ? '<span class="cursor"></span>' : "");
    convo.scrollTop = convo.scrollHeight; // the newest line stays in view, as in the app
  };
  const open = (i) => {
    index = i % conversations.length;
    const c = conversations[index];
    title.textContent = c.title;
    bubble.textContent = c.question;
    tokens = tokenize(c.text);
    shown = still ? tokens.length : 0;
    draw();
    convo.classList.remove("out");
  };
  const step = {
    // a short wait with the cursor alone, as the model reads the message
    read: () => { phase = "write"; return 700; },
    write: () => {
      shown += 1;
      draw();
      if (shown < tokens.length) return tokenTime;
      phase = "hold";
      return Math.min(6000, 2500 + tokens.length * 20);
    },
    hold: () => { convo.classList.add("out"); phase = "next"; return still ? 0 : 450; },
    next: () => { open(index + 1); phase = still ? "hold" : "read"; return still ? 6000 : 300; },
  };
  const tick = () => { timer = setTimeout(tick, step[phase]()); };
  const run = () => {
    clearTimeout(timer);
    timer = 0;
    if (playing && onScreen && !document.hidden) timer = setTimeout(tick, phase === "hold" ? 2500 : 0);
  };

  if (!still) { open(0); phase = "read"; }
  toggle.hidden = false;
  toggle.textContent = playing ? "Pause" : "Play";
  toggle.addEventListener("click", () => {
    playing = !playing;
    toggle.textContent = playing ? "Pause" : "Play";
    run();
  });
  new IntersectionObserver(([entry]) => { onScreen = entry.isIntersecting; run(); }).observe(replay);
  document.addEventListener("visibilitychange", run);
}

const rows = document.querySelectorAll(".chart-row");
if (rows.length) {
  const tip = document.createElement("div");
  tip.className = "tip";
  tip.hidden = true;
  tip.setAttribute("role", "status");
  document.body.append(tip);
  const place = (row, x, y) => {
    tip.textContent = row.dataset.tip;
    tip.hidden = false;
    const r = tip.getBoundingClientRect();
    tip.style.left = Math.min(x + 14, innerWidth - r.width - 8) + "px";
    tip.style.top = Math.max(8, y - r.height - 12) + "px";
  };
  rows.forEach((row) => {
    row.addEventListener("pointermove", (e) => place(row, e.clientX, e.clientY));
    row.addEventListener("pointerleave", () => (tip.hidden = true));
    row.addEventListener("focus", () => { const b = row.getBoundingClientRect(); place(row, b.left + b.width / 2, b.top); });
    row.addEventListener("blur", () => (tip.hidden = true));
  });
}
