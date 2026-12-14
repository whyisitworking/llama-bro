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
if (tabs.length) { select(tabs[0]); document.querySelector(".window").classList.add("tabbed"); }  // without the script every panel shows, one under another
tabs.forEach((tab, i) => {
  tab.addEventListener("click", () => { select(tab); tab.scrollIntoView({ block: "nearest", inline: "center" }); });
  // a pointer passing down the list doesn't flick through every snippet: it has to rest on a feature
  let intent = 0;
  tab.addEventListener("mouseenter", () => {
    if (matchMedia("(hover: hover)").matches) intent = setTimeout(() => select(tab), 120);
  });
  tab.addEventListener("mouseleave", () => clearTimeout(intent));
  tab.addEventListener("keydown", (e) => {
    const step = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key];
    if (step) { e.preventDefault(); select(tabs[(i + step + tabs.length) % tabs.length], true); }
  });
});

// The phone's conversations, each streamed a token at a time at the speed measured on the phone, held, then the next,
// round and round. It rests while off screen or in a background tab, and with reduced motion it stays on the first
// reply, whole.
const replay = document.getElementById("replay");
if (replay && !matchMedia("(prefers-reduced-motion: reduce)").matches) {
  const conversations = JSON.parse(document.getElementById("conversations").textContent);
  const convo = replay.querySelector(".convo");
  const bubble = replay.querySelector(".bubble");
  const reply = replay.querySelector(".reply");
  const title = replay.querySelector(".chip.title .t");
  const tokenTime = 1000 / Number(reply.dataset.tps);
  const escape = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;");
  const tokenize = (text) => text.match(/\*\*|\n|[^\s*]{1,4}\s*|\s+/g);
  let index = 0, tokens = [], shown = 0, phase = "read", onScreen = true, timer = 0;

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
    shown = 0;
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
    hold: () => { convo.classList.add("out"); phase = "next"; return 450; },
    next: () => { open(index + 1); phase = "read"; return 300; },
  };
  const tick = () => { timer = setTimeout(tick, step[phase]()); };
  const run = () => {
    clearTimeout(timer);
    timer = 0;
    if (onScreen && !document.hidden) timer = setTimeout(tick, phase === "hold" ? 2500 : 0);
  };

  open(0);
  new IntersectionObserver(([entry]) => { onScreen = entry.isIntersecting; run(); }).observe(replay);
  document.addEventListener("visibilitychange", run);
}

// Docs: the menu opens with the current page in view (the page itself doesn't move), and the contents mark the
// section being read.
const rail = document.querySelector(".rail");
const here = rail?.querySelector('[aria-current="page"]');
if (here) rail.scrollTop = here.offsetTop - rail.clientHeight / 2 + here.offsetHeight / 2;
const contents = new Map([...document.querySelectorAll(".toc a")].map((a) => [decodeURIComponent(a.hash.slice(1)), a]));
if (contents.size) {
  let current;
  const spy = new IntersectionObserver((entries) => {
    for (const entry of entries) {
      if (!entry.isIntersecting) continue;
      current?.classList.remove("on");
      current = contents.get(entry.target.id);
      current?.classList.add("on");
    }
  }, { rootMargin: "-96px 0px -70% 0px" });
  contents.forEach((_, id) => { const heading = document.getElementById(id); if (heading) spy.observe(heading); });
}

// Code wider than its box fades at the right edge, until it is scrolled to the end.
const fade = (pre) => pre.classList.toggle("overflows", pre.scrollLeft + pre.clientWidth < pre.scrollWidth - 1);
document.querySelectorAll("pre").forEach((pre) => {
  fade(pre);
  pre.addEventListener("scroll", () => fade(pre), { passive: true });
  new ResizeObserver(() => fade(pre)).observe(pre);
});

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
