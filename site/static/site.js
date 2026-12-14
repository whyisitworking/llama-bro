// Copy buttons, the features' tabs, the hero's replay and the charts' tooltips. The page reads fully without it.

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

// The reply, replayed a token at a time at the speed measured on the phone.
const reply = document.getElementById("reply");
if (reply) {
  const text = reply.dataset.text;
  const tokens = text.match(/\*\*|\n|[^\s*]{1,4}\s*|\s+/g);
  const escape = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;");
  const show = (n) => {
    let s = escape(tokens.slice(0, n).join(""));
    s = s.replace(/\*\*(.+?)\*\*/g, "<b>$1</b>").replace(/\*\*/g, "").replace(/\n/g, "<br>");
    reply.innerHTML = s + (n < tokens.length ? '<span class="cursor"></span>' : "");
  };
  if (matchMedia("(prefers-reduced-motion: reduce)").matches) show(tokens.length);
  else {
    let n = 0;
    const timer = setInterval(() => { show(++n); if (n >= tokens.length) clearInterval(timer); },
      1000 / Number(reply.dataset.tps));
  }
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
