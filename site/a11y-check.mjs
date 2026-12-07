#!/usr/bin/env node
// Accessibility checks of the built site in public/, run by check-offline.sh. The same file in the pock8s and the
// poctos repository.
//
// 1. Contrast: every visible text of every page, in light and dark, against its composited background.
//    WCAG 2.x: 4.5:1, or 3:1 for large text (24 px, or 18.66 px bold).
// 2. Focus: Tab through the home page and a guide page with real key events, in light, dark and forced colours,
//    at desktop and at phone width. Every stop must be on the screen, outside anything hidden or aria-hidden (the
//    closed navigation drawer on a phone), and show a solid outline of at least 2 px with 3:1 against what is
//    around it.
// 3. The home page does not scroll sideways at 320 px, and scrolling regions with a tab stop have a name.
//
// It serves public/ on 127.0.0.1 and drives a headless Chromium over the DevTools protocol. The browser gets a fresh
// profile, no background networking, and a resolver that knows 127.0.0.1 only. Nothing leaves the machine.
//
// Usage: node a11y-check.mjs [--walk] [directory]
//        Needs Node 22 or newer and Chromium (CHROME=/path/to/chromium overrides).
//        --walk prints every tab stop of the home page; directory is the built site, public/ beside this file if left out
// Exit:  0 passed, 1 a check failed, 77 skipped because Chromium or a new enough Node is missing

import { spawn, spawnSync } from "node:child_process";
import { createServer } from "node:http";
import { existsSync, mkdtempSync, readFileSync, readdirSync, rmSync, statSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, extname, join, normalize, relative, sep } from "node:path";
import { fileURLToPath } from "node:url";

const SKIP = 77;
const walk = process.argv.includes("--walk");
const root = process.argv.slice(2).find((argument) => !argument.startsWith("--")) ?? join(dirname(fileURLToPath(import.meta.url)), "public");

if (typeof WebSocket === "undefined") {
  console.log(`   SKIPPED: Node ${process.versions.node} has no WebSocket; the checks need Node 22 or newer`);
  process.exit(SKIP);
}
const chrome = [process.env.CHROME, "chromium-browser", "chromium", "google-chrome", "google-chrome-stable"]
  .filter(Boolean)
  .find((name) => spawnSync(name, ["--version"], { stdio: "ignore" }).status === 0);
if (!chrome) {
  console.log("   SKIPPED: no Chromium found (chromium-browser, chromium, google-chrome; or set CHROME)");
  process.exit(SKIP);
}
if (!existsSync(join(root, "index.html"))) {
  console.log(`   FAIL: ${join(root, "index.html")} is missing; build the site first`);
  process.exit(1);
}

// ---- a static server for public/ ------------------------------------------------------------------------------------
const types = {
  ".html": "text/html; charset=utf-8", ".css": "text/css", ".js": "text/javascript", ".json": "application/json",
  ".svg": "image/svg+xml", ".png": "image/png", ".ico": "image/x-icon", ".ttf": "font/ttf", ".txt": "text/plain",
  ".xml": "application/xml", ".webmanifest": "application/manifest+json",
};
const server = createServer((request, response) => {
  let file = normalize(join(root, decodeURIComponent(new URL(request.url, "http://x").pathname)));
  if (file !== root && !file.startsWith(root + sep)) file = root;
  if (existsSync(file) && statSync(file).isDirectory()) file = join(file, "index.html");
  if (!existsSync(file)) { response.writeHead(404).end(); return; }
  response.writeHead(200, { "content-type": types[extname(file)] ?? "application/octet-stream" }).end(readFileSync(file));
});
await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
const origin = `http://127.0.0.1:${server.address().port}`;

// ---- the browser ----------------------------------------------------------------------------------------------------
const profile = mkdtempSync(join(tmpdir(), "a11y-check-"));
const flags = [
  "--headless=new", "--remote-debugging-port=0", `--user-data-dir=${profile}`, "--no-first-run", "--disable-gpu",
  "--no-default-browser-check", "--disable-background-networking", "--disable-component-update", "--disable-sync",
  "--disable-default-apps", "--disable-extensions", "--hide-scrollbars",
  "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1",
];
// Chromium refuses its sandbox as root, which is what CI containers run as. It only ever loads our own pages here.
if (process.getuid?.() === 0) flags.push("--no-sandbox");
const browser = spawn(chrome, [...flags, "about:blank"], { stdio: ["ignore", "ignore", "pipe"] });
const cleanup = () => {
  try { browser.kill(); } catch {}
  server.close();
  try { rmSync(profile, { recursive: true, force: true, maxRetries: 5 }); } catch {}
};
const endpoint = await new Promise((resolve) => {
  let log = "";
  const timer = setTimeout(() => resolve(null), 20000);
  browser.stderr.on("data", (chunk) => {
    log += chunk;
    const found = log.match(/DevTools listening on (ws:\/\/\S+)/);
    if (found) { clearTimeout(timer); resolve(found[1]); }
  });
  browser.on("exit", () => { clearTimeout(timer); resolve(null); });
});
if (!endpoint) {
  cleanup();
  console.log(`   SKIPPED: ${chrome} did not start in headless mode`);
  process.exit(SKIP);
}

const socket = new WebSocket(endpoint);
await new Promise((resolve, reject) => { socket.onopen = resolve; socket.onerror = reject; });
let lastId = 0;
const pending = new Map();
const waiters = [];
socket.onmessage = (event) => {
  const message = JSON.parse(event.data);
  if (message.id && pending.has(message.id)) {
    const { resolve, reject } = pending.get(message.id);
    pending.delete(message.id);
    message.error ? reject(new Error(JSON.stringify(message.error))) : resolve(message.result);
  } else if (message.method) {
    for (const waiter of [...waiters]) if (waiter.method === message.method) { waiters.splice(waiters.indexOf(waiter), 1); waiter.resolve(); }
  }
};
let session;
const send = (method, params = {}, toBrowser = false) => new Promise((resolve, reject) => {
  const id = ++lastId;
  pending.set(id, { resolve, reject });
  socket.send(JSON.stringify({ id, method, params, ...(toBrowser ? {} : { sessionId: session }) }));
});
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
const { targetId } = await send("Target.createTarget", { url: "about:blank" }, true);
session = (await send("Target.attachToTarget", { targetId, flatten: true }, true)).sessionId;
await send("Page.enable");
await send("Runtime.enable");
// Colours are read right after a key press, so they must not be half-way through a transition.
await send("Page.addScriptToEvaluateOnNewDocument", {
  source: `addEventListener("DOMContentLoaded", () => { const style = document.createElement("style");
    style.textContent = "*, ::before, ::after { transition: none !important; }"; document.head.append(style); });`,
});

const page = {
  async size(width, height) {
    await send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: 1, mobile: width < 600 });
  },
  async media(scheme, forced = false) {
    await send("Emulation.setEmulatedMedia", {
      features: [{ name: "prefers-color-scheme", value: scheme }, { name: "forced-colors", value: forced ? "active" : "none" }],
    });
  },
  async open(path) {
    const loaded = new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error(`timeout loading ${path}`)), 20000);
      waiters.push({ method: "Page.loadEventFired", resolve: () => { clearTimeout(timer); resolve(); } });
    });
    await send("Page.navigate", { url: origin + path });
    await loaded;
    await this.run(`document.fonts.ready.then(() => 1)`);
    await sleep(120);
  },
  async run(expression) {
    const result = await send("Runtime.evaluate", { expression, returnByValue: true, awaitPromise: true });
    if (result.exceptionDetails) throw new Error(result.exceptionDetails.exception?.description ?? "evaluation failed");
    return result.result.value;
  },
  async tab() {
    const key = { key: "Tab", code: "Tab", windowsVirtualKeyCode: 9, nativeVirtualKeyCode: 9 };
    await send("Input.dispatchKeyEvent", { type: "rawKeyDown", ...key });
    await send("Input.dispatchKeyEvent", { type: "keyUp", ...key });
    await sleep(40);
  },
};

// ---- what runs inside the page --------------------------------------------------------------------------------------
// Colours go through a canvas, so every notation the browser knows (oklch, color-mix, hsl) becomes sRGB.
const COLOUR = String.raw`
  const canvas = document.createElement("canvas"); canvas.width = canvas.height = 1;
  const context = canvas.getContext("2d", { willReadFrequently: true });
  const parse = (colour) => { context.clearRect(0, 0, 1, 1); context.fillStyle = "rgba(0,0,0,0)"; context.fillStyle = colour; context.fillRect(0, 0, 1, 1);
    const d = context.getImageData(0, 0, 1, 1).data; return [d[0], d[1], d[2], d[3] / 255]; };
  const over = (top, bottom) => [0, 1, 2].map((i) => top[i] * top[3] + bottom[i] * (1 - top[3])).concat([1]);
  const luminance = (c) => { const f = (v) => { v /= 255; return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); };
    return 0.2126 * f(c[0]) + 0.7152 * f(c[1]) + 0.0722 * f(c[2]); };
  const ratio = (a, b) => { const l1 = luminance(a), l2 = luminance(b); return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05); };
  const hex = (c) => "#" + [0, 1, 2].map((i) => Math.round(c[i]).toString(16).padStart(2, "0")).join("");
  const pageColour = () => { let c = parse(getComputedStyle(document.documentElement).backgroundColor);
    if (c[3] === 0) c = parse(getComputedStyle(document.body).backgroundColor); if (c[3] === 0) c = [255, 255, 255, 1];
    return over(c, [255, 255, 255, 1]); };
  const behind = (element) => { const stack = [];
    for (let n = element; n && n.nodeType === 1; n = n.parentElement) { const c = parse(getComputedStyle(n).backgroundColor); if (c[3] > 0) { stack.push(c); if (c[3] === 1) break; } }
    let base = pageColour(); for (let i = stack.length - 1; i >= 0; i--) base = over(stack[i], base); return base; };
  const name = (element) => { let s = element.tagName.toLowerCase(); if (element.id) s += "#" + element.id;
    const classes = typeof element.className === "string" ? element.className.trim().split(/\s+/).filter((x) => x && !x.startsWith("hx:")).slice(0, 2) : [];
    return classes.length ? s + "." + classes.join(".") : s; };
`;

const CONTRAST = String.raw`(() => { ${COLOUR}
  const shown = (element) => { for (let n = element; n && n.nodeType === 1; n = n.parentElement) { const s = getComputedStyle(n);
      if (s.display === "none" || s.visibility !== "visible") return false;
      if (s.position === "absolute" && s.overflow === "hidden" && parseFloat(s.width) <= 1 && parseFloat(s.height) <= 1) return false; }
    const r = element.getBoundingClientRect(); return r.width >= 1 && r.height >= 1; };
  const opacity = (element) => { let o = 1; for (let n = element; n && n.nodeType === 1; n = n.parentElement) o *= parseFloat(getComputedStyle(n).opacity); return o; };
  const failures = new Map(); let texts = 0;
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const text = node.nodeValue.replace(/\s+/g, " ").trim(); const element = node.parentElement;
    if (!text || !element || ["SCRIPT", "STYLE", "NOSCRIPT", "TEMPLATE"].includes(element.tagName) || !shown(element)) continue;
    const alpha = opacity(element); if (alpha === 0) continue; // faded out until needed, such as "Scroll to top"
    const style = getComputedStyle(element); const background = behind(element);
    const colour = parse(style.color); const ink = over([colour[0], colour[1], colour[2], colour[3] * alpha], background);
    const size = parseFloat(style.fontSize), weight = parseInt(style.fontWeight, 10) || 400;
    const need = size >= 24 || (size >= 18.66 && weight >= 700) ? 3 : 4.5; const got = ratio(ink, background); texts++;
    if (got < need) { const where = (element.closest("nav,aside,footer,main,dialog") ? name(element.closest("nav,aside,footer,main,dialog")) + " > " : "") + name(element);
      const key = where + hex(ink) + hex(background);
      if (!failures.has(key)) failures.set(key, got.toFixed(2) + ":1, needs " + need + ": " + hex(ink) + " on " + hex(background) + " in " + where + ' "' + text.slice(0, 40) + '"'); }
  }
  return { texts, failures: [...failures.values()] };
})()`;

const STOP = String.raw`(() => { ${COLOUR}
  const element = document.activeElement; if (!element || element === document.body) return null;
  if (element.dataset.a11ySeen) return null; // the walk is back at the first stop
  element.dataset.a11ySeen = "1";
  const style = getComputedStyle(element); const r = element.getBoundingClientRect();
  let hidden = ""; for (let n = element; n && n.nodeType === 1; n = n.parentElement) { const s = getComputedStyle(n);
    if (s.visibility === "hidden" || parseFloat(s.opacity) === 0 || n.getAttribute("aria-hidden") === "true" || n.inert) { hidden = name(n); break; } }
  const around = element.parentElement ? behind(element.parentElement) : pageColour();
  const outline = over(parse(style.outlineColor), around);
  const label = (element.getAttribute("aria-label") || element.innerText || element.getAttribute("title") || (element.querySelector("img") || {}).alt || "").replace(/\s+/g, " ").trim().slice(0, 48);
  return { what: name(element) + (label ? ' "' + label + '"' : ""), named: !!label, region: element.getAttribute("role") === "region",
    onScreen: r.width > 0 && r.height > 0 && r.bottom > 0 && r.right > 0 && r.top < innerHeight && r.left < innerWidth, hidden,
    style: style.outlineStyle, width: parseFloat(style.outlineWidth), colour: hex(outline), contrast: +ratio(outline, around).toFixed(2), around: hex(around) };
})()`;

// ---- the checks -----------------------------------------------------------------------------------------------------
const failures = [];
const pages = [];
(function collect(directory) {
  for (const entry of readdirSync(directory, { withFileTypes: true })) {
    const file = join(directory, entry.name);
    if (entry.isDirectory()) collect(file);
    else if (entry.name === "index.html") pages.push(("/" + relative(root, directory).split(sep).join("/") + "/").replace("//", "/"));
    else if (entry.name === "404.html") pages.push("/404.html");
  }
})(root);
pages.sort();
const guide = pages.includes("/docs/install/") ? "/docs/install/" : pages.find((p) => p.startsWith("/docs/")) ?? "/";

try {
  // 1. Contrast
  let texts = 0, views = 0;
  for (const [scheme, width] of [["light", 1280], ["dark", 1280], ["light", 360], ["dark", 360]]) {
    await page.size(width, 900);
    await page.media(scheme);
    for (const path of width === 360 ? ["/", guide] : pages) {
      await page.open(path);
      const result = await page.run(CONTRAST);
      texts += result.texts; views++;
      for (const failure of result.failures) failures.push(`contrast, ${scheme} at ${width} px, ${path}: ${failure}`);
    }
  }
  console.log(`   contrast: ${texts} texts in ${views} views of ${pages.length} pages, light and dark`);

  // 2. Focus
  let stops = 0, walks = 0;
  const views2 = [["light", false, 1280], ["dark", false, 1280], ["light", true, 1280], ["dark", true, 1280], ["light", false, 360], ["dark", false, 360]];
  for (const [scheme, forced, width] of views2) {
    await page.size(width, width === 360 ? 740 : 900);
    await page.media(scheme, forced);
    for (const path of ["/", guide]) {
      await page.open(path);
      let count = 0; const view = `${scheme}${forced ? ", forced colours" : ""} at ${width} px, ${path}`; walks++;
      if (walk && path === "/") console.log(`   tab order, ${view}:`);
      for (let i = 0; i < 200; i++) {
        await page.tab();
        const stop = await page.run(STOP);
        if (!stop) break;
        count++; stops++;
        if (walk && path === "/") console.log(`     ${String(count).padStart(2)}. ${stop.what}  [outline ${stop.style} ${stop.width}px ${stop.colour}, ${stop.contrast}:1]`);
        if (!stop.onScreen) failures.push(`focus, ${view}: ${stop.what} takes focus off the screen`);
        if (stop.hidden) failures.push(`focus, ${view}: ${stop.what} takes focus inside hidden ${stop.hidden}`);
        if (stop.style === "none" || stop.width < 2) failures.push(`focus, ${view}: ${stop.what} shows no outline (${stop.style} ${stop.width}px)`);
        else if (!forced && stop.contrast < 3) failures.push(`focus, ${view}: outline ${stop.colour} of ${stop.what} has ${stop.contrast}:1 against ${stop.around}, needs 3`);
        if (stop.region && !stop.named) failures.push(`focus, ${view}: scrolling region ${stop.what} has no name`);
      }
      if (count < 5) failures.push(`focus, ${view}: only ${count} tab stops, the walk did not work`);
    }
  }
  console.log(`   focus: ${stops} tab stops in ${walks} walks: light, dark, forced colours, 1280 and 360 px`);

  // 3. Reflow
  await page.media("light");
  for (const width of [320, 360]) {
    await page.size(width, 740);
    for (const path of ["/", guide, "/404.html"]) {
      await page.open(path);
      const wide = await page.run(`document.documentElement.scrollWidth`);
      if (wide > width) failures.push(`reflow: ${path} is ${wide} px wide in a ${width} px window`);
    }
  }
  console.log("   reflow: no sideways scrolling of the page at 320 and 360 px");
} catch (error) {
  failures.push(`the checks did not run to the end: ${error.message}`);
}

socket.close();
cleanup();
for (const failure of failures) console.log(`   FAIL: ${failure}`);
process.exit(failures.length ? 1 : 0);
