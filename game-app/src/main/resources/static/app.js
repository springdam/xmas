"use strict";

/* =====================================================================
   XMAS-GAME web client. Plain JS, no build step.
   Server is the source of truth: poll → render → post actions.
   ===================================================================== */

const $ = (id) => document.getElementById(id);

// ---------------------------------------------------------------------
// State (mirrored to localStorage so a refresh keeps you logged in)
// ---------------------------------------------------------------------

const STORAGE_KEY = "xmas.state.v1";
const PERSISTED = ["sessionToken", "accountId", "username", "gameId", "playerId", "isAdmin", "observeGameId"];

const state = {
  baseUrl: "",          // same origin: the UI is served by game-app
  sessionToken: null,
  accountId: null,
  username: null,       // kept after logout to prefill the login form
  gameId: null,
  playerId: null,
  isAdmin: false,
  observeGameId: null, // the game we are watching, if any
  actions: [],          // action catalog, fetched once per game screen
  clockSkew: 0,         // server clock minus ours, in ms
};

function persist() {
  const saved = Object.fromEntries(PERSISTED.map((k) => [k, state[k]]));
  try { localStorage.setItem(STORAGE_KEY, JSON.stringify(saved)); } catch { /* private mode: ignore */ }
}

function restore() {
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY)) || {};
    for (const k of PERSISTED) if (k in saved) state[k] = saved[k];
  } catch { /* corrupt or blocked storage: start fresh */ }
}

function clearSession() {
  Object.assign(state, {
    sessionToken: null, accountId: null, gameId: null, playerId: null, isAdmin: false, observeGameId: null, actions: [],
  });
  persist();
}

// ---------------------------------------------------------------------
// API
// ---------------------------------------------------------------------

class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

async function api(method, path, body) {
  const headers = {};
  if (body !== undefined) headers["Content-Type"] = "application/json";
  if (state.sessionToken) headers["X-Session-Token"] = state.sessionToken;

  let res;
  try {
    res = await fetch(state.baseUrl + path, {
      method, headers, body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new ApiError(0, "Cannot reach the server. Check your connection.");
  }

  // Timers from the server (completesAt) are on its clock; remember how far ours is off.
  const serverDate = Date.parse(res.headers.get("Date") || "");
  if (serverDate) {
    const skew = serverDate - Date.now();
    state.clockSkew = Math.abs(skew) > 1500 ? skew : 0;   // Date has 1s resolution: ignore jitter
  }

  const text = await res.text();
  let data = null;
  if (text) { try { data = JSON.parse(text); } catch { /* non-JSON body */ } }

  if (res.ok && method !== "GET") countAction(path);

  if (!res.ok) {
    // A 401 while holding a token means the session is gone: back to login.
    if (res.status === 401 && state.sessionToken) logout();
    throw new ApiError(res.status, errorMessage(res.status, data));
  }
  return data;
}

function errorMessage(status, data) {
  if (data && typeof data.message === "string" && data.message) return data.message;
  // Bean-validation failures come back in Spring's default shape without `message`.
  if (status === 400) return "The server rejected that request. Check your input.";
  if (status === 403) return "You are not allowed to do that.";
  if (status === 404) return "Not found.";
  return `Server error (HTTP ${status}).`;
}

// ---------------------------------------------------------------------
// Party statistics: clicks and actions per minute (just for fun)
// ---------------------------------------------------------------------

// Every click or tap on the game screen counts, whether it does anything or not; every request that changes
// something (a build, a strike, a vote...) counts as an action. The counts go to the server every 5 seconds.
const clickStats = { clicks: 0, actions: 0, sending: false };
const ACTIVITY_REPORT_MS = 5000;

const countingClicks = () => !!(state.gameId && state.playerId && !state.isAdmin && !$("game").hidden);

function countAction(path) {
  if (countingClicks() && !path.endsWith("/activity")) clickStats.actions += 1;
}

async function reportActivity() {
  const { clicks, actions } = clickStats;
  if (clickStats.sending || (!clicks && !actions) || !state.playerId || state.isAdmin) return;
  clickStats.sending = true;
  try {
    await api("POST", `/players/${state.playerId}/activity`, { clicks, actions });
    clickStats.clicks -= clicks;
    clickStats.actions -= actions;
  } catch { /* try again with the next report */ }
  finally { clickStats.sending = false; }
}

document.addEventListener("pointerdown", () => { if (countingClicks()) clickStats.clicks += 1; }, true);
setInterval(reportActivity, ACTIVITY_REPORT_MS);

/** Clicks or actions per minute of play (ticks only pass while the game runs). */
function perMinute(count, info) {
  const minutes = Math.max(1, ((info?.currentTick || 0) * (info?.tickDurationMillis || 5000)) / 60000);
  return (count || 0) / minutes;
}

/** The click awards: most clicks, and most actions per minute (nations only). */
function clickAwards(players, info) {
  const nations = players.filter((p) => !p.admin);
  const by = (score) => [...nations].sort((a, b) => score(b) - score(a));
  return {
    clicks: by((p) => p.clicks || 0),
    apm: by((p) => perMinute(p.actionsTaken, info)),
  };
}

// ---------------------------------------------------------------------
// Toasts
// ---------------------------------------------------------------------

const MAX_TOASTS = 3;

function toast(message, kind = "info") {
  const el = document.createElement("div");
  el.className = `toast ${kind}`;
  el.setAttribute("role", kind === "error" ? "alert" : "status");
  if (kind === "error") {
    const head = document.createElement("span");
    head.className = "hd";
    head.textContent = "GURU MEDITATION";
    el.append(head);
  }
  el.append(document.createTextNode(message));
  el.addEventListener("click", () => el.remove());

  const box = $("toasts");
  box.append(el);
  while (box.children.length > MAX_TOASTS) box.firstElementChild.remove();
  setTimeout(() => el.remove(), kind === "info" ? 3500 : 6000);   // errors and alerts linger
}

const toastError = (e) => toast(e.message || String(e), "error");

// ---------------------------------------------------------------------
// Theme (Workbench 1.3 / 2.0 / Copper) — a per-device preference
// ---------------------------------------------------------------------

const THEME_KEY = "xmas.theme";
const THEMES = { wb: "Workbench 1.3", wb2: "Workbench 2.0", cu: "Copper" };

function applyTheme(theme) {
  document.documentElement.dataset.theme = theme;
  const title = getComputedStyle(document.documentElement).getPropertyValue("--title").trim();
  document.querySelector('meta[name="theme-color"]').content = title;
}

function cycleTheme() {
  const keys = Object.keys(THEMES);
  const next = keys[(keys.indexOf(document.documentElement.dataset.theme) + 1) % keys.length];
  try { localStorage.setItem(THEME_KEY, next); } catch { /* ignore */ }
  applyTheme(next);
  toast(`Theme: ${THEMES[next]}`);
}

function initTheme() {
  applyTheme(document.documentElement.dataset.theme || "wb");
  // Without a saved choice, keep following the system light/dark setting.
  matchMedia("(prefers-color-scheme: dark)").addEventListener("change", (e) => {
    let saved = null;
    try { saved = localStorage.getItem(THEME_KEY); } catch { /* ignore */ }
    if (!saved) applyTheme(e.matches ? "cu" : "wb");
  });
  $("themeBtn").addEventListener("click", cycleTheme);
}

// ---------------------------------------------------------------------
// Screens
// ---------------------------------------------------------------------

const SCREEN_TITLES = {
  auth: "XMAS-GAME WORKBENCH",
  lobby: "XMAS-GAME · LOBBY",
  admin: "XMAS-GAME · SITE ADMIN",
  game: "XMAS-GAME",
  observer: "XMAS-GAME · OBSERVER",
};

function show(screen) {
  for (const id of Object.keys(SCREEN_TITLES)) $(id).hidden = id !== screen;
  $("screenTitle").textContent = SCREEN_TITLES[screen];
  $("gmBar").hidden = true;       // only the game master's game screen shows it
  $("playerBar").hidden = true;   // only a nation's game screen shows it
  if (screen !== "game") document.body.classList.remove("tabbed", "gm");
  document.body.classList.toggle("site-admin", screen === "admin");
  document.body.classList.toggle("observer", screen === "observer");
  window.scrollTo(0, 0);
}

/** Disables the buttons while `fn` runs, so a double tap can't submit twice. */
async function busy(buttons, fn) {
  buttons.forEach((b) => { b.disabled = true; });
  try { return await fn(); } finally { buttons.forEach((b) => { b.disabled = false; }); }
}

// ---------------------------------------------------------------------
// Polling
// ---------------------------------------------------------------------

/**
 * Calls `fn` every `intervalMs` (a number, or a function returning one) until stopped. Never overlaps calls, skips
 * rounds while the tab is hidden, and toasts a failure only once per streak
 * so a flaky connection doesn't flood the screen.
 */
function makePoller(fn, intervalMs) {
  let running = false;
  let timer = null;
  let failing = false;

  async function loop() {
    if (!running) return;
    if (!document.hidden) {
      try {
        await fn();
        failing = false;
      } catch (e) {
        if (!failing && running && e.status !== 401) toastError(e);
        failing = true;
      }
    }
    if (running) timer = setTimeout(loop, typeof intervalMs === "function" ? intervalMs() : intervalMs);
  }

  return {
    start() { if (!running) { running = true; loop(); } },
    stop() { running = false; clearTimeout(timer); },
    now() { clearTimeout(timer); loop(); },
  };
}

const pollers = [];
function stopAllPolling() { pollers.forEach((p) => p.stop()); }

// Catch up immediately when the phone wakes the tab again.
document.addEventListener("visibilitychange", () => {
  if (!document.hidden) pollers.forEach((p) => p.now());
});

// ---------------------------------------------------------------------
// Small helpers
// ---------------------------------------------------------------------

/** "NORTH_KOREA" → "NORTH KOREA" */
const formatNation = (nation) => (nation ? nation.replaceAll("_", " ") : "");
/** The name a player's nation goes by: its own name (Change Nation name), else the real one. */
const displayNation = (p) => (p?.nickname ? p.nickname.toUpperCase() : formatNation(p?.nation));

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

// ---------------------------------------------------------------------
// Auth
// ---------------------------------------------------------------------

async function login(username, password) {
  const { accountId, sessionToken } = await api("POST", "/account/login", { username, password });
  Object.assign(state, { accountId, sessionToken, username });
  persist();
}

async function register(username, password) {
  await api("POST", "/account/register", { username, password });
  await login(username, password);
}

function logout() {
  stopAllPolling();
  if (!$("sheet").hidden) closeSheet();
  clearSession();
  showAuth();
}

function showAuth() {
  $("username").value = state.username || "";
  $("password").value = "";
  show("auth");
  scheduleNuke();
}

// A bit of fun: a few seconds after the title screen shows, the city gets nuked (twice).
// Once per page load, and never for players who ask for reduced motion.
const NUKE_DELAY_MS = 2500;
let nukeTimer = null;

function scheduleNuke() {
  if (nukeTimer || matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  nukeTimer = setTimeout(() => {
    if (!$("auth").hidden) $("auth").classList.add("nuked");
  }, NUKE_DELAY_MS);
}

function initAuth() {
  const form = $("authForm");
  const buttons = [$("loginBtn"), $("registerBtn")];
  const credentials = () => [$("username").value.trim(), $("password").value];

  const run = (fn, welcome) => busy(buttons, async () => {
    try {
      await fn(...credentials());
      $("password").value = "";
      toast(welcome());
      enterLobby();
    } catch (e) {
      toastError(e);
    }
  });

  form.addEventListener("submit", (e) => {
    e.preventDefault();
    run(login, () => `Welcome back, ${state.username}.`);
  });
  $("registerBtn").addEventListener("click", () => {
    if (!form.reportValidity()) return;
    run(register, () => `Account created. Welcome, ${state.username}.`);
  });
}

// ---------------------------------------------------------------------
// Lobby
// ---------------------------------------------------------------------

const MAX_NATIONS = 13;
const lobbyPoller = makePoller(pollLobby, 2000);
const gameListPoller = makePoller(pollGameList, 3000);
pollers.push(lobbyPoller, gameListPoller);

/** After login: back into the current game if we have one, else the menu. */
function enterLobby() {
  $("whoami").textContent = state.username || "?";
  if (state.observeGameId) openObserver();
  else if (state.gameId && state.playerId) openRoom();
  else openMenu();
}

// ---------------------------------------------------------------------
// Portraits: a selfie, framed and pixelated to 64x64 in the browser
// ---------------------------------------------------------------------

const AVATAR_SIZE = 64;
const portrait = {
  image: null,
  look: "retro",
  worn: {},        // slot -> { id, dx, dy }: one overlay per slot
  active: null,    // the overlay the nudge buttons move
};
const overlayById = (id) => PORTRAIT_OVERLAYS.find((o) => o.id === id);

/** A player's portrait as an <img>, or null when they have none. */
function avatarEl(p, cls = "avatar") {
  if (!p?.avatarUrl) return null;
  const img = el("img", cls);
  img.src = state.baseUrl + p.avatarUrl;
  img.alt = "";
  img.loading = "lazy";
  return img;
}

/** Your own portrait in the menu (cache-busted, so a new one shows at once). */
function showMyAvatar() {
  const img = $("myAvatar");
  img.onload = () => { img.hidden = false; $("myAvatarNone").hidden = true; $("sharePortrait").hidden = false; };
  img.onerror = () => { img.hidden = true; $("myAvatarNone").hidden = false; $("sharePortrait").hidden = true; };
  if (state.accountId) img.src = `${state.baseUrl}/account/${state.accountId}/avatar?v=${Date.now()}`;
}

function loadPortraitFile(file) {
  if (!file) return;
  const img = new Image();
  img.onload = () => {
    portrait.image = img;
    $("portraitSheet").hidden = false;
    drawPortrait();
  };
  img.onerror = () => toast("That photo could not be read.", "error");
  img.src = URL.createObjectURL(file);
}

const BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]];

/** Crops a square around the face, shrinks it to 64x64 and (retro look) posterizes it with dithering. */
function drawPortrait() {
  const img = portrait.image;
  if (!img) return;
  const zoom = Number($("portraitZoom").value);
  const shift = Number($("portraitShift").value);
  const side = Math.min(img.naturalWidth, img.naturalHeight) / zoom;
  const sx = (img.naturalWidth - side) / 2;
  const sy = Math.max(0, Math.min(img.naturalHeight - side, (img.naturalHeight - side) / 2 + shift * (img.naturalHeight - side) / 2));

  // Shrink in two steps for a cleaner average, then work on the 64x64 pixels.
  const mid = document.createElement("canvas");
  mid.width = mid.height = AVATAR_SIZE * 2;
  const mctx = mid.getContext("2d");
  mctx.imageSmoothingQuality = "high";
  mctx.drawImage(img, sx, sy, side, side, 0, 0, mid.width, mid.height);
  const canvas = $("portraitCanvas");
  const ctx = canvas.getContext("2d");
  ctx.imageSmoothingQuality = "high";
  ctx.clearRect(0, 0, AVATAR_SIZE, AVATAR_SIZE);
  ctx.drawImage(mid, 0, 0, AVATAR_SIZE, AVATAR_SIZE);
  if (portrait.look === "retro") posterize(ctx);
  // Overlays go on last so they stay crisp; the beard under the mustache, hats on top.
  for (const slot of ["chin", "mouth", "eyes", "head"]) {
    const worn = portrait.worn[slot];
    if (worn) drawPortraitOverlay(ctx, overlayById(worn.id), worn.dx, worn.dy);
  }
}

/** The retro look: fewer colours, ordered dithering, a little more colour and contrast. */
function posterize(ctx) {
  const data = ctx.getImageData(0, 0, AVATAR_SIZE, AVATAR_SIZE);
  const px = data.data;
  const levels = 6, step = 255 / (levels - 1);
  for (let y = 0; y < AVATAR_SIZE; y++) {
    for (let x = 0; x < AVATAR_SIZE; x++) {
      const i = (y * AVATAR_SIZE + x) * 4;
      const grey = (px[i] + px[i + 1] + px[i + 2]) / 3;
      const nudge = (BAYER[y % 4][x % 4] / 16 - 0.5) * step;
      for (let c = 0; c < 3; c++) {
        let v = px[i + c];
        v = grey + (v - grey) * 1.25;              // a touch more colour
        v = (v - 128) * 1.1 + 128;                 // and contrast
        v = Math.round((v + nudge) / step) * step;
        px[i + c] = Math.max(0, Math.min(255, v));
      }
    }
  }
  ctx.putImageData(data, 0, 0);
}

async function savePortrait() {
  const image = $("portraitCanvas").toDataURL("image/png").split(",")[1];
  await busy([$("portraitSave")], async () => {
    try {
      await api("PUT", "/account/avatar", { image });
      $("portraitSheet").hidden = true;
      showMyAvatar();
      toast("Portrait saved.");
    } catch (e) { toastError(e); }
  });
}

/**
 * A 1080x1080 share card in the current theme: the pixel portrait blown up crisp, the game's name and the player's.
 */
async function portraitCard() {
  const css = getComputedStyle(document.documentElement);
  const color = (name) => css.getPropertyValue(name).trim();
  await document.fonts.load("64px Silkscreen").catch(() => null);
  const size = 1080, pic = 704, x = (size - pic) / 2, y = 150;
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = size;
  const g = canvas.getContext("2d");
  g.fillStyle = color("--bg");
  g.fillRect(0, 0, size, size);
  g.fillStyle = color("--lo");
  g.fillRect(x - 16, y - 16, pic + 32, pic + 32);   // a chunky frame, like the game's windows
  g.fillStyle = color("--hi");
  g.fillRect(x - 8, y - 8, pic + 16, pic + 16);
  g.imageSmoothingEnabled = false;                  // keep the pixels square
  g.drawImage($("myAvatar"), x, y, pic, pic);
  g.textAlign = "center";
  g.fillStyle = color("--accent");
  g.font = "bold 72px Silkscreen, monospace";
  g.fillText("XMAS-GAME", size / 2, 100);
  g.fillStyle = color("--ink");
  g.font = "56px Silkscreen, monospace";
  g.fillText((state.username || "").toUpperCase(), size / 2, y + pic + 100);
  g.fillStyle = color("--dim");
  g.font = "32px Silkscreen, monospace";
  g.fillText("Diplomacy. War. Nukes.", size / 2, y + pic + 160);
  return new Promise((resolve, reject) =>
    canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error("Could not draw the card"))), "image/png"));
}

/**
 * Shares a drawn card through the device's share sheet (on a phone: Instagram, Facebook, Messenger...), or, where
 * there is none, downloads it as a PNG.
 */
async function shareCard(button, makeCard, fileName, title, text) {
  await busy([button], async () => {
    try {
      const name = `${fileName.toLowerCase().replace(/[^a-z0-9]+/g, "-")}.png`;
      const file = new File([await makeCard()], name, { type: "image/png" });
      const share = { files: [file], title, text };
      if (navigator.canShare?.(share)) {
        try {
          await navigator.share(share);
        } catch (e) {
          if (e.name !== "AbortError") throw e;   // closing the share sheet is fine
        }
        return;
      }
      const link = el("a");
      link.href = URL.createObjectURL(file);
      link.download = name;
      link.click();
      setTimeout(() => URL.revokeObjectURL(link.href), 10_000);
      toast("Card saved: post it wherever you like.");
    } catch (e) { toastError(e); }
  });
}

function sharePortrait() {
  return shareCard($("sharePortrait"), portraitCard, `xmas-game-${state.username || "portrait"}`,
    "My XMAS-GAME portrait", "My leader portrait in XMAS-GAME. Diplomacy. War. Nukes.");
}

/** A same-origin image drawn on a card, or null if it won't load. */
async function cardImage(url) {
  if (!url) return null;
  const img = new Image();
  img.src = state.baseUrl + url;
  try { await img.decode(); return img; } catch { return null; }
}

/** Shortens {@code text} with an ellipsis until it fits {@code width} in the context's current font. */
function fitText(g, text, width) {
  if (g.measureText(text).width <= width) return text;
  while (text.length > 1 && g.measureText(text + "…").width > width) text = text.slice(0, -1);
  return text + "…";
}

/**
 * A 1080x1350 leaderboard card in the current theme: the living ranked by score, the fallen last, the Mars winner
 * marked. {@code final} says whether these are the final standings or a snapshot mid-game.
 */
async function leaderboardCard(roster, info, final) {
  const nations = roster.filter((p) => !p.admin)
    .sort((a, b) => Number(a.eliminated) - Number(b.eliminated) || (b.score ?? 0) - (a.score ?? 0));
  const css = getComputedStyle(document.documentElement);
  const color = (name) => css.getPropertyValue(name).trim();
  await document.fonts.load("64px Silkscreen").catch(() => null);
  const faces = await Promise.all(nations.map((p) => cardImage(p.avatarUrl)));

  const W = 1080, H = 1350, pad = 60, top = 230, bottom = 110;
  const row = Math.min(110, Math.floor((H - top - bottom) / Math.max(1, nations.length)));
  const first = top + Math.max(0, (H - top - bottom - row * nations.length) / 2);   // a short list sits centred
  const face = Math.round(row * 0.72);
  const canvas = document.createElement("canvas");
  canvas.width = W;
  canvas.height = H;
  const g = canvas.getContext("2d");
  g.fillStyle = color("--bg");
  g.fillRect(0, 0, W, H);
  g.textBaseline = "middle";
  g.textAlign = "center";
  g.fillStyle = color("--accent");
  g.font = "bold 72px Silkscreen, monospace";
  g.fillText("XMAS-GAME", W / 2, 90);
  g.fillStyle = color("--ink");
  g.font = "40px Silkscreen, monospace";
  const minutes = Math.round(((info?.currentTick ?? 0) * (info?.tickDurationMillis ?? info?.normalTickMillis ?? 5000)) / 60000);
  g.fillText(final ? "FINAL STANDINGS" : `STANDINGS · ${minutes} MIN IN`, W / 2, 165);

  nations.forEach((p, i) => {
    const y = first + i * row, mid = y + row / 2;
    if (i % 2 === 0) {                             // zebra rows, like the game's tables
      g.fillStyle = color("--field");
      g.fillRect(pad - 20, y, W - 2 * (pad - 20), row);
    }
    const ink = p.eliminated ? color("--dim") : color("--ink");
    g.textAlign = "left";
    g.fillStyle = i === 0 && !p.eliminated ? color("--accent") : ink;
    g.font = `bold ${Math.round(row * 0.4)}px Silkscreen, monospace`;
    g.fillText(String(i + 1), pad, mid);
    const fx = pad + 80;
    if (faces[i]) {
      g.imageSmoothingEnabled = false;
      g.fillStyle = color("--lo");
      g.fillRect(fx - 4, mid - face / 2 - 4, face + 8, face + 8);
      g.drawImage(faces[i], fx, mid - face / 2, face, face);
    }
    const tx = fx + face + 24, scoreX = W - pad;
    g.font = `bold ${Math.round(row * 0.34)}px Silkscreen, monospace`;
    const score = p.eliminated ? "FALLEN" : fmtCash(p.score ?? 0);
    const scoreWidth = g.measureText(score).width;
    g.textAlign = "right";
    g.fillStyle = p.eliminated ? color("--bad") : ink;
    g.fillText(score, scoreX, mid);
    g.textAlign = "left";
    const nameWidth = scoreX - scoreWidth - 30 - tx;
    const won = info?.winnerPlayerId === p.id;
    g.fillStyle = ink;
    g.font = `${Math.round(row * 0.3)}px Silkscreen, monospace`;
    g.fillText(fitText(g, (won ? "★ " : "") + displayNation(p), nameWidth), tx, mid - row * 0.16);
    g.fillStyle = color("--dim");
    g.font = `${Math.round(row * 0.22)}px Silkscreen, monospace`;
    g.fillText(fitText(g, won ? `${p.username} · reached Mars` : p.username || "", nameWidth), tx, mid + row * 0.2);
  });

  g.textAlign = "center";
  g.fillStyle = color("--dim");
  g.font = "32px Silkscreen, monospace";
  g.fillText("Diplomacy. War. Nukes.", W / 2, H - 55);
  return new Promise((resolve, reject) =>
    canvas.toBlob((blob) => (blob ? resolve(blob) : reject(new Error("Could not draw the card"))), "image/png"));
}

function shareLeaderboard(button, final) {
  const info = final ? finaleInfo : game.info;
  const roster = final ? finaleRoster : world.roster;
  return shareCard(button, () => leaderboardCard(roster, info, final),
    final ? "xmas-game-final-standings" : "xmas-game-standings",
    final ? "XMAS-GAME: the final standings" : "XMAS-GAME: the standings",
    final ? "The final standings of our XMAS-GAME. Diplomacy. War. Nukes." : "How the world stands in our XMAS-GAME right now.");
}

function initPortrait() {
  $("sharePortrait").addEventListener("click", sharePortrait);
  for (const id of ["selfieInput", "photoInput"]) {
    $(id).addEventListener("change", (e) => { loadPortraitFile(e.target.files[0]); e.target.value = ""; });
  }
  for (const id of ["portraitZoom", "portraitShift"]) $(id).addEventListener("input", drawPortrait);
  for (const btn of document.querySelectorAll("[data-look]")) {
    btn.addEventListener("click", () => {
      portrait.look = btn.dataset.look;
      for (const b of document.querySelectorAll("[data-look]")) b.setAttribute("aria-pressed", String(b === btn));
      drawPortrait();
    });
  }
  buildOverlayPicker();
  for (const btn of document.querySelectorAll("[data-nudge]")) {
    btn.addEventListener("click", () => {
      const worn = Object.values(portrait.worn).find((w) => w.id === portrait.active);
      if (!worn) return;
      const [dx, dy] = btn.dataset.nudge.split(",").map(Number);
      worn.dx = Math.max(-24, Math.min(24, worn.dx + dx));
      worn.dy = Math.max(-24, Math.min(24, worn.dy + dy));
      drawPortrait();
    });
  }
  for (const node of document.querySelectorAll("[data-close-portrait]")) {
    node.addEventListener("click", () => { $("portraitSheet").hidden = true; });
  }
  $("portraitSave").addEventListener("click", savePortrait);
}

/** One toggle per overlay; picking one replaces whatever else sat in its slot. */
function buildOverlayPicker() {
  $("portraitOverlays").replaceChildren(...PORTRAIT_OVERLAYS.map((overlay) => {
    const btn = el("button", "btn");
    btn.type = "button";
    btn.dataset.overlay = overlay.id;
    btn.append(portraitOverlayIcon(overlay), el("span", "", overlay.label));
    btn.addEventListener("click", () => {
      const worn = portrait.worn[overlay.slot];
      if (worn?.id === overlay.id && portrait.active !== overlay.id) {
        portrait.active = overlay.id;          // first tap on a worn one picks it for moving
      } else if (worn?.id === overlay.id) {
        delete portrait.worn[overlay.slot];    // tapping the selected one takes it off
        portrait.active = null;
      } else {
        portrait.worn[overlay.slot] = { id: overlay.id, dx: 0, dy: 0 };
        portrait.active = overlay.id;
      }
      updateOverlayPicker();
      drawPortrait();
    });
    return btn;
  }));
  updateOverlayPicker();
}

function updateOverlayPicker() {
  const wornIds = new Set(Object.values(portrait.worn).map((w) => w.id));
  for (const btn of $("portraitOverlays").querySelectorAll("[data-overlay]")) {
    btn.setAttribute("aria-pressed", String(wornIds.has(btn.dataset.overlay)));
  }
  const active = wornIds.has(portrait.active) ? overlayById(portrait.active) : null;
  $("nudgeLabel").textContent = active ? `MOVE ${active.label}` : "PICK ONE TO MOVE IT";
  for (const btn of document.querySelectorAll("[data-nudge]")) btn.disabled = !active;
}

function openMenu() {
  showMyAvatar();
  lobbyPoller.stop();
  gameListSig = null;
  $("lobbyMenu").hidden = false;
  $("lobbyRoom").hidden = true;
  show("lobby");
  gameListPoller.start();
  checkSiteAdmin();
}

/** Whether this screen has seen the game in the lobby: only then does its start get the countdown. */
let lobbySeen = false;

function openRoom() {
  gameListPoller.stop();
  $("adminStart").hidden = !state.isAdmin;
  $("waitHint").hidden = state.isAdmin;
  $("roster").replaceChildren();
  lobbySeen = false;
  $("lobbyMenu").hidden = true;
  $("lobbyRoom").hidden = false;
  show("lobby");
  prepareStartSong();
  lobbyPoller.start();
}

function leaveGame() {
  Object.assign(state, { gameId: null, playerId: null, isAdmin: false, actions: [] });
  persist();
  dropStartSong();
  openMenu();
}

async function createGame() {
  const game = await api("POST", "/games");
  await joinGame(game.id);
}

async function joinGame(gameId) {
  let player;
  try {
    player = await api("POST", `/games/${gameId}/players`);
  } catch (e) {
    // Rejoining (new phone, cleared storage): the server refuses a second join
    // ("already joined", or "no longer accepting" once started), so find ourselves in the roster.
    if (e.status !== 400) throw e;
    const roster = await api("GET", `/games/${gameId}/players`);
    player = roster.find((p) => p.username === state.username);
    if (!player) throw e;
  }
  Object.assign(state, { gameId, playerId: player.id, isAdmin: player.admin });
  persist();
  openRoom();
}

async function pollLobby() {
  let game, roster;
  try {
    [game, roster] = await Promise.all([
      api("GET", `/games/${state.gameId}`),
      api("GET", `/games/${state.gameId}/players`),
    ]);
  } catch (e) {
    if (e.status === 404) {         // game vanished (e.g. dev server restarted)
      toast("That game no longer exists.", "error");
      leaveGame();
      return;
    }
    throw e;
  }
  if (game.status === "LOBBY") lobbySeen = true;
  if (game.status !== "LOBBY") {
    lobbyPoller.stop();
    if (lobbySeen && game.status === "RUNNING") startCountdown();
    else dropStartSong();
    enterGame(game);
    return;
  }
  renderRoster(roster);
}

function renderRoster(roster) {
  const sorted = [...roster].sort((a, b) => Number(b.admin) - Number(a.admin));
  $("roster").replaceChildren(...sorted.map((p) => {
    const li = el("li");
    const face = avatarEl(p);
    if (face) li.append(face);
    li.append(el("span", "name", p.username));
    if (p.nation) li.append(el("span", "nation", formatNation(p.nation)));
    if (p.admin) li.append(el("span", "tag accent", "ADMIN"));
    if (p.id === state.playerId) li.append(el("span", "tag", "YOU"));
    return li;
  }));

  const nations = roster.filter((p) => !p.admin).length;
  $("rosterTitle").textContent = `PLAYERS ${roster.length}`;

  if (state.isAdmin) {
    let hint;
    if (nations === 0) hint = "Waiting for at least one player to join.";
    else if (nations > MAX_NATIONS) hint = `Too many players: at most ${MAX_NATIONS} nations.`;
    else hint = `${nations} ${nations === 1 ? "nation" : "nations"} ready. Nations are dealt at random.`;
    $("startHint").textContent = hint;
    $("startBtn").disabled = nations === 0 || nations > MAX_NATIONS;
  }
}

/** The open games list: every lobby and every game under way (to get back in, or to watch). */
let gameListSig = null;

async function pollGameList() {
  const games = await api("GET", "/games");
  // Rebuild only on change, so a tap never lands on a button that's being replaced.
  const sig = JSON.stringify(games);
  if (sig === gameListSig) return;
  gameListSig = sig;
  $("gameListEmpty").hidden = games.length > 0;
  $("gameList").replaceChildren(...games.map(gameRow));
}

function gameRow(g) {
  const li = el("li");
  li.append(el("span", "name", g.adminUsername ? `${g.adminUsername}'s game` : "New game"));
  if (g.status !== "LOBBY") li.append(el("span", `tag ${g.status === "PAUSED" ? "warn" : "good"}`, g.status));
  li.append(el("span", "count", `${g.nations}/${g.maxNations}`));
  if (g.joined) li.append(el("span", "tag", "YOU"));
  if (g.watching) li.append(el("span", "tag accent", "WATCHING"));

  const buttons = [];
  if (g.joined || (g.status === "LOBBY" && !g.watching)) {
    const full = !g.joined && g.nations >= g.maxNations && g.adminUsername;
    const btn = el("button", g.joined ? "btn" : "btn pri", g.joined ? "REJOIN" : full ? "FULL" : "JOIN");
    btn.type = "button";
    btn.disabled = Boolean(full);
    btn.addEventListener("click", () => busy([...buttons, $("createBtn")], async () => {
      try {
        await joinGame(g.id);
        toast(g.joined ? "Back in the game." : "Joined the game.");
      } catch (e) { toastError(e); }
    }));
    buttons.push(btn);
  }
  if (!g.joined) {
    // Watching is for a big screen: the observer view shows the whole world at once.
    const watch = el("button", g.watching || g.status !== "LOBBY" ? "btn pri" : "btn", g.watching ? "OPEN" : "WATCH");
    watch.type = "button";
    watch.title = "Follow this game on a big screen, without playing in it";
    watch.addEventListener("click", () => busy([...buttons, $("createBtn")], async () => {
      try {
        await watchGame(g.id);
      } catch (e) { toastError(e); }
    }));
    buttons.push(watch);
  }
  li.append(...buttons);
  return li;
}

function initLobby() {
  $("logoutBtn").addEventListener("click", logout);

  $("createBtn").addEventListener("click", () => busy([$("createBtn")], async () => {
    try {
      await createGame();
      toast("Game created. The others can join it from Open games.");
    } catch (e) { toastError(e); }
  }));

  $("startBtn").addEventListener("click", () => busy([$("startBtn")], async () => {
    try {
      const game = await api("POST", `/games/${state.gameId}/start`);
      lobbyPoller.stop();
      startCountdown();
      enterGame(game);
    } catch (e) { toastError(e); }
  }));

  $("leaveBtn").addEventListener("click", () => {
    const warning = state.isAdmin
      ? "Back to the menu? You stay the admin of this game, and you can rejoin it from Open games."
      : "Back to the menu? You stay on this game's player list, and you can rejoin it from Open games.";
    if (confirm(warning)) leaveGame();
  });
}

// ---------------------------------------------------------------------
// Game screen
// ---------------------------------------------------------------------

const VULNERABLE_BELOW = 25;
/** At 0% popularity the government falls outright; warn from here down. */
const TOPPLE_WARNING_AT = 5;
const TAB_KEY = "xmas.tab";

/** Latest server data for the game screen. */
const game = {
  info: null,         // GameResponse
  me: null,           // PlayerStateResponse
  lastCash: null,     // to show how much the treasury just moved
};

// Poll roughly twice per tick so changes show up promptly.
const gamePoller = makePoller(pollGame, () => {
  const tick = game.info?.tickDurationMillis || 5000;
  return Math.min(5000, Math.max(2000, tick / 2));
});
pollers.push(gamePoller);

const fmtCash = (n) => "$" + Math.round(n).toLocaleString("en-US");
/** The catalog's durations are at normal speed; this game may tick faster or slower. */
const speedScale = () => (game.info?.normalTickMillis && game.info?.tickDurationMillis
  ? game.info.tickDurationMillis / game.info.normalTickMillis : 1);
const realMs = (ms) => Math.round((ms || 0) * speedScale());
const popLevel = (p) => (p >= 50 ? "good" : p >= VULNERABLE_BELOW ? "warn" : "bad");
/** "RESEARCH_CENTRAL_BANKING" → "CENTRAL BANKING"; a few techs show a name other than their type's. */
const researchName = (type) => (type === "RESEARCH_NUCLEAR_PROGRAM" ? "FISSION PROGRAM"
  : type === "RESEARCH_ADVANCED_FARMING" ? "NEOCAPITALISTIC REFORMS"
  : type === "RESEARCH_COUNTER_INTELLIGENCE_DOCTRINE" ? "SECRET POLICE DOCTRINE"
  : type.replace(/^RESEARCH_/, "").replaceAll("_", " "));
/** Nuclear strikes and the stockpile field each one launches from. */
const WARHEADS = { SPECIAL_WEAPON_ATTACK: "nukes", THERMONUCLEAR_STRIKE: "fusionNukes" };
const isStrike = (type) => type in WARHEADS;
const warheadsFor = (me, type) => me.specialWeapons?.[WARHEADS[type]] ?? 0;
/**
 * The most popularity a strike can cost its launcher when it lands, as the server works it out from its own
 * settings (fallout with no bunkers plus the aggressor's disgrace, after Propaganda Ministry).
 */
const STRIKE_SELF_COST = { SPECIAL_WEAPON_ATTACK: "fissionStrikeSelfCost", THERMONUCLEAR_STRIKE: "fusionStrikeSelfCost" };
const strikeSelfCost = (me, type) => me.specialWeapons?.[STRIKE_SELF_COST[type]] ?? 0;
/**
 * Why launching this strike would bring down our own government, or null. Strikes of ours already in the air
 * count too: together they must leave the leader with at least 1% (at 0% the government falls).
 */
function strikeSelfDestructs(me, type) {
  const inFlight = pending.filter((p) => isStrike(p.actionType) && serverNow() < dueAt(p))
    .reduce((n, p) => n + strikeSelfCost(me, p.actionType), 0);
  const cost = inFlight + strikeSelfCost(me, type);
  if (me.player.popularity - cost >= 1) return null;
  return inFlight
    ? `Too unpopular: with strikes in the air, this would cost you up to ${cost}%`
    : `Too unpopular: this would cost you up to ${cost}%`;
}

// ---------- Start countdown: the screen goes black and counts down to the music ----------

/**
 * The song under the countdown: this stretch of a YouTube video, fading out at the end. Uploads come and go (the first
 * one, nendMLrpI-s, was taken down): a replacement must be the same recording (same length, 3:30) or the steps below
 * fall off the beat.
 */
const START_SONG = { videoId: "8zZD3bQ5PEs", from: 3, to: 17, fadeSeconds: 2 };
/** What the screen shows from each second of the song (0 = the "from" mark) on. */
const START_STEPS = [
  { at: 0, text: "GET READY", kind: "ready" },
  { at: 2, text: "5" }, { at: 4, text: "4" }, { at: 6, text: "3" }, { at: 8, text: "2" }, { at: 10, text: "1" },
  { at: 12, text: "GO!", kind: "go" },
];
const START_MUSIC_WAIT_MS = 2500;   // no music by then (sound blocked, an advert): count down in silence

const startSong = { player: null, ready: false, timer: null };

/** Loads the song, cued, into a hidden player while the screen waits for the start, so it plays at once then. */
async function prepareStartSong(stillWaiting = () => !$("lobby").hidden) {
  if (startSong.player) return;
  try {
    await loadYouTubeApi();
  } catch { return; }                // no YouTube: the countdown still runs, in silence
  if (startSong.player || !stillWaiting()) return;
  const spot = el("div");
  $("startSongPlayer").replaceChildren(spot);
  startSong.player = new YT.Player(spot, {
    width: 200, height: 200,
    playerVars: { controls: 0, disablekb: 1, fs: 0, rel: 0, playsinline: 1, iv_load_policy: 3 },
    events: {
      onReady: (e) => {
        startSong.ready = true;
        e.target.cueVideoById({ videoId: START_SONG.videoId, startSeconds: START_SONG.from, endSeconds: START_SONG.to });
      },
      // Taken down, or not allowed here (YouTube refuses embeds on a bare IP address): count down in silence at once.
      onError: (e) => {
        startSong.ready = false;
        console.warn(`The countdown song (YouTube ${START_SONG.videoId}) cannot play here: YouTube error ${e.data}.`);
      },
    },
  });
}

function dropStartSong() {
  clearInterval(startSong.timer);
  try { startSong.player?.destroy(); } catch { /* already gone */ }
  Object.assign(startSong, { player: null, ready: false, timer: null });
  $("startSongPlayer").replaceChildren();
}

/** The song's clock, in seconds past the "from" mark, or null while it is not really playing (loading, an advert). */
function startSongTime() {
  const p = startSong.player;
  if (!startSong.ready || p.getPlayerState?.() !== YT.PlayerState.PLAYING) return null;
  const t = p.getCurrentTime() - START_SONG.from;
  return t >= -0.5 && t < START_SONG.to - START_SONG.from + 1 ? Math.max(0, t) : null;
}

/** The screen goes black and counts down to GO! in time with the song, while the game loads underneath. */
function startCountdown(onDone) {
  const box = $("startCount");
  const num = $("startCountNum");
  const length = START_SONG.to - START_SONG.from;
  const p = startSong.ready ? startSong.player : null;
  if (p) {
    p.seekTo(START_SONG.from, true);
    p.unMute();
    p.setVolume(100);
    p.playVideo();
  }
  num.textContent = "";
  num.className = "";
  box.hidden = false;
  box.classList.remove("fade");
  const askedAt = performance.now();
  let clockFrom = null;              // performance.now() at song time 0, once we go by our own clock
  let last = 0;                      // the song time last seen
  let shown = -1;
  clearInterval(startSong.timer);
  startSong.timer = setInterval(() => {
    let t = clockFrom === null ? startSongTime() : null;
    if (t === null) {
      if (p && clockFrom === null && last === 0 && performance.now() - askedAt < START_MUSIC_WAIT_MS) return;   // on its way
      if (clockFrom === null) {      // no music after all, or it stopped (its end mark, an advert): go on by our own clock
        clockFrom = performance.now() - last * 1000;
        try { p?.stopVideo(); } catch { /* ignore */ }
      }
      t = (performance.now() - clockFrom) / 1000;
    }
    last = t;
    const step = START_STEPS.findLastIndex((s) => s.at <= t);
    if (step !== shown && step >= 0) {
      shown = step;
      const s = START_STEPS[step];
      const next = START_STEPS[step + 1]?.at ?? length;
      num.textContent = s.text;
      num.className = s.kind || "";
      num.style.animationDuration = `${next - s.at}s`;
      void num.offsetWidth;          // restart the slam animation for every step
      num.classList.add("slam");
      if (s.kind === "go" && navigator.userActivation?.hasBeenActive) navigator.vibrate?.(300);
    }
    const fadeFrom = length - START_SONG.fadeSeconds;
    if (p && clockFrom === null && t > fadeFrom) p.setVolume(Math.round(100 * Math.max(0, (length - t) / START_SONG.fadeSeconds)));
    if (t >= length - 0.6) box.classList.add("fade");
    if (t >= length) {
      clearInterval(startSong.timer);
      startSong.timer = null;
      setTimeout(() => { box.hidden = true; box.classList.remove("fade"); dropStartSong(); onDone?.(); }, 600);
    }
  }, 40);
}

async function enterGame(info) {
  game.info = info;
  game.infoAt = Date.now();
  game.me = null;
  game.lastCash = null;
  $("cash").textContent = "–";
  $("cashDelta").textContent = "";
  resetDash();
  resetNews();
  resetWorld();
  resetUn();
  resetAlliances();
  resetJukebox();
  resetEvents();
  show("game");
  selectTab(savedTab());
  // Admin view until we know better; the first poll sorts it out.
  applyRole(state.isAdmin);
  loadPending();
  loadCatalog();
  loadUnTypes();
  loadEventTypes();
  gamePoller.start();
  pendingTicker.start();
}

function leaveGameScreen() {
  gamePoller.stop();
  pendingTicker.stop();
  if (!$("sheet").hidden) closeSheet();
  hideDefeat();
}

// ---------- Defeat: the screen fades to black ----------

/** The game whose defeat screen is up (or was dismissed), so it fades in once per visit. */
let defeatFor = null;

function showDefeat() {
  if (defeatFor === state.gameId) return;
  defeatFor = state.gameId;
  if (!$("sheet").hidden) closeSheet();
  impacts.length = 0;   // the last blows no longer matter
  $("impact").hidden = true;
  const box = $("defeat");
  box.hidden = false;
  box.classList.remove("shown");
  void box.offsetWidth;   // start from transparent so the fade runs
  box.classList.add("shown");
  $("defeatLobby").focus({ preventScroll: true });
}

function hideDefeat() {
  $("defeat").hidden = true;
  $("defeat").classList.remove("shown");
  $("lastStand").hidden = true;
  lastStand.view = null;
  defeatFor = null;
}

// ---------- The last stand: a fallen nation's nuclear submarine ----------

/** The submarine's latest state from the server, and when it arrived (its countdown runs on from there). */
const lastStand = { view: null, at: 0, paused: false, sig: null };

/** Up to two last warheads, at any standing nation, until the sub's food runs out. */
function renderLastStand(me, roster, info) {
  const view = me.lastStand;
  $("lastStand").hidden = !view;
  lastStand.view = view || null;
  if (!view) return;
  lastStand.at = Date.now();
  lastStand.paused = info.status !== "RUNNING";
  const w = me.specialWeapons || {};
  const kinds = [["SPECIAL_WEAPON_ATTACK", "FISSION", w.nukes ?? 0], ["THERMONUCLEAR_STRIKE", "FUSION", w.fusionNukes ?? 0]]
    .filter(([, , n]) => n > 0);
  const targets = roster.filter((p) => !p.admin && !p.eliminated && p.id !== state.playerId);
  // Rebuild the pickers only when the choices change, so a pick in progress isn't reset by the poll.
  const sig = JSON.stringify([view.warheadsLeft, kinds, targets.map((p) => p.id)]);
  if (sig !== lastStand.sig) {
    lastStand.sig = sig;
    const keep = (sel) => sel.value;
    const [target, kind, count] = [keep($("lsTarget")), keep($("lsKind")), keep($("lsCount"))];
    $("lsTarget").replaceChildren(...targets.map((p) => {
      const o = el("option", "", `${displayNation(p)} · ${p.username}`);
      o.value = p.id;
      return o;
    }));
    $("lsKind").replaceChildren(...kinds.map(([type, label, n]) => {
      const o = el("option", "", `${label} (${n})`);
      o.value = type;
      return o;
    }));
    for (const [sel, value] of [[$("lsTarget"), target], [$("lsKind"), kind]]) {
      if ([...sel.options].some((o) => o.value === value)) sel.value = value;
    }
    fillLastStandCount(count);
  }
  tickLastStand();
}

/** How many of the chosen warheads the sub may fire: what is left of its two, and of that kind in stock. */
function fillLastStandCount(keep) {
  const view = lastStand.view;
  const w = game.me?.specialWeapons || {};
  const stock = $("lsKind").value === "THERMONUCLEAR_STRIKE" ? (w.fusionNukes ?? 0) : (w.nukes ?? 0);
  const most = Math.min(view?.warheadsLeft ?? 0, stock);
  $("lsCount").replaceChildren(...Array.from({ length: most }, (_, i) => {
    const o = el("option", "", String(i + 1));
    o.value = String(i + 1);
    return o;
  }));
  if (keep && Number(keep) <= most) $("lsCount").value = keep;
}

/** The countdown and what the sub can still do, once a second. */
function tickLastStand() {
  const view = lastStand.view;
  if (!view || $("lastStand").hidden) return;
  const left = Math.max(0, view.endsInMillis - (lastStand.paused ? 0 : Date.now() - lastStand.at));
  const canFire = view.warheadsLeft > 0 && $("lsKind").options.length > 0 && $("lsTarget").options.length > 0;
  let info;
  if (left <= 0) info = "Its food has run out.";
  else if (view.warheadsLeft <= 0) info = `It has fired its last warheads. Food for ${fmtClock(left)}.`;
  else if (!$("lsKind").options.length) info = `It can launch ${view.warheadsLeft} more, but you have no warheads left. Food for ${fmtClock(left)}.`;
  else {
    const price = state.actions.find((d) => d.actionType === "SPECIAL_WEAPON_ATTACK")?.costCash;
    info = `It can launch ${view.warheadsLeft} more warhead${view.warheadsLeft === 1 ? "" : "s"} at anyone. `
      + `Food for ${fmtClock(left)}${lastStand.paused ? " (paused)" : ""}.`
      + (price ? ` Launch costs ${fmtCash(price)} a warhead; you have ${fmtCash(game.me?.player?.cash ?? 0)}.` : "");
  }
  $("lastStandInfo").textContent = info;
  $("lastStandForm").hidden = !canFire || left <= 0;
  $("lsLaunch").disabled = lastStand.paused;
}

async function launchLastStand() {
  const type = $("lsKind").value;
  const target = $("lsTarget").value;
  const quantity = Number($("lsCount").value);
  if (!type || !target || !quantity) return;
  const name = $("lsTarget").selectedOptions[0]?.textContent || "them";
  if (!confirm(`Launch ${quantity} ${type === "THERMONUCLEAR_STRIKE" ? "fusion" : "fission"} warhead${quantity === 1 ? "" : "s"} at ${name}?`)) return;
  const msg = $("lastStandMsg");
  try {
    const result = await busy([$("lsLaunch")],
      () => api("POST", "/actions", { gameId: state.gameId, actionType: type, targetPlayerId: target, quantity }));
    const flight = Math.max(0, Date.parse(result.completesAt) - serverNow());
    msg.className = "last-stand-msg";
    msg.textContent = `Launched. ${quantity === 1 ? "The warhead lands" : "They land"} in ${fmtClock(flight)}.`;
    gamePoller.now();
  } catch (e) {
    msg.className = "last-stand-msg bad";
    msg.textContent = e.message || String(e);
  }
}

function initDefeat() {
  $("lsKind").addEventListener("change", () => fillLastStandCount($("lsCount").value));
  $("lsLaunch").addEventListener("click", launchLastStand);
  setInterval(tickLastStand, 1000);
  $("defeatLobby").addEventListener("click", (e) => {
    e.preventDefault();
    leaveGameScreen();
    leaveGame();
  });
}

/** The action catalog never changes during a game: fetch it once. */
async function loadCatalog() {
  if (state.actions.length) return;
  try {
    state.actions = await api("GET", "/actions");
    if (game.me && game.info) renderPlayer(game.me, game.info);
  } catch (e) { toastError(e); }
}

async function pollGame() {
  let info, me, roster, feed, unOverview, worldEvents, jukeboxState, allianceOverview;
  const jukeboxVersion = jukebox.version;   // a vote during this poll makes its jukebox state stale
  try {
    [info, me, roster, feed, unOverview, worldEvents, jukeboxState, allianceOverview] = await Promise.all([
      api("GET", `/games/${state.gameId}`),
      api("GET", `/players/${state.playerId}`),
      api("GET", `/games/${state.gameId}/players`),
      state.isAdmin ? null : api("GET", `/players/${state.playerId}/news?limit=${NEWS_LIMIT}`),
      state.isAdmin ? null : api("GET", `/games/${state.gameId}/un`),
      api("GET", `/games/${state.gameId}/world-events`).catch(() => null),
      state.isAdmin ? null : api("GET", `/games/${state.gameId}/jukebox`).catch(() => null),
      state.isAdmin ? null : api("GET", `/games/${state.gameId}/alliances`).catch(() => null),
    ]);
  } catch (e) {
    if (e.status === 404) {
      toast("That game no longer exists.", "error");
      leaveGameScreen();
      leaveGame();
      return;
    }
    throw e;
  }
  game.info = info;
  game.infoAt = Date.now();
  game.me = me;

  const adminView = me.player.admin && !me.player.nation;
  // A fallen player sees the screen fade to black (unless the whole game is over: then the results show).
  if (!adminView && me.player.eliminated && info.status !== "ENDED") {
    showDefeat();
    renderLastStand(me, roster, info);
  }
  applyRole(adminView);
  if (unOverview && !adminView) un.overview = unOverview;   // before rendering: it dims UN-banned actions
  if (worldEvents) events.overview = worldEvents;           // likewise for world events
  if (adminView) {
    await pollDash(roster);
    renderAdmin(info, roster);
  } else renderPlayer(me, info);
  receiveIncoming(adminView || me.player.eliminated ? [] : me.incoming, info.status === "PAUSED");
  if (feed) receiveNews(feed);
  if (allianceOverview && !adminView) alliances.overview = allianceOverview;   // before the roster: nations show their alliance
  if (!adminView) receiveRoster(roster);
  if (allianceOverview && !adminView) receiveAlliances(allianceOverview);
  if (unOverview && !adminView) receiveUn(unOverview);
  if (jukeboxState && !adminView && jukeboxVersion === jukebox.version) receiveJukebox(jukeboxState);
  renderBanners(info, me.player, adminView);
  if (info.status === "ENDED" && info.winnerPlayerId) showFinale(info, roster);
}

function renderPlayer(me, info) {
  renderNation(me);
  renderActions(me, info);
  renderPending();
  if (sheet.def) updateSheet();   // cash moved while the dialog is open
}

/** The admin gets a control console instead of a nation. */
function applyRole(adminView) {
  $("hud").hidden = adminView;
  $("playerBar").hidden = adminView;
  $("tabbar").hidden = adminView;
  $("adminPanel").hidden = !adminView;
  document.body.classList.toggle("tabbed", !adminView);
  document.body.classList.toggle("gm", adminView);   // the GM gets the full screen width (iPad dashboard)
  if (adminView) {
    for (const t of ["nation", "act", "world", "news", "un"]) $(`tab-${t}`).hidden = true;
    $("screenTitle").innerHTML = '<span class="gm-long">XMAS-GAME · GAME MASTER</span><span class="gm-short">GM</span>';
    $("gmBar").hidden = false;
  } else if (["nation", "act", "world", "news", "un"].every((t) => $(`tab-${t}`).hidden)) {
    selectTab(savedTab());
  }
}

// ---------- Tabs ----------

function savedTab() {
  try { return localStorage.getItem(TAB_KEY) || "nation"; } catch { return "nation"; }
}

function selectTab(name) {
  for (const btn of document.querySelectorAll("#tabbar [data-tab]")) {
    const on = btn.dataset.tab === name;
    $(`tab-${btn.dataset.tab}`).hidden = !on;
    if (on) btn.setAttribute("aria-current", "page"); else btn.removeAttribute("aria-current");
  }
  try { localStorage.setItem(TAB_KEY, name); } catch { /* ignore */ }
  if (name === "news") onNewsTabOpened();
  else news.openedMark = null;
  window.scrollTo(0, 0);
}

// ---------- Nation header + tab ----------

const SECTIONS = [
  { key: "economy", title: "ECONOMY", fields: [["farms", "Farms"], ["factories", "Factories"], ["robotFactories", "Robot fac."], ["banks", "Banks"], ["monuments", "Monuments"], ["earlyWarningRadars", "Radars"], ["fed", "Fed ind."]] },
  { key: "military", title: "MILITARY", fields: [["infantry", "Infantry"], ["tanks", "Tanks"], ["stealthBombers", "Bombers"], ["specialOps", "Spec. ops"], ["airDefenseBatteries", "Nuke def."], ["missileBatteries", "Drones"], ["nuclearSubs", "Nuclear subs"]] },
  { key: "espionage", title: "ESPIONAGE", half: true, fields: [["spies", "Spies"], ["counterIntel", "Police"], ["upkeepPerTick", "Upkeep"]] },
  { key: "specialWeapons", title: "WEAPONS", half: true, fields: [["nukes", "Fission"], ["fusionNukes", "Fusion"], ["espionageSatellites", "Satellites"]] },
  { key: "protection", title: "PROTECTION", fields: [["doublegangers", "Doubles"], ["bunkers", "Bunkers"], ["ninjaBodyguards", "Ninjas"]] },
];

function windowFrame(title, id) {
  const win = el("section", "win");
  const bar = el("div", "tbar");
  const heading = el("h3", "ttl hd", title);
  if (id) heading.id = id;
  bar.append(el("span", "gad"), heading, el("span", "grow"), el("span", "gad"));
  win.append(bar);
  return win;
}

/** Land: each economy building takes a plot; buildings under construction count as taken. */
const usesLand = (def) => (def.category === "ECONOMY" && def.actionType.startsWith("BUILD_"))
  || def.actionType === "BUILD_AIR_DEFENSE_BATTERY";
const freeLand = (me) => {
  const e = me.economy;
  return e?.landCapacity == null ? Infinity : Math.max(0, e.landCapacity - (e.landInUse ?? 0));
};

/** Builds the stat windows once; later polls only update the numbers. */
function buildNationSections() {
  const root = $("nationSections");
  let pair = null;
  for (const section of SECTIONS) {
    const win = windowFrame(section.title, `title-${section.key}`);
    const dl = el("dl", "stats");
    dl.style.setProperty("--cols", section.half ? 1 : 2);
    for (const [field, label] of section.fields) {
      const row = el("div", "stat");
      const dd = el("dd", "", "–");
      dd.id = `stat-${section.key}-${field}`;
      row.append(el("dt", "", label), dd);
      dl.append(row);
    }
    win.append(dl);
    if (section.half) {
      if (!pair) { pair = el("div", "half-pair"); root.append(pair); }
      pair.append(win);
    } else {
      pair = null;
      root.append(win);
    }
  }
}

/** Sets text and flashes it when a known value changes. */
function setValue(node, text) {
  if (node.textContent === text) return;
  const changed = node.textContent !== "–" && node.textContent !== "";
  node.textContent = text;
  if (changed) {
    node.classList.remove("bump");
    void node.offsetWidth;          // restart the animation
    node.classList.add("bump");
  }
}

// ---------------------------------------------------------------------
// Palace: a trophy throne room (no game effect); earned at milestones or bought
// ---------------------------------------------------------------------

const CROWN_SVG = '<svg viewBox="0 0 8 8" aria-hidden="true"><path d="M0 2h1v4H0zM7 2h1v4H7zM3 1h2v2H3zM1 4h1v2H1zM6 4h1v2H6zM2 5h4v1H2zM1 6h6v2H1z"/></svg>';
let palaceSig = "";

/** A sample of each style for the picker: a modest, mixed-tier throne room. */
const STYLE_SAMPLE = { walls: 3, floor: 2, throne: 3, pillars: 2, windows: 3, treasures: 2 };
let pickerShown = false;

function styleOptions(onPick) {
  return Object.entries(PALACE_STYLES).map(([style, info]) => {
    const btn = el("button", "btn style-option");
    btn.type = "button";
    btn.innerHTML = palaceArt({ style, ...STYLE_SAMPLE });
    btn.append(el("span", "hd", info.label.toUpperCase()));
    btn.addEventListener("click", () => onPick(style, btn));
    return btn;
  });
}

async function choosePalaceStyle(style, btn) {
  await busy([btn], async () => {
    try {
      await api("POST", `/players/${state.playerId}/palace/style`, { style });
      $("stylePicker").hidden = true;
      toast(`Your ${PALACE_STYLES[style].label.toLowerCase()} palace awaits.`);
      palaceSig = "";
      gamePoller.now();
    } catch (e) { toastError(e); }
  });
}

/** Once per session, as soon as a ruling player has no palace style yet. */
function maybeShowStylePicker(me) {
  if (pickerShown || !me.palace || me.palace.style || me.player.eliminated) return;
  pickerShown = true;
  $("pickerOptions").replaceChildren(...styleOptions(choosePalaceStyle));
  $("stylePicker").hidden = false;
}

function renderPalace(me) {
  const palace = me.palace;
  if (!palace) return;
  maybeShowStylePicker(me);
  const choosing = !palace.style;
  if ($("palaceChoose").hidden !== !choosing) {
    $("palaceChoose").hidden = !choosing;
    $("palaceScene").hidden = choosing;
    if (choosing) $("palaceChoose").replaceChildren(...styleOptions(choosePalaceStyle));
  }
  $("palaceTitle").textContent = `PALACE · WORTH ${fmtCash(palace.value ?? 0)}`;
  const tokens = palace.tokens ?? 0;
  const cash = me.player.cash;
  const names = palaceTierNames(palace);
  const sig = JSON.stringify([palace, PALACE_PARTS.map(([key]) => cash >= nextPalaceCost(palace, key))]);
  if (sig === palaceSig) return;
  palaceSig = sig;

  $("palaceScene").innerHTML = palaceArt(palace);
  $("palaceHonour").hidden = tokens === 0;
  $("palaceHonour").textContent = `Your people honour you: ${tokens} improvement${tokens === 1 ? "" : "s"} to choose.`;
  if (tokens > 0) $("palaceImprove").open = true;

  $("palaceParts").replaceChildren(...PALACE_PARTS.map(([key, label]) => {
    const tier = palace[key] ?? 0;
    const row = el("div", "palace-part");
    const what = el("span", "what");
    what.append(el("span", "hd", label),
      el("span", "dim", tier >= 4 ? `${names[4]}: as grand as it gets` : `${names[tier]} → ${names[tier + 1]}`));
    row.append(what);
    if (tier < 4) {
      const buttons = el("span", "buttons");
      if (tokens > 0) buttons.append(palaceButton(key, "TOKEN", "USE HONOUR", "pri"));
      const cost = nextPalaceCost(palace, key);
      const buy = palaceButton(key, "CASH", `BUY ${fmtCash(cost)}`, "");
      buy.disabled = cash < cost;
      buttons.append(buy);
      row.append(buttons);
    }
    return row;
  }));
}

function nextPalaceCost(palace, key) {
  const tier = palace[key] ?? 0;
  return tier >= 4 ? Infinity : (palace.tierCosts?.[tier] ?? Infinity);
}

function palaceButton(part, payWith, text, cls) {
  const btn = el("button", `btn ${cls}`.trim(), text);
  btn.type = "button";
  btn.addEventListener("click", () => busy([btn], async () => {
    try {
      const palace = await api("POST", `/players/${state.playerId}/palace/upgrade`, { part: part.toUpperCase(), payWith });
      const tier = palace[part];
      toast(`${titleCase(part)}: now ${palaceTierNames(palace)[tier].toLowerCase()}.`);
      gamePoller.now();
    } catch (e) { toastError(e); }
  }));
  return btn;
}

/** Change Nation name: the form on the Nation tab. */
function initRename() {
  $("renameForm").addEventListener("submit", (e) => {
    e.preventDefault();
    const nickname = $("renameInput").value.trim();
    if (!nickname) return;
    if (!confirm(`Rename your nation to "${nickname}"? It costs 10 popularity, and for 15 minutes popularity losses hurt 15% more.`)) return;
    busy([$("renameBtn")], async () => {
      try {
        const player = await api("PUT", `/players/${state.playerId}/nickname`, { nickname });
        $("renameInput").value = "";
        toast(`Your nation is now called ${player.nickname}.`);
        gamePoller.now();
      } catch (err) { toastError(err); }
    });
  });
}

function renderRename(p) {
  const until = p.nicknameStrainUntil ? Date.parse(p.nicknameStrainUntil) : 0;
  const left = until - (Date.now() + (state.clockSkew || 0));
  $("renameStrain").hidden = left <= 0;
  if (left > 0) $("renameStrain").textContent = `Your people are still getting used to the new name: losses hurt 15% more for ${fmtClock(left)}.`;
  if (document.activeElement !== $("renameInput")) $("renameInput").placeholder = p.nickname || "e.g. The Kingdom of Hygge";
}

function renderNation(me) {
  const p = me.player;
  renderRename(p);
  const nation = displayNation(p);
  $("screenTitle").textContent = `XMAS-GAME · ${nation}`;
  $("flag").dataset.nation = p.nation || "";
  $("flag").title = nation;
  $("nationName").textContent = nation;
  $("tickLabel").textContent = `TICK ${game.info?.currentTick ?? 0}`;

  // Treasury, with how much it moved since the last poll.
  $("cash").textContent = fmtCash(p.cash);   // no flash: it moves every tick; the delta says enough
  if (game.lastCash !== null && p.cash !== game.lastCash) {
    const diff = p.cash - game.lastCash;
    $("cashDelta").textContent = `${diff > 0 ? "+" : "−"}${fmtCash(Math.abs(diff))}`;
    $("cashDelta").classList.toggle("neg", diff < 0);
  }
  game.lastCash = p.cash;

  // Popularity
  const pop = p.popularity;
  // Gains stop at the cap: 100%, more with Imperial Cult. The bar runs from 0 to the cap.
  const cap = Math.max(100, p.popularityCap ?? 100);
  const onBar = (v) => `${Math.max(0, Math.min(100, (v / cap) * 100))}%`;
  $("popValue").textContent = `${pop}%`;
  $("popFill").style.width = onBar(pop);
  $("popFill").className = `popfill ${popLevel(pop)}`;
  $("popBar").setAttribute("aria-valuenow", pop);
  $("popBar").setAttribute("aria-valuemax", cap);
  // Where the people settle: 50, raised by monuments. Unrest above it, monuments pull you up below it.
  const rest = me.economy?.popularityRestPoint;
  $("popRest").textContent = (rest != null ? `· RESTS AT ${rest}%` : "") + (cap > 100 ? ` · MAX ${cap}%` : "");
  $("popRestMark").hidden = rest == null;
  if (rest != null) $("popRestMark").style.left = onBar(rest);
  // The same two numbers in the top bar, which stays put while the page scrolls.
  $("barCash").textContent = fmtShortCash(p.cash);
  $("barCash").title = fmtCash(p.cash);
  $("barPop").textContent = `${pop}%`;
  $("barPop").className = `tag ${popLevel(pop)}`;

  // Stat windows
  if (!$("nationSections").children.length) buildNationSections();
  if (me.economy?.landCapacity != null) {
    $("title-economy").textContent = `ECONOMY · LAND ${me.economy.landInUse}/${me.economy.landCapacity}`;
  }
  if (me.military?.upkeepPerTick != null) {
    $("title-military").textContent = `MILITARY · UPKEEP ${fmtCash(me.military.upkeepPerTick)}/TICK`;
  }
  const dgMax = state.actions.find((a) => a.actionType === "HIRE_DOUBLEGANGER")?.maxTotal;
  for (const section of SECTIONS) {
    const values = me[section.key] || {};
    for (const [field] of section.fields) {
      let text = String(values[field] ?? "–");
      if (field === "doublegangers" && dgMax) text += `/${dgMax}`;
      if (field === "fed") text = fedText(values);
      if (field === "upkeepPerTick") text = `${fmtShortCash(values[field] ?? 0)}/tick`;
      if (field === "espionageSatellites" && me.satelliteSlots) {
        text = `${values[field]} · ${(me.satelliteWatch || []).length}/${me.satelliteSlots} watched`;
      }
      setValue($(`stat-${section.key}-${field}`), text);
    }
  }

  renderPalace(me);

  // Research
  const done = me.research || [];
  const techs = state.actions.filter((a) => a.category === "RESEARCH");
  const levels = done.reduce((n, r) => n + techLevel(me, r), 0);
  const total = techs.reduce((n, a) => n + (a.maxLevel || 1), 0);
  const labs = me.economy?.researchLabs || 1;
  const busy = pending.filter((p) => p.actionType.startsWith("RESEARCH_")).length;
  $("researchTitle").textContent = `${total ? `RESEARCH ${levels}/${total}` : `RESEARCH ${levels}`} · LABS ${busy}/${labs}`;
  const chips = done.length
    ? done.map((r) => el("span", "chip", techLabel(r, techLevel(me, r))))
    : [el("span", "dim", "Nothing researched yet.")];
  $("researchList").replaceChildren(...chips);
}

function renderBanners(info, p, adminView) {
  const banners = [];
  if (info.status === "ENDED") banners.push(["info", "THE GAME IS OVER: SOMEONE REACHED MARS. TAP FOR THE RESULTS."]);
  if (info.status === "PAUSED") banners.push(["info", "GAME PAUSED BY THE GAME MASTER"]);
  if (!adminView && p.eliminated) {
    banners.push(["bad", "YOUR GOVERNMENT HAS FALLEN. YOU CAN NO LONGER ACT."]);
  } else if (!adminView && p.frozenUntilTick > info.currentTick) {
    const left = p.frozenUntilTick - info.currentTick;
    banners.push(["warn", `ELECTION: ONLY MILITARY ACTIONS FOR ${left} ${left === 1 ? "TICK" : "TICKS"}`]);
  }
  if (!adminView && !p.eliminated && p.popularity <= TOPPLE_WARNING_AT) {
    banners.push(["bad", `POPULARITY ${p.popularity}%: AT 0% YOUR PEOPLE TOPPLE YOU`]);
  }
  if (!adminView && !p.eliminated) banners.push(...unBanners());
  if (info.status !== "ENDED") banners.push(...eventBanners());
  $("banners").replaceChildren(...banners.map(([kind, text]) => {
    const b = el("div", `banner ${kind}`, text);
    b.setAttribute("role", "status");
    if (info.status === "ENDED" && kind === "info" && text.startsWith("THE GAME IS OVER")) {
      b.style.cursor = "pointer";
      b.addEventListener("click", () => openFinale("board"));
    }
    return b;
  }));
}

// ---------- Under attack: the incoming warning and the impact card ----------

const ALARM_KEY = "xmas.alarm";
const alarmOn = () => { try { return localStorage.getItem(ALARM_KEY) !== "off"; } catch { return true; } };
const calm = () => matchMedia("(prefers-reduced-motion: reduce)").matches;
const alarm = { list: [], at: 0, paused: false, heard: new Set(), ticker: null };
const impacts = [];

let alarmAudio = null;
/** Browsers only play sound after a tap: open the audio on the first one. */
function unlockAlarmAudio() {
  try {
    alarmAudio = alarmAudio || new (window.AudioContext || window.webkitAudioContext)();
    if (alarmAudio.state === "suspended") alarmAudio.resume();
  } catch { /* no audio */ }
}
document.addEventListener("pointerdown", unlockAlarmAudio);

/** Plays an alarm built from oscillators (and noise), unless the player muted alarms. */
function alarmSound(kind) {
  if (!alarmOn() || !alarmAudio || alarmAudio.state !== "running") return;
  try {
    const ctx = alarmAudio, t = ctx.currentTime, out = ctx.destination;
    const voice = (type, gain, start, end) => {
      const o = ctx.createOscillator(), g = ctx.createGain();
      o.type = type;
      g.gain.setValueAtTime(gain, start);
      g.gain.exponentialRampToValueAtTime(0.0001, end);
      o.connect(g).connect(out);
      o.start(start);
      o.stop(end);
      return o;
    };
    if (kind === "siren") {          // an air-raid wail, up and down twice
      const o = voice("sawtooth", 0.05, t, t + 2.6);
      o.frequency.setValueAtTime(420, t);
      [0, 1].forEach((i) => {
        o.frequency.linearRampToValueAtTime(1050, t + i * 1.3 + 0.65);
        o.frequency.linearRampToValueAtTime(420, t + i * 1.3 + 1.3);
      });
    } else if (kind === "boom") {    // a low thump under a burst of rumble
      const o = voice("sine", 0.5, t, t + 1.4);
      o.frequency.setValueAtTime(110, t);
      o.frequency.exponentialRampToValueAtTime(30, t + 1.2);
      const len = ctx.sampleRate * 1.5, buf = ctx.createBuffer(1, len, ctx.sampleRate), d = buf.getChannelData(0);
      for (let i = 0; i < len; i++) d[i] = (Math.random() * 2 - 1) * (1 - i / len) ** 2;
      const n = ctx.createBufferSource(), f = ctx.createBiquadFilter(), g = ctx.createGain();
      n.buffer = buf;
      f.type = "lowpass";
      f.frequency.value = 500;
      g.gain.value = 0.4;
      n.connect(f).connect(g).connect(out);
      n.start(t);
    } else if (kind === "chime") {   // a bright, spacey arpeggio: someone's rocket grew
      [392, 523, 659, 784, 1047].forEach((freq, i) => {
        const o = voice("sine", 0.08, t + i * 0.11, t + i * 0.11 + (i === 4 ? 1.2 : 0.4));
        o.frequency.value = freq;
      });
    } else if (kind === "fanfare") { // a short rising call: you held
      [523, 659, 784, 1047].forEach((freq, i) => {
        const o = voice("square", 0.06, t + i * 0.14, t + i * 0.14 + (i === 3 ? 0.5 : 0.13));
        o.frequency.value = freq;
      });
    }
  } catch { /* no audio */ }
}

const buzz = (pattern) => { try { if (navigator.vibrate) navigator.vibrate(pattern); } catch { /* ignore */ } };

/** The announced attacks marching on you, from your own state: a siren for each new one, then a live countdown. */
function receiveIncoming(list, paused) {
  alarm.list = list || [];
  alarm.at = Date.now();
  alarm.paused = paused;
  const fresh = alarm.list.filter((a) => !alarm.heard.has(a.id));
  for (const a of fresh) alarm.heard.add(a.id);
  if (fresh.length) {
    alarmSound("siren");
    buzz([400, 150, 400, 150, 800]);
  }
  if (alarm.list.length && !alarm.ticker) alarm.ticker = setInterval(renderIncoming, 1000);
  renderIncoming();
}

function renderIncoming() {
  const box = $("incoming");
  const elapsed = alarm.paused ? 0 : Date.now() - alarm.at;
  const live = alarm.list.map((a) => ({ ...a, left: Math.max(0, a.landsInMillis - elapsed) }));
  document.body.classList.toggle("under-attack", live.length > 0);
  if (!live.length) {
    box.hidden = true;
    box.replaceChildren();
    clearInterval(alarm.ticker);
    alarm.ticker = null;
    return;
  }
  box.hidden = false;
  const rows = live.map((a) => {
    const s = Math.ceil(a.left / 1000);
    const when = s > 0 ? `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}` : "ARRIVING";
    const row = el("div", "incoming-row");
    row.append(el("span", "incoming-sign", "⚠"),
      el("span", "grow", a.actionType === "LAUNCH_ASAT"
        ? `${nationOf(a.actorPlayerId)}'S ANTI-SATELLITE MISSILE IS HEADING FOR YOUR SATELLITES`
        : isStrike(a.actionType)
          ? `${nationOf(a.actorPlayerId)} LAUNCHED ${a.quantity || 1} ${a.actionType === "THERMONUCLEAR_STRIKE" ? "FUSION " : ""}`
            + `WARHEAD${(a.quantity || 1) === 1 ? "" : "S"} AT YOU`
          : `${nationOf(a.actorPlayerId)}'S ARMY${a.quantity && a.quantity < 100 ? ` (${a.quantity}%)` : ""} IS MARCHING ON YOU`),
      el("span", "incoming-clock", alarm.paused ? `${when} PAUSED` : when));
    return row;
  });
  const mute = el("button", "incoming-mute", alarmOn() ? "SOUND ON" : "MUTED");
  mute.type = "button";
  mute.addEventListener("click", () => {
    try { localStorage.setItem(ALARM_KEY, alarmOn() ? "off" : "on"); } catch { /* ignore */ }
    renderIncoming();
  });
  const foot = el("div", "incoming-foot");
  const nukes = live.some((a) => isStrike(a.actionType));
  foot.append(el("span", "grow", nukes
    ? "ICBM/nuke defence batteries and bunkers built before impact still count."
    : "Build up your army and defensive drones before it lands."), mute);
  box.replaceChildren(...rows, foot);
}

/** What a news event about you earns a full-screen card for: battles you lost or held, and nukes. */
function impactOf(ev) {
  const h = tidy(ev.headline);
  const who = nationOf(ev.actorPlayerId);
  const rest = h.replace(/^(.+?[.!?])(\s|$)/s, "").trim();
  if (ev.type === "ATTACK" && / and broke through/.test(h)) {
    return { kind: "defeat", title: "YOUR LINES HAVE BROKEN", sub: `${who} attacked and won.`, body: rest, sound: "boom", shake: "hard" };
  }
  if (ev.type === "ATTACK" && / but was repelled/.test(h)) {
    return { kind: "held", title: "YOU HELD THE LINE", sub: `${who} attacked and was thrown back.`, body: rest, sound: "fanfare", shake: "soft" };
  }
  const nuke = h.match(/warhead\(s\).*?(\d+) intercepted, (\d+) struck home/);
  if (nuke) {
    const struck = Number(nuke[2]);
    return struck > 0
      ? { kind: "nuke", title: "NUCLEAR STRIKE", sub: `${who} nuked you: ${struck} warhead${struck === 1 ? "" : "s"} struck home.`, body: rest, sound: "boom", shake: "hard" }
      : { kind: "held", title: "ALL WARHEADS INTERCEPTED", sub: `${who} launched at you, and your nuke defence stopped every one.`, body: rest, sound: "fanfare", shake: "soft" };
  }
  return null;
}

/**
 * A Space Race milestone (a big Mars part, built by someone): a blue full-screen card for every player. The news never
 * says who; the builder knows it was them from their own "Your engineers completed..." line in the same batch.
 */
function spaceRaceOf(ev, batch) {
  const m = tidy(ev.headline).match(/^SPACE RACE:\s*A nation has completed the (.+?) of its Mars ship\.\s*(.*)$/s);
  if (!m) return null;
  const part = m[1];
  const mine = batch.some((own) => own.actorPlayerId === state.playerId
    && tidy(own.headline).includes(`completed the ${part} for the Mars mission`));
  return {
    kind: "space",
    title: mine ? "MARS PROGRAM MILESTONE" : "SPACE RACE",
    sub: mine ? `Your ${part} is complete. The world knows a nation got this far, but not which.`
      : `A nation has completed the ${part} of its Mars ship. Who? Nobody is saying.`,
    body: m[2],
    sound: "chime",
    shake: "none",
  };
}

function showImpact(hit) {
  impacts.push(hit);
  if (impacts.length === 1) playImpact();
}

function playImpact() {
  const hit = impacts[0];
  const box = $("impact");
  if (!hit) {
    box.hidden = true;
    return;
  }
  box.className = `impact ${hit.kind}`;
  const card = el("div", "impact-card");
  card.append(el("div", "impact-title", hit.title), el("div", "impact-sub", hit.sub));
  // The report beneath: one line per sentence (what was destroyed, who died, what it cost at home).
  if (hit.body) {
    for (const line of hit.body.split(/(?<=[.!?])\s+/).filter(Boolean)) card.append(el("div", "impact-body", line));
  }
  card.append(el("div", "impact-tap", impacts.length > 1 ? `TAP FOR THE NEXT (${impacts.length - 1} MORE)` : "TAP TO CONTINUE"));
  box.replaceChildren(card);
  box.hidden = false;
  alarmSound(hit.sound);
  buzz(hit.shake === "hard" ? [900, 200, 600] : [120, 80, 120]);
  if (!calm() && hit.shake !== "none") {
    const screen = $("game");
    screen.classList.remove("shake-hard", "shake-soft");
    void screen.offsetWidth;   // restart the shake
    screen.classList.add(`shake-${hit.shake}`);
  }
}

$("impact").addEventListener("click", () => {
  impacts.shift();
  playImpact();
});

// ---------- Admin console ----------

function renderAdmin(info, roster) {
  const paused = info.status === "PAUSED";
  $("gmStatus").textContent = info.status;
  $("gmStatus").className = `tag ${paused ? "warn" : info.status === "RUNNING" ? "good" : ""}`;
  $("gmTick").textContent = String(info.currentTick);
  $("pauseBtn").hidden = paused;
  $("resumeBtn").hidden = !paused;

  renderDash(info, roster);
  renderEventConsole(info, roster);
}

// ---------- GM overview: every nation in full, all news, alerts, wars and standings ----------

const SPACE_TOTAL = 11;              // ten spaceship parts and the launch
const TREND_MS = 5 * 60 * 1000;      // rank and popularity arrows compare with five minutes ago
const RATE_MS = 60 * 1000;           // net cash per minute, over the last minute
const ALERT_MAX = 40;
const GM_NEWS_LIMIT = 80;
const SOUND_KEY = "xmas.gm.sound";
const GM_FILTERS = [
  ["all", "ALL", () => true],
  ["war", "WAR", (ev) => ev.type === "ATTACK" || /nuclear|warhead/i.test(ev.headline)],
  ["spy", "SPY", (ev) => ev.type === "ESPIONAGE"],
  ["diplo", "DIPLO", (ev) => ev.type === "DIPLOMACY" || ev.type === "UN"],
  ["world", "WORLD", (ev) => ev.type === "WORLD"],
  ["secret", "SECRET", (ev) => ev.visibility !== "PUBLIC"],
];
const VISIBILITY_TAGS = { INVOLVED_ONLY: "SECRET", ACTOR_ONLY: "PRIVATE", HIDDEN: "HIDDEN" };

const dash = {
  states: new Map(),     // playerId → full PlayerStateResponse
  history: [],           // [{ at, rows: { id: { cash, palace, pop } }, ranks: { id: rank } }], ~5 min
  alerts: [],            // [{ key, kind, tag, text, tick, at }]
  alertKeys: new Set(),
  prev: new Map(),       // playerId → numbers from the last poll, to spot changes
  news: [],
  open: new Set(),       // nations expanded in the table
  filter: "all",
  primed: false,         // first poll done: changes after it are news to the GM
  sigs: {},
  activity: null,        // GameActivity: every action the nations started
  activityAt: 0,
  prioOpen: new Set(),   // nations whose timeline is open in PRIORITIES
};

function resetDash() {
  Object.assign(dash, { states: new Map(), history: [], alerts: [], alertKeys: new Set(), prev: new Map(),
    news: [], primed: false, sigs: {}, activity: null, activityAt: 0 });
  for (const id of ["gmTable", "gmDiplo", "gmBoard", "gmAlerts", "gmNews", "gmNewsFilters", "gmPriorities",
    "gmMatrix", "gmRoster", "gmLegend"]) $(id).replaceChildren();
  selectGmView(gmView());
}

async function pollDash(roster) {
  const nations = roster.filter((p) => !p.admin);
  const [states, feed, unOverview] = await Promise.all([
    Promise.all(nations.map((p) => api("GET", `/players/${p.id}`).catch(() => null))),
    api("GET", `/games/${state.gameId}/news?limit=${GM_NEWS_LIMIT}`).catch(() => null),
    api("GET", `/games/${state.gameId}/un`).catch(() => null),
    pollActivity(),
  ]);
  for (const st of states) if (st) dash.states.set(st.player.id, st);
  world.roster = roster;                       // so UN titles can name nations
  if (feed) dash.news = feed;
  if (unOverview) un.overview = unOverview;
  noteHistory();
  detectAlerts(feed || []);
}

const dashNation = (id) => formatNation(dash.states.get(id)?.player.nation
  || world.roster.find((p) => p.id === id)?.nation) || "A NATION";
const marsParts = (st) => (st.spaceProgram || []).length;
const warheads = (st) => (st.specialWeapons?.nukes ?? 0) + (st.specialWeapons?.fusionNukes ?? 0);
const enemiesOf = (st) => (st.relations || []).filter((r) => r.status === "WAR").map((r) => r.otherPlayerId);

/** Score first (the leaderboard's order), then cash: the order the table and the arrows use. */
function rankOf(rows) {
  const ids = Object.keys(rows).sort((a, b) => rows[b].score - rows[a].score || rows[b].cash - rows[a].cash);
  return Object.fromEntries(ids.map((id, i) => [id, i + 1]));
}

function noteHistory() {
  const rows = {};
  for (const [id, st] of dash.states) {
    if (!st.player.eliminated) {
      const score = world.roster.find((p) => p.id === id)?.score ?? 0;
      rows[id] = { cash: st.player.cash, score, pop: st.player.popularity };
    }
  }
  const now = Date.now();
  dash.history.push({ at: now, rows, ranks: rankOf(rows) });
  while (dash.history.length > 2 && now - dash.history[1].at >= TREND_MS) dash.history.shift();
}

/** The newest snapshot at least `ms` old (or the oldest there is). */
function snapshotAgo(ms) {
  const cutoff = Date.now() - ms;
  let pick = dash.history[0];
  for (const h of dash.history) { if (h.at <= cutoff) pick = h; else break; }
  return pick;
}

function netPerMinute(id) {
  const then = snapshotAgo(RATE_MS);
  const now = dash.history[dash.history.length - 1];
  if (!then || !now || now.at - then.at < 20000 || !then.rows[id] || !now.rows[id]) return null;
  return (now.rows[id].cash - then.rows[id].cash) / ((now.at - then.at) / 60000);
}

// ----- Alerts -----

function newsAlert(ev) {
  const h = tidy(ev.headline);
  const first = (h.match(/^(.+?[.!?])(\s|$)/s) || [, h])[1];
  if (ev.type === "WORLD") return /^WORLD EVENT:/.test(h) ? ["warn", "WORLD", first.replace(/^WORLD EVENT:\s*/, "")] : null;
  const mars = h.match(/completed the (.+?) for the Mars mission/);
  if (mars) {
    const st = dash.states.get(ev.actorPlayerId);
    return ["accent", "MARS", `${dashNation(ev.actorPlayerId)} built the ${mars[1].toLowerCase()}${st ? ` · ${marsParts(st)}/${SPACE_TOTAL}` : ""}`];
  }
  if (/colony ship to Mars/.test(h)) return ["bad", "MARS", first];
  if (/warhead|nuclear strike/i.test(h)) return ["bad", "NUKE", first];
  if (/has fallen|toppled/i.test(h)) return ["bad", "FALL", first];
  if (/declared war on/.test(h)) return ["warn", "WAR", first];
  if (/vetoes/.test(h)) return ["accent", "UN", first];
  return null;
}

function pushAlert(key, kind, tag, text, tick) {
  if (dash.alertKeys.has(key)) return false;
  dash.alertKeys.add(key);
  dash.alerts.push({ key, kind, tag, text, tick: tick ?? game.info?.currentTick ?? 0, at: dash.primed ? Date.now() : 0 });
  return dash.primed;
}

function detectAlerts(feed) {
  let fresh = [];
  for (const ev of feed) {
    const a = newsAlert(ev);
    if (a && pushAlert(`n:${ev.id}`, ...a, eventTick(ev))) fresh.push(a[0]);
  }
  const tick = game.info?.currentTick ?? 0;
  for (const [id, st] of dash.states) {
    const now = { nukes: st.specialWeapons?.nukes ?? 0, fusion: st.specialWeapons?.fusionNukes ?? 0,
      pop: st.player.popularity, out: st.player.eliminated };
    const before = dash.prev.get(id);
    if (before && !now.out) {
      const n = dashNation(id);
      const add = (key, kind, tag, text) => { if (pushAlert(`${key}:${id}:${tick}`, kind, tag, text, tick)) fresh.push(kind); };
      if (now.nukes > before.nukes) add("nk", "bad", "NUKE", `${n} built a fission warhead: ${now.nukes} in store`);
      if (now.fusion > before.fusion) add("fu", "bad", "NUKE", `${n} built a fusion warhead: ${now.fusion} in store`);
      if (now.pop < VULNERABLE_BELOW && before.pop >= VULNERABLE_BELOW) add("pop", "warn", "POP", `${n}'s popularity fell to ${now.pop}%: open to a coup`);
      if (now.pop <= TOPPLE_WARNING_AT && before.pop > TOPPLE_WARNING_AT) add("top", "bad", "POP", `${n} is at ${now.pop}%: about to be toppled`);
    }
    dash.prev.set(id, now);
  }
  dash.alerts.sort((a, b) => b.tick - a.tick || b.at - a.at);
  for (const old of dash.alerts.splice(ALERT_MAX)) dash.alertKeys.delete(old.key);
  dash.primed = true;
  if (fresh.length) {
    const win = document.querySelector(".gm-alerts");
    win.classList.remove("ping");
    void win.offsetWidth;           // restart the flash
    win.classList.add("ping");
    if (fresh.includes("bad")) beep();
  }
}

let audioCtx = null;
const soundOn = () => { try { return localStorage.getItem(SOUND_KEY) === "on"; } catch { return false; } };
/** A short two-tone alarm (only when the GM turned sound on; the tap unlocks audio on iPad). */
function beep() {
  if (!soundOn()) return;
  try {
    audioCtx = audioCtx || new (window.AudioContext || window.webkitAudioContext)();
    const t = audioCtx.currentTime;
    [880, 660, 880].forEach((f, i) => {
      const o = audioCtx.createOscillator();
      const g = audioCtx.createGain();
      o.type = "square";
      o.frequency.value = f;
      g.gain.setValueAtTime(0.08, t + i * 0.15);
      g.gain.setValueAtTime(0, t + i * 0.15 + 0.12);
      o.connect(g).connect(audioCtx.destination);
      o.start(t + i * 0.15);
      o.stop(t + i * 0.15 + 0.13);
    });
  } catch { /* no audio */ }
}

// ----- Activity: what each nation does and prioritises (OVERVIEW), and what it is up to (CONTROL) -----

const GM_VIEW_KEY = "xmas.gm.view";
const ACTIVITY_EVERY_MS = 8000;      // the action history changes slower than the clock
const RECENT_MS = 10 * 60 * 1000;    // the big priority bar: the last 10 minutes
const FREE_MOVE = 5000;              // moves that cost nothing still count for something
/** [key, label, profile when it dominates, which actions belong to it]. */
const PRIORITY_GROUPS = [
  ["economy", "ECONOMY", "BUILDER", (def) => def.category === "ECONOMY"],
  ["military", "MILITARY", "WARLORD", (def) => ["ARMY", "SPECIAL_WEAPONS"].includes(def.category)
    || ["ATTACK", "SPECIAL_WEAPON_ATTACK", "THERMONUCLEAR_STRIKE", "DECLARE_WAR"].includes(def.actionType)],
  ["spy", "SPYING", "SPYMASTER", (def) => def.category === "ESPIONAGE"],
  ["research", "RESEARCH", "SCIENTIST", (def) => def.category === "RESEARCH"],
  ["safety", "PROTECTION", "BUNKERED", (def) => def.category === "PERSONAL_PROTECTION"],
  ["diplo", "DIPLOMACY", "DIPLOMAT", (def) => def.category === "DIPLOMACY"],
  ["space", "SPACE", "ROCKETEER", (def) => def.category === "SPACE"],
];
const HOSTILE = new Set(["DECLARE_WAR", "ATTACK", "SPECIAL_WEAPON_ATTACK", "THERMONUCLEAR_STRIKE"]);
const FRIENDLY = new Set(["SEND_MONEY", "TRANSFER_TECHNOLOGY", "PRAISE_LEADER", "DECLARE_PEACE"]);

const actionDef = (type) => state.actions.find((a) => a.actionType === type);
const groupOf = (type) => {
  const def = actionDef(type);
  return def ? (PRIORITY_GROUPS.find((g) => g[3](def)) || PRIORITY_GROUPS[5])[0] : "diplo";
};
const isHostile = (a) => HOSTILE.has(a.actionType) || (!!a.targetPlayerId && actionDef(a.actionType)?.category === "ESPIONAGE");
const isFriendly = (a) => FRIENDLY.has(a.actionType);

/** Money behind a move: its cost (times the quantity where it has one), or what was sent. */
function actionWeight(a) {
  const def = actionDef(a.actionType);
  if (!def) return FREE_MOVE;
  if (a.actionType === "SEND_MONEY") return Math.max(a.quantity, FREE_MOVE);
  return Math.max((def.costCash || 0) * (pricedPerUnit(def) ? a.quantity : 1), FREE_MOVE);
}

function gmView() { try { return localStorage.getItem(GM_VIEW_KEY) || "control"; } catch { return "control"; } }
function selectGmView(view) {
  $("adminPanel").dataset.view = view;
  for (const b of document.querySelectorAll("[data-gm-view]")) {
    if (b.dataset.gmView === view) b.setAttribute("aria-current", "page"); else b.removeAttribute("aria-current");
  }
  try { localStorage.setItem(GM_VIEW_KEY, view); } catch { /* ignore */ }
  dash.sigs = {};                    // redraw what just came into view
  window.scrollTo(0, 0);
}

async function pollActivity() {
  if (dash.activityAt && Date.now() - dash.activityAt < ACTIVITY_EVERY_MS) return;
  try {
    dash.activity = await api("GET", `/games/${state.gameId}/activity?limit=600`);
    dash.activityAt = Date.now();
  } catch { /* keep the last one */ }
}

const liveActions = () => (dash.activity?.actions || []).filter((a) => a.status !== "CANCELLED");
/** The server's clock, moved on by the time since the history arrived (actions are stamped with it). */
const activityNow = () => (dash.activity ? Date.parse(dash.activity.serverTime) + (Date.now() - dash.activityAt) : Date.now());

/** Spending per priority group for one nation, over actions started after `since` (game time). */
function prioritiesOf(id, since = -Infinity) {
  const sums = Object.fromEntries(PRIORITY_GROUPS.map(([k]) => [k, 0]));
  let total = 0;
  for (const a of liveActions()) {
    if (a.actorPlayerId !== id || Date.parse(a.startedAt) < since) continue;
    const w = actionWeight(a);
    sums[groupOf(a.actionType)] += w;
    total += w;
  }
  return { sums, total };
}

function profileOf({ sums, total }) {
  if (!total) return ["IDLE", ""];
  const [key, share] = Object.entries(sums).sort((a, b) => b[1] - a[1])[0];
  if (share / total < 0.4) return ["BALANCED", ""];
  return [PRIORITY_GROUPS.find((g) => g[0] === key)[2], key];
}

function prioBar({ sums, total }, cls) {
  const bar = el("div", `gm-prio-bar ${cls}`);
  if (!total) { bar.append(el("span", "seg empty")); return bar; }
  for (const [key, label] of PRIORITY_GROUPS) {
    if (!sums[key]) continue;
    const seg = el("span", `seg seg-${key}`);
    seg.style.width = `${(sums[key] / total) * 100}%`;
    seg.title = `${label} ${Math.round((sums[key] / total) * 100)}%`;
    bar.append(seg);
  }
  return bar;
}

/** "BUILD FACTORY x2 → IRAN" */
function moveText(a) {
  const qty = COVERT.has(a.actionType) ? ` (${a.quantity} sp${a.quantity === 1 ? "y" : "ies"})`
    : a.actionType === "ATTACK" ? ` (${a.quantity}% of army)`
    : a.quantity > 1 && a.actionType !== "SEND_MONEY" ? ` x${a.quantity}` : "";
  const sent = a.actionType === "SEND_MONEY" ? ` ${fmtShortCash(a.quantity)}` : "";
  const target = a.targetPlayerId ? ` → ${dashNation(a.targetPlayerId)}` : "";
  const tech = a.researchType ? ` ${researchName(a.researchType)}` : "";
  const flag = a.falseFlag ? " (false flag)" : "";
  return `${actionLabel(a.actionType)}${tech}${sent}${qty}${target}${flag}`;
}
const movesUnderWay = (id) => liveActions().filter((a) => a.actorPlayerId === id && a.status === "PENDING")
  .sort((a, b) => Date.parse(a.completesAt) - Date.parse(b.completesAt));
const leftText = (a) => fmtClock(Math.max(0, Date.parse(a.completesAt) - activityNow()));

function renderGmLegend() {
  $("gmLegend").replaceChildren(...PRIORITY_GROUPS.map(([key, label]) => {
    const item = el("span", "gm-legend-item");
    item.append(el("span", `swatch seg-${key}`), label);
    return item;
  }));
}

function renderGmPriorities(nations) {
  const now = activityNow();
  const rows = nations.filter((p) => !p.eliminated).map((p) => {
    const id = p.id;
    const recent = prioritiesOf(id, now - RECENT_MS);
    const whole = prioritiesOf(id);
    const [profile, key] = profileOf(recent.total ? recent : whole);
    const open = dash.prioOpen.has(id);
    const row = el("div", `gm-prio${open ? " open" : ""}`);
    const head = el("button", "gm-prio-head");
    head.type = "button";
    head.setAttribute("aria-expanded", String(open));
    head.addEventListener("click", () => {
      if (dash.prioOpen.has(id)) dash.prioOpen.delete(id); else dash.prioOpen.add(id);
      renderGmPriorities(nations);
    });
    const name = el("span", "gm-nation", displayNation(p));
    const tag = el("span", `tag gm-profile ${key ? `seg-${key}` : ""}`, profile);
    const pend = movesUnderWay(id);
    const doing = el("span", "gm-doing", pend.length ? `${moveText(pend[0])} · ${leftText(pend[0])}${pend.length > 1 ? ` +${pend.length - 1}` : ""}` : "");
    const top = el("div", "gm-prio-top");
    top.append(name, tag, doing);
    head.append(top, prioBar(recent, "recent"), prioBar(whole, "whole"));
    row.append(head);
    if (open) row.append(timeline(id));
    return row;
  });
  $("gmPriorities").replaceChildren(...(rows.length ? rows : [el("p", "dim gm-empty", "No nation has moved yet.")]));
}

/** A nation's latest moves, newest first. */
function timeline(id) {
  const list = el("ol", "gm-timeline");
  const now = activityNow();
  const moves = liveActions().filter((a) => a.actorPlayerId === id).slice(0, 20);
  for (const a of moves) {
    const li = el("li", `seg-line-${groupOf(a.actionType)}`);
    const mins = Math.max(0, Math.floor((now - Date.parse(a.startedAt)) / 60000));
    const when = a.status === "PENDING" ? `DUE IN ${leftText(a)}` : mins ? `${mins} MIN AGO` : "JUST NOW";
    li.append(el("span", "when", when), el("span", "", moveText(a)));
    list.append(li);
  }
  if (!moves.length) list.append(el("li", "dim", "No moves yet."));
  return list;
}

function renderGmMatrix(nations) {
  const live = nations.filter((p) => !p.eliminated);
  const hostile = new Map(), friendly = new Map();
  const bump = (m, k) => m.set(k, (m.get(k) || 0) + 1);
  for (const a of liveActions()) {
    if (!a.targetPlayerId) continue;
    const k = `${a.actorPlayerId}>${a.targetPlayerId}`;
    if (isHostile(a)) bump(hostile, k); else if (isFriendly(a)) bump(friendly, k);
  }
  const max = Math.max(1, ...hostile.values());
  const short = (p) => displayNation(p).slice(0, 3);
  const head = el("tr");
  head.append(el("th", "", ""), ...live.map((p) => el("th", "", short(p))));
  const thead = el("thead");
  thead.append(head);
  const body = el("tbody");
  for (const from of live) {
    const tr = el("tr");
    tr.append(el("th", "row", formatNation(from.nation)));
    for (const to of live) {
      const td = el("td");
      if (from.id === to.id) { td.className = "self"; tr.append(td); continue; }
      const h = hostile.get(`${from.id}>${to.id}`) || 0;
      const f = friendly.get(`${from.id}>${to.id}`) || 0;
      if (h) {
        td.append(el("span", "hit", String(h)));
        td.style.setProperty("--heat", String(0.25 + 0.75 * (h / max)));
        td.classList.add("hot");
      }
      if (f) td.append(el("span", "help", `+${f}`));
      td.title = `${formatNation(from.nation)} → ${formatNation(to.nation)}: ${h} hostile, ${f} friendly`;
      tr.append(td);
    }
    body.append(tr);
  }
  $("gmMatrix").replaceChildren(thead, body);
}

/** CONTROL view: each nation at a glance, with what it is doing right now. */
function renderGmRoster(nations, info) {
  const rows = nations.map((p) => {
    const st = dash.states.get(p.id);
    const row = el("div", `gm-now${p.eliminated ? " out" : ""}`);
    const top = el("div", "gm-now-top");
    top.append(el("span", "gm-nation grow", displayNation(p)));
    if (p.eliminated) top.append(el("span", "tag bad", "FALLEN"));
    else {
      if (st && enemiesOf(st).length) top.append(el("span", "tag bad", "AT WAR"));
      if (st && st.player.frozenUntilTick > info.currentTick) top.append(el("span", "tag warn", "ELECTION"));
      const bar = el("span", "minibar");
      const fill = el("span", popLevel(p.popularity));
      fill.style.width = `${Math.min(100, p.popularity)}%`;
      bar.append(fill);
      top.append(bar, el("span", "pct", `${p.popularity}%`), el("span", "cash", st ? fmtShortCash(st.player.cash) : ""));
    }
    row.append(top);
    const pend = p.eliminated ? [] : movesUnderWay(p.id);
    if (pend.length) row.append(el("div", "gm-doing", `${moveText(pend[0])} · ${leftText(pend[0])}${pend.length > 1 ? ` (+${pend.length - 1} more)` : ""}`));
    return row;
  });
  $("gmRoster").replaceChildren(...rows);
}

// ----- Rendering -----

function renderDash(info, roster) {
  const nations = roster.filter((p) => !p.admin);
  const standing = nations.filter((p) => !p.eliminated).length;
  $("adminRosterTitle").textContent = standing === nations.length ? `NATIONS ${nations.length}` : `NATIONS ${standing}/${nations.length}`;
  const changed = (key, value) => {
    const sig = JSON.stringify(value);
    if (dash.sigs[key] === sig) return false;
    dash.sigs[key] = sig;
    return true;
  };
  const states = [...dash.states.values()];
  const minute = Math.floor(Date.now() / 15000);   // trends move with time even if nothing else does
  if (changed("table", [states, [...dash.open], minute])) renderGmTable(nations, info);
  if (changed("diplo", [states.map((s) => s.relations), un.overview, info.currentTick])) renderGmDiplo(info);
  if (changed("board", [states, minute])) renderGmBoard();
  if (changed("alerts", [dash.alerts.map((a) => a.key), Math.floor(Date.now() / 30000)])) renderGmAlerts();
  if (changed("news", [dash.news.map((e) => e.id), dash.filter])) renderGmNews();
  const view = $("adminPanel").dataset.view;
  const tick = Math.floor(Date.now() / 1000);       // countdowns on moves under way
  if (view === "control" && changed("roster", [nations, states.map((s) => [s.player, s.relations]), dash.activityAt, tick])) {
    renderGmRoster(nations, info);
  }
  if (view === "overview") {
    if (!$("gmLegend").childElementCount) renderGmLegend();
    if (changed("prio", [nations.map((p) => [p.id, p.eliminated]), dash.activityAt, [...dash.prioOpen], tick])) renderGmPriorities(nations);
    if (changed("matrix", [nations.map((p) => [p.id, p.eliminated]), dash.activityAt])) renderGmMatrix(nations);
  }
}

const signed = (n, fmt) => (n > 0 ? `+${fmt(n)}` : n < 0 ? `−${fmt(-n)}` : fmt(0));
function arrow(delta, cls = "") {
  if (!delta) return null;
  return el("span", `gm-arrow ${delta > 0 ? "up" : "down"} ${cls}`, `${delta > 0 ? "▲" : "▼"}${Math.abs(delta)}`);
}

/** The leaderboard score, with the palace's worth on hover. */
function scoreCell(p, st) {
  const cell = el("td", "num", fmtShortCash(p.score ?? 0));
  cell.title = `Score ${fmtCash(p.score ?? 0)} · palace worth ${fmtCash(st.palace?.value ?? 0)}`;
  return cell;
}

function renderGmTable(nations, info) {
  const head = el("tr");
  for (const [text, cls] of [["#", "num"], ["NATION", ""], ["POP", ""], ["CASH", "num"], ["NET/MIN", "num"],
    ["SCORE", "num"], ["ARMY", "num"], ["SPY", "num"], ["NUKE", "num"], ["MARS", "num"], ["WAR", ""]]) {
    head.append(el("th", cls, text));
  }
  const thead = el("thead");
  thead.append(head);
  const now = dash.history[dash.history.length - 1];
  const then = snapshotAgo(TREND_MS);
  const rows = nations.map((p) => ({ p, st: dash.states.get(p.id) })).filter((r) => r.st)
    .sort((a, b) => (a.p.eliminated - b.p.eliminated)
      || (now?.ranks[a.p.id] ?? 99) - (now?.ranks[b.p.id] ?? 99));
  const body = el("tbody");
  for (const { p, st } of rows) {
    const id = p.id;
    const out = st.player.eliminated;
    const tr = el("tr", `gm-row${out ? " out" : ""}${dash.open.has(id) ? " open" : ""}`);
    tr.tabIndex = 0;
    tr.setAttribute("aria-expanded", String(dash.open.has(id)));
    const toggle = () => {
      if (dash.open.has(id)) dash.open.delete(id); else dash.open.add(id);
      renderGmTable(nations, info);
    };
    tr.addEventListener("click", toggle);
    tr.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); toggle(); } });

    const rank = now?.ranks[id];
    const rankCell = el("td", "num rank");
    rankCell.append(out ? "–" : String(rank ?? "–").padStart(2, "0"));
    if (!out && rank && then?.ranks[id] && then !== now) { const a = arrow(then.ranks[id] - rank); if (a) rankCell.append(a); }

    // Flex boxes inside the cells: a flex <td> would fall out of the table's columns.
    const who = el("td");
    const whoBox = el("div", "who");
    whoBox.append(el("span", "gm-nation", formatNation(st.player.nation)), el("span", "gm-user", p.username));
    if (out) whoBox.append(el("span", "tag bad", "FALLEN"));
    else if (st.player.frozenUntilTick > info.currentTick) whoBox.append(el("span", "tag warn", "ELECTION"));
    who.append(whoBox);

    const popCell = el("td");
    const pop = el("div", "pop");
    popCell.append(pop);
    if (!out) {
      const bar = el("span", "minibar");
      const fill = el("span", popLevel(st.player.popularity));
      fill.style.width = `${Math.min(100, st.player.popularity)}%`;
      bar.append(fill);
      pop.append(bar, el("span", "pct", `${st.player.popularity}%`));
      const before = then?.rows[id]?.pop;
      if (then !== now && before !== undefined) { const a = arrow(st.player.popularity - before); if (a) pop.append(a); }
    }

    const net = netPerMinute(id);
    const netCell = el("td", `num ${net > 0 ? "good" : net < 0 ? "bad" : "dim"}`, net === null ? "…" : signed(Math.round(net), fmtShortCash));
    const m = st.military || {};
    const mars = marsParts(st);
    const enemies = enemiesOf(st);
    const war = el("td", "war");
    if (enemies.length) war.append(el("span", "tag bad", `VS ${enemies.map((e) => dashNation(e).slice(0, 3)).join(" ")}`));
    tr.append(rankCell, who, popCell,
      el("td", "num", fmtShortCash(st.player.cash)), netCell,
      scoreCell(p, st),
      armyCell(m),
      el("td", "num", String(st.espionage?.spies ?? 0)),
      el("td", `num ${warheads(st) ? "bad" : "dim"}`, String(warheads(st))),
      el("td", `num ${mars ? "accent" : "dim"}`, `${mars}/${SPACE_TOTAL}`),
      war);
    body.append(tr);
    if (dash.open.has(id)) {
      const detail = el("tr", "gm-detail");
      const td = el("td");
      td.colSpan = 11;
      td.append(nationDetail(st, info));
      detail.append(td);
      body.append(detail);
    }
  }
  if (!rows.length) {
    const tr = el("tr");
    const td = el("td", "dim", "Waiting for the nations…");
    td.colSpan = 11;
    tr.append(td);
    body.append(tr);
  }
  $("gmTable").replaceChildren(thead, body);
}

/** "120 · 8": infantry and tanks. */
function armyCell(m) {
  const td = el("td", "num");
  td.title = "Infantry · tanks";
  td.append(String(m.infantry ?? 0), el("span", "dim", " · "), String(m.tanks ?? 0));
  return td;
}

/** Everything about one nation, for the expanded table row. */
function nationDetail(st, info) {
  const box = el("div", "gm-facts");
  const block = (title, pairs) => {
    const b = el("div", "gm-block");
    b.append(el("span", "sub", title));
    for (const [k, v] of pairs) {
      const row = el("div", "row");
      row.append(el("span", "k", k), el("span", "", String(v)));
      b.append(row);
    }
    return b;
  };
  const e = st.economy || {}, m = st.military || {}, s = st.espionage || {}, w = st.specialWeapons || {}, pr = st.protection || {};
  const pal = st.palace || {};
  box.append(
    block("ECONOMY", [["Cash", fmtCash(st.player.cash)], ["Farms", e.farms], ["Factories", e.factories],
      ["Robot fac.", e.robotFactories], ["Banks", e.banks], ["Research labs", e.researchLabs ?? 1],
      ["Land", `${e.landInUse}/${e.landCapacity}`]]),
    block("MILITARY", [["Infantry", m.infantry], ["Tanks", m.tanks], ["Drones", m.missileBatteries],
      ["Nuke def.", m.airDefenseBatteries], ["Bombers", m.stealthBombers], ["Spec. ops", m.specialOps],
      ["Nuclear subs", m.nuclearSubs ?? 0], ["Upkeep", `${fmtCash(m.upkeepPerTick ?? 0)}/tick`]]),
    block("COVERT & NUKES", [["Spies", s.spies], ["Secret police", s.counterIntel],
      ["Spy upkeep", `${fmtCash(s.upkeepPerTick ?? 0)}/tick`], ["Satellites", w.espionageSatellites],
      ["Fission", w.nukes], ["Fusion", w.fusionNukes ?? 0]]),
    block("LEADER", [["Popularity", `${st.player.popularity}%`], ["Ninjas", pr.ninjaBodyguards],
      ["Doubles", pr.doublegangers], ["Bunkers", pr.bunkers]]),
    block("PALACE", [["Style", pal.style ? titleCase(pal.style.replaceAll("_", " ")) : "–"], ["Value", fmtCash(pal.value ?? 0)],
      ["Walls", pal.walls ?? 0], ["Floor", pal.floor ?? 0], ["Throne", pal.throne ?? 0], ["Pillars", pal.pillars ?? 0],
      ["Windows", pal.windows ?? 0], ["Treasures", pal.treasures ?? 0]]),
  );
  const chipsBlock = (title, items, empty) => {
    const b = el("div", "gm-block wide");
    b.append(el("span", "sub", title));
    const chips = el("div", "chips");
    chips.append(...(items.length ? items.map((t) => el("span", "chip", t)) : [el("span", "dim", empty)]));
    b.append(chips);
    return b;
  };
  const enemies = enemiesOf(st).map(dashNation);
  const sanctions = (un.overview?.proposals || []).filter((p) => p.inForce && p.targetPlayerId === st.player.id)
    .map((p) => `${unLabel(p.type)} (${fmtClock(ticksMs(p.effectiveUntilTick - info.currentTick))})`);
  box.append(
    chipsBlock("RESEARCH", (st.research || []).map(researchName), "Nothing yet"),
    chipsBlock(`MARS ${marsParts(st)}/${SPACE_TOTAL}`, (st.spaceProgram || []).map((t) => actionLabel(t)), "Not started"),
    chipsBlock("AT WAR WITH", enemies, "Nobody"),
    chipsBlock("UN MEASURES ON THEM", sanctions, "None"),
  );
  return box;
}

function renderGmDiplo(info) {
  const out = [];
  const wars = new Map();
  for (const [id, st] of dash.states) {
    if (st.player.eliminated) continue;
    for (const other of enemiesOf(st)) wars.set([id, other].sort().join(), [id, other]);
  }
  out.push(el("span", "sub", `WARS ${wars.size || ""}`.trim()));
  if (!wars.size) out.push(el("p", "dim", "The world is at peace."));
  for (const [a, b] of wars.values()) {
    const row = el("div", "gm-line");
    row.append(el("span", "", dashNation(a)), el("span", "tag bad", "VS"), el("span", "", dashNation(b)));
    out.push(row);
  }
  const props = un.overview?.proposals || [];
  const open = props.filter((p) => p.status === "OPEN");
  const inForce = props.filter((p) => p.inForce);
  out.push(el("span", "sub", "UN VOTES"));
  if (!open.length) out.push(el("p", "dim", "No vote open."));
  for (const p of open) {
    const row = el("div", "gm-line");
    row.append(el("span", "grow", unTitle(p)), el("span", "good", `${p.yesVotes}`), el("span", "dim", "–"),
      el("span", "bad", `${p.noVotes}`), el("span", "tag accent", fmtClock(ticksMs(p.closesTick - info.currentTick))));
    out.push(row);
  }
  out.push(el("span", "sub", "IN FORCE"));
  if (!inForce.length) out.push(el("p", "dim", "No resolution in force."));
  for (const p of inForce) {
    const row = el("div", "gm-line");
    row.append(el("span", "grow", unTitle(p)), el("span", "tag warn", fmtClock(ticksMs(p.effectiveUntilTick - info.currentTick))));
    out.push(row);
  }
  $("gmDiplo").replaceChildren(...out);
}

function renderGmBoard() {
  const live = [...dash.states.values()].filter((s) => !s.player.eliminated);
  const best = (score) => live.reduce((top, s) => (top === null || score(s) > score(top) ? s : top), null);
  // [label, score, shown value, whether a zero score means nobody qualifies]
  const lines = [
    ["RICHEST", (s) => s.player.cash, (s) => fmtShortCash(s.player.cash), false],
    ["GROWING FASTEST", (s) => netPerMinute(s.player.id) ?? -Infinity,
      (s) => `${signed(Math.round(netPerMinute(s.player.id) ?? 0), fmtShortCash)}/min`, false],
    ["MOST POPULAR", (s) => s.player.popularity, (s) => `${s.player.popularity}%`, false],
    ["BIGGEST ARMY", (s) => (s.military?.infantry ?? 0) + 3 * (s.military?.tanks ?? 0),
      (s) => `${s.military?.infantry ?? 0} inf · ${s.military?.tanks ?? 0} tanks`, true],
    ["SPY MASTER", (s) => s.espionage?.spies ?? 0, (s) => `${s.espionage?.spies ?? 0} spies`, true],
    ["NUCLEAR POWER", warheads, (s) => `${warheads(s)} warheads`, true],
    ["CLOSEST TO MARS", marsParts, (s) => `${marsParts(s)}/${SPACE_TOTAL}`, true],
  ];
  const out = lines.map(([label, score, show, needsSome]) => {
    const top = best(score);
    const none = !top || score(top) === -Infinity || (needsSome && score(top) <= 0);
    const row = el("div", "gm-line");
    row.append(el("span", "k", label), el("span", "grow", none ? "–" : formatNation(top.player.nation)),
      el("span", "v", none ? "" : show(top)));
    return row;
  });
  $("gmBoard").replaceChildren(...out);
}

function renderGmAlerts() {
  const sound = el("button", `btn gm-sound${soundOn() ? " on" : ""}`, soundOn() ? "SOUND ON" : "SOUND OFF");
  sound.type = "button";
  sound.addEventListener("click", () => {
    try { localStorage.setItem(SOUND_KEY, soundOn() ? "off" : "on"); } catch { /* ignore */ }
    if (soundOn()) beep();
    dash.sigs.alerts = "";
    renderGmAlerts();
  });
  const items = dash.alerts.map((a) => {
    const item = el("div", `gm-alert ${a.kind}${a.at && Date.now() - a.at < 60000 ? " fresh" : ""}`);
    item.append(el("span", `tag ${a.kind}`, a.tag), el("span", "when", `TICK ${a.tick}`), el("span", "text", a.text));
    return item;
  });
  $("gmAlerts").replaceChildren(sound, ...(items.length ? items
    : [el("p", "dim gm-empty", "Nukes, Mars progress, wars, coups and world events show up here.")]));
}

function renderGmNews() {
  $("gmNewsFilters").replaceChildren(...GM_FILTERS.map(([key, label]) => {
    const b = el("button", "chip gm-filter", label);
    b.type = "button";
    b.setAttribute("aria-pressed", String(dash.filter === key));
    b.addEventListener("click", () => { dash.filter = key; renderGmNews(); });
    return b;
  }));
  const keep = GM_FILTERS.find(([key]) => key === dash.filter)[2];
  const shown = dash.news.filter(keep);
  $("gmNews").replaceChildren(...(shown.length ? shown.map((ev) => {
    const item = el("article", "gm-news-item");
    const head = el("div", "news-head");
    const [tagText, tagKind] = newsTag(ev);
    head.append(el("span", `tag ${tagKind}`, tagText));
    const tick = eventTick(ev);
    if (tick !== null) head.append(el("span", "when", `TICK ${tick}`));
    if (VISIBILITY_TAGS[ev.visibility]) head.append(el("span", "tag", VISIBILITY_TAGS[ev.visibility]));
    item.append(head);
    const text = tidy(ev.headline);
    const split = text.match(/^(.+?[.!?])\s+(.+)$/s);
    item.append(el("p", "gm-news-text", split ? split[1] : text));
    if (split) item.append(el("p", "gm-news-more", split[2]));
    return item;
  }) : [el("p", "dim gm-empty", "Nothing here yet.")]));
}

// ---------- World events (the admin starts them; everyone feels them) ----------

const events = {
  overview: null,   // WorldEventOverview from the last poll
  types: [],        // WorldEventTypeInfo[], fetched once
  durations: [5, 10, 15],     // minutes a timed event may last (from the catalog)
  defaultDuration: 10,
  targets: {},      // type -> chosen targetPlayerId ("" = let the event pick)
  lengths: {},      // type -> chosen duration in minutes
  open: new Set(),  // console sections the admin has opened
  signature: "",
  headlines: [],    // HeadlineInfo[]: real 2026 news the GM can start
  headlineStrength: 1,
  hl: { drawn: null, filter: "ALL", query: "", length: 10, themes: new Set() },   // the GM's headline desk
};

/** The admin console's collapsible sections: [key, title, which events belong]. */
const EVENT_SECTIONS = [
  ["BOOSTS", "BOOSTS", (t) => !t.minor && t.effect === "BOOST"],
  ["NERFS", "NERFS", (t) => !t.minor && t.effect === "NERF"],
  ["SHAKEUPS", "SHAKE-UPS", (t) => !t.minor && t.effect === "MIXED"],
  ["SMALL_BOOSTS", "SMALL BOOSTS", (t) => t.minor && t.effect !== "NERF"],
  ["SMALL_NERFS", "SMALL NERFS", (t) => t.minor && t.effect === "NERF"],
];
const EFFECT_TAGS = { BOOST: ["BOOST", "tag good"], NERF: ["NERF", "tag bad"], MIXED: ["MIXED", "tag warn"] };
const eventType = (type) => events.types.find((t) => t.type === type);
const eventLabel = (type) => eventType(type)?.label || titleCase(type.replaceAll("_", " "));
const headlineOf = (e) => events.headlines.find((h) => h.key === e.headlineKey);
/** An event's name: a headline's title, else its type's label. */
const eventName = (e) => e.label || headlineOf(e)?.title || eventLabel(e.type);
/** Multiplies a headline effect over the headlines in force (e.g. prices of a category). */
const headlineFactor = (effect) => eventsInForce().filter((e) => e.type === "HEADLINE").map(headlineOf)
  .filter(Boolean).reduce((f, h) => f * (1 + (effect(h) || 0) * events.headlineStrength), 1);
const eventPriceFactor = (def) => headlineFactor((h) => h.price?.[def.category]);
const eventTimeFactor = (def) => headlineFactor((h) => (def.category === "RESEARCH" ? h.researchTime : h.buildTime));
const worldTick = () => events.overview?.currentTick ?? game.info?.currentTick ?? 0;
const eventsInForce = () => (events.overview?.events || []).filter((e) => e.inForce);
const eventLeft = (e) => fmtClock(ticksMs(e.effectiveUntilTick - worldTick()));

async function loadEventTypes() {
  if (events.types.length) return;
  try {
    const catalog = await api("GET", "/world-events/types");
    events.types = catalog.types;
    events.durations = catalog.durationMinutes;
    events.defaultDuration = catalog.defaultDurationMinutes;
    const headlines = await api("GET", "/world-events/headlines");
    events.headlines = headlines.headlines;
    events.headlineStrength = headlines.strength;
    events.signature = "";
    if (game.info) gamePoller.now();   // banners and prices can name the headlines in force right away
  } catch (e) { toastError(e); }
}

function resetEvents() {
  Object.assign(events, { overview: null, targets: {}, lengths: {}, signature: "" });
  for (const id of ["eventsActive", "eventsStart", "eventsRecord"]) $(id).replaceChildren();
}

/** Banner lines for the events in force. */
function eventBanners() {
  return eventsInForce().map((e) => {
    const left = eventLeft(e);
    if (e.type === "HEADLINE") {
      const h = headlineOf(e);
      return [h?.effect === "BOOST" ? "info" : "warn", `${eventName(e).toUpperCase()}: ${(h?.summary || "IN THE NEWS").toUpperCase()} FOR ${left}`];
    }
    const t = eventType(e.type);
    const kind = t?.effect === "BOOST" ? "info" : "warn";
    const hit = (world.roster || events.roster || []).find((p) => p.id === e.targetPlayerId);
    const line = (t?.banner || "IN FORCE").replace("{nation}", hit ? formatNation(hit.nation) : "ONE NATION");
    return [kind, `${eventLabel(e.type).toUpperCase()}: ${line} FOR ${left}`];
  });
}

/** Why a world event in force stops this action, or null (the server has the final word). */
function eventBan(type) {
  for (const e of eventsInForce()) {
    if (eventType(e.type)?.forbiddenActions.includes(type)) return `${eventName(e)} (${eventLeft(e)})`;
  }
  return null;
}

/** The admin's console: events in force (with END), what can be started, and the log. */
function renderEventConsole(info, roster, force = false) {
  events.roster = roster;   // the admin has no World tab roster; banners name nations from this
  const nations = roster.filter((p) => !p.admin && !p.eliminated);
  const all = events.overview?.events || [];
  const sig = JSON.stringify([info.status, events.types.length, nations.map((p) => p.id),
    all.map((e) => [e.id, e.inForce, e.effectiveUntilTick]), Math.floor(worldTick() / 2)]);
  if (sig === events.signature) return;
  // Don't rebuild under the GM's finger: an open picker would snap back to its default.
  const focused = document.activeElement;
  if (!force && (focused?.tagName === "SELECT" || focused?.tagName === "INPUT") && focused.closest("#eventsStart")) return;
  events.signature = sig;
  const running = info.status === "RUNNING";
  const active = all.filter((e) => e.inForce);
  const nameOf = (id) => formatNation(nations.find((p) => p.id === id)?.nation
    || roster.find((p) => p.id === id)?.nation) || "A NATION";

  $("eventsActive").replaceChildren(...active.map((e) => {
    const card = el("div", "un-card");
    const head = el("div", "un-head");
    head.append(el("span", "un-title", eventName(e).toUpperCase()), el("span", "tag warn", eventLeft(e)));
    const end = el("button", "btn", "END NOW");
    end.type = "button";
    end.disabled = !running;
    end.addEventListener("click", () => busy([end], async () => {
      try {
        await api("POST", `/games/${state.gameId}/world-events/${e.id}/end`);
        toast(`${eventName(e)} ended.`);
        gamePoller.now();
      } catch (err) { toastError(err); }
    }));
    card.append(head, end);
    return card;
  }));

  const startCard = (t) => {
    const card = el("div", "un-card");
    const head = el("div", "un-head");
    const [effectText, effectClass] = EFFECT_TAGS[t.effect] || EFFECT_TAGS.MIXED;
    head.append(el("span", "un-title", t.label.toUpperCase()), el("span", effectClass, effectText),
      el("span", "tag", t.timed ? "TIMED" : "ONE-OFF"));
    card.append(head, el("p", "un-desc", t.description));
    if (t.targetable) {
      const pick = el("select", "event-target");
      pick.setAttribute("aria-label", `Who gets the ${t.label}`);
      const auto = el("option", "", "Let the event decide");
      auto.value = "";
      pick.append(auto, ...nations.map((p) => {
        const o = el("option", "", `${displayNation(p)} · ${p.username}`);
        o.value = p.id;
        return o;
      }));
      if (!nations.some((p) => p.id === events.targets[t.type])) events.targets[t.type] = "";
      pick.value = events.targets[t.type] || "";
      pick.addEventListener("change", () => { events.targets[t.type] = pick.value; });
      card.append(pick);
    }
    if (t.timed) {
      const len = el("select", "event-target");
      len.setAttribute("aria-label", `How long the ${t.label} lasts`);
      len.append(...events.durations.map((m) => {
        const o = el("option", "", `Lasts ${m} min`);
        o.value = String(m);
        return o;
      }));
      len.value = String(events.lengths[t.type] || t.defaultDurationMinutes || events.defaultDuration);
      len.addEventListener("change", () => { events.lengths[t.type] = Number(len.value); });
      card.append(len);
    }
    const underway = t.timed && active.some((e) => e.type === t.type);
    const go = el("button", "btn pri", underway ? "UNDER WAY" : "START");
    go.type = "button";
    go.disabled = !running || underway;
    go.addEventListener("click", () => {
      const minutes = t.timed ? (events.lengths[t.type] || t.defaultDurationMinutes || events.defaultDuration) : null;
      if (!confirm(`Start ${t.label}${minutes ? ` for ${minutes} min` : ""}? ${t.description}`)) return;
      busy([go], async () => {
        try {
          const body = { type: t.type };
          if (t.targetable && events.targets[t.type]) body.targetPlayerId = events.targets[t.type];
          if (minutes) body.durationMinutes = minutes;
          await api("POST", `/games/${state.gameId}/world-events`, body);
          toast(`${t.label} started${minutes ? ` for ${minutes} min` : ""}.`);
          gamePoller.now();
        } catch (err) { toastError(err); }
      });
    });
    card.append(go);
    return card;
  };
  const chevron = '<svg class="chev" viewBox="0 0 8 8" aria-hidden="true"><path d="M2 1h1v1H2zM3 2h1v1H3zM4 3h1v2H4zM3 5h1v1H3zM2 6h1v1H2z"/></svg>';
  const desk = headlineDesk(running, active, chevron);
  $("eventsStart").replaceChildren(...(desk ? [desk] : []), ...EVENT_SECTIONS.map(([key, title, fits]) => {
    const types = events.types.filter(fits);
    if (!types.length) return null;
    const details = el("details", "group event-section");
    details.dataset.section = key;
    details.open = events.open.has(key);
    details.addEventListener("toggle", () => {
      if (details.open) events.open.add(key); else events.open.delete(key);
    });
    const summary = el("summary", "btn");
    summary.innerHTML = chevron;
    const on = active.filter((e) => types.some((t) => t.type === e.type)).length;
    summary.append(el("span", "grow", title), el("span", "small", on ? `${on} ON · ${types.length}` : String(types.length)));
    const rows = el("div", "group-rows");
    rows.append(...types.map(startCard));
    details.append(summary, rows);
    return details;
  }).filter(Boolean));
  if (!running) $("eventsStart").prepend(el("p", "dim small", "Events can only start while the game is running."));
  // Typing in the headline search rebuilds the console: put the cursor back where it was.
  if (events.hl.typing) {
    const box = $("hlSearch");
    if (box) { box.focus(); box.setSelectionRange(box.value.length, box.value.length); }
  }

  const past = all.filter((e) => !e.inForce);
  $("eventsRecord").replaceChildren(...(past.length ? past.map((e) => {
    const card = el("div", "un-card");
    const head = el("div", "un-head");
    const who = e.targetPlayerId ? ` · ${nameOf(e.targetPlayerId)}` : "";
    head.append(el("span", "un-title", eventName(e).toUpperCase() + who), el("span", "tag", `TICK ${e.startedTick}`));
    card.append(head);
    return card;
  }) : [el("p", "dim news-empty", "No events yet.")]));
}

/**
 * The headline desk: real 2026 news the game master can start. Draw a random headline (optionally only
 * boosts, nerfs or mixed), search them, or browse them by theme.
 */
function headlineDesk(running, active, chevron) {
  if (!events.headlines.length) return null;
  const hl = events.hl;
  const fits = (h) => hl.filter === "ALL" || h.effect === hl.filter;
  const inNews = (h) => active.some((e) => e.type === "HEADLINE" && e.headlineKey === h.key);
  // The desk's own changes redraw at once, even while its search box has the focus.
  const rerender = () => { events.signature = ""; renderEventConsole(game.info, events.roster || [], true); };

  const card = (h, drawn) => {
    const c = el("div", "un-card hl-card");
    const head = el("div", "un-head");
    const [effectText, effectClass] = EFFECT_TAGS[h.effect] || EFFECT_TAGS.MIXED;
    head.append(el("span", "un-title", h.title.toUpperCase()), el("span", effectClass, effectText),
      el("span", "tag", h.timed ? "TIMED" : "ONE-OFF"));
    c.append(head, el("p", "hl-meta dim", `${h.theme} · ${h.month}`), el("p", "un-desc", h.headline),
      el("p", "hl-summary", h.summary));
    const row = el("div", "hl-row");
    let len = null;
    if (h.timed) {
      len = el("select", "event-target");
      len.setAttribute("aria-label", `How long "${h.title}" lasts`);
      len.append(...events.durations.map((m) => { const o = el("option", "", `${m} min`); o.value = String(m); return o; }));
      len.value = String(hl.length);
      len.addEventListener("change", () => { hl.length = Number(len.value); });
      row.append(len);
    }
    const go = el("button", "btn pri", inNews(h) ? "IN THE NEWS" : "START");
    go.type = "button";
    go.disabled = !running || inNews(h);
    go.addEventListener("click", () => {
      const minutes = h.timed ? Number(len.value) : null;
      if (!confirm(`Start "${h.title}"${minutes ? ` for ${minutes} min` : ""}? ${h.summary}`)) return;
      busy([go], async () => {
        try {
          await api("POST", `/games/${state.gameId}/world-events`,
            { type: "HEADLINE", headlineKey: h.key, ...(minutes ? { durationMinutes: minutes } : {}) });
          toast(`"${h.title}" is in the news${minutes ? ` for ${minutes} min` : ""}.`);
          if (drawn) hl.drawn = null;
          gamePoller.now();
        } catch (err) { toastError(err); }
      });
    });
    row.append(go);
    if (drawn) {
      const again = el("button", "btn", "DRAW AGAIN");
      again.type = "button";
      again.addEventListener("click", () => { draw(); });
      row.append(again);
    }
    c.append(row);
    if (h.source) {
      const src = el("a", "hl-source dim", "Source");
      src.href = h.source; src.target = "_blank"; src.rel = "noopener";
      src.title = h.basis || h.source;
      c.append(src);
    }
    return c;
  };
  const draw = () => {
    const pool = events.headlines.filter((h) => fits(h) && !inNews(h) && h.key !== hl.drawn);
    hl.drawn = pool.length ? pool[Math.floor(Math.random() * pool.length)].key : null;
    hl.query = "";
    rerender();
  };

  const details = el("details", "group event-section");
  details.dataset.section = "HEADLINES";
  details.open = events.open.has("HEADLINES");
  details.addEventListener("toggle", () => {
    if (details.open) events.open.add("HEADLINES"); else events.open.delete("HEADLINES");
  });
  const summary = el("summary", "btn");
  summary.innerHTML = chevron;
  const on = active.filter((e) => e.type === "HEADLINE").length;
  summary.append(el("span", "grow", "HEADLINES 2026"),
    el("span", "small", on ? `${on} ON · ${events.headlines.length}` : String(events.headlines.length)));
  const rows = el("div", "group-rows hl-desk");

  // Toolbar: what kind, draw, search
  const bar = el("div", "hl-bar");
  const kind = el("select", "event-target");
  kind.setAttribute("aria-label", "Which kind of headline");
  for (const [v, t] of [["ALL", "Any kind"], ["BOOST", "Boosts"], ["NERF", "Nerfs"], ["MIXED", "Mixed"]]) {
    const o = el("option", "", t); o.value = v; kind.append(o);
  }
  kind.value = hl.filter;
  kind.addEventListener("change", () => { hl.filter = kind.value; rerender(); });
  const drawBtn = el("button", "btn pri", "DRAW A HEADLINE");
  drawBtn.type = "button";
  drawBtn.addEventListener("click", draw);
  const search = el("input", "event-target hl-search");
  search.id = "hlSearch";
  search.type = "search";
  search.placeholder = "Search: oil, AI, harvest…";
  search.value = hl.query;
  search.addEventListener("input", () => { hl.query = search.value; hl.typing = true; hl.drawn = null; rerender(); });
  search.addEventListener("blur", () => { hl.typing = false; });
  bar.append(kind, drawBtn, search);
  rows.append(bar);

  const q = hl.query.trim().toLowerCase();
  if (q) {
    const hits = events.headlines.filter((h) => fits(h)
      && `${h.title} ${h.headline} ${h.theme} ${h.summary}`.toLowerCase().includes(q));
    rows.append(el("p", "dim small", `${hits.length} headline${hits.length === 1 ? "" : "s"}`));
    rows.append(...hits.slice(0, 8).map((h) => card(h, false)));
  } else if (hl.drawn) {
    const h = events.headlines.find((x) => x.key === hl.drawn);
    if (h) rows.append(card(h, true));
  }

  // Browse by theme
  const themes = [...new Set(events.headlines.map((h) => h.theme))].sort();
  for (const theme of themes) {
    const list = events.headlines.filter((h) => h.theme === theme && fits(h));
    if (!list.length) continue;
    const t = el("details", "hl-theme");
    t.open = hl.themes.has(theme);
    t.addEventListener("toggle", () => { if (t.open) hl.themes.add(theme); else hl.themes.delete(theme); });
    const ts = el("summary", "hl-theme-title");
    ts.append(el("span", "grow", theme.toUpperCase()), el("span", "small", String(list.length)));
    t.append(ts, ...(t.open ? list.map((h) => card(h, false)) : []));
    t.addEventListener("toggle", () => { if (t.open && t.children.length === 1) t.append(...list.map((h) => card(h, false))); });
    rows.append(t);
  }
  details.append(summary, rows);
  return details;
}

async function setPaused(pause) {
  const btns = [$("pauseBtn"), $("resumeBtn")];
  await busy(btns, async () => {
    try {
      const info = await api("POST", `/games/${state.gameId}/${pause ? "pause" : "resume"}`);
      game.info = info;
      game.infoAt = Date.now();
      toast(pause ? "Game paused." : "Game resumed.");
      gamePoller.now();
    } catch (e) { toastError(e); }
  });
}

// ---------------------------------------------------------------------
// Actions: Act tab
// ---------------------------------------------------------------------

/** Display groups, in order. ATTACK and SPECIAL_WEAPON_ATTACK are DIPLOMACY in the
 *  catalog but players look for them under Army / Special weapons. */
const GROUPS = [
  ["ECONOMY", "ECONOMY"], ["DEMOLITION", "DEMOLITION"], ["ARMY", "ARMY"], ["SPECIAL_WEAPONS", "SPECIAL WEAPONS"],
  ["ESPIONAGE", "ESPIONAGE"], ["PERSONAL_PROTECTION", "PROTECTION"], ["RESEARCH", "RESEARCH"],
  ["DIPLOMACY", "DIPLOMACY"], ["SPACE", "SPACE PROGRAM"],
];
const GROUPS_KEY = "xmas.groups";

/**
 * The Research group in sections, each tech after any it needs. A tech missing here (a new one) lands under OTHER.
 */
const RESEARCH_SECTIONS = [
  ["ECONOMY", ["RESEARCH_ADVANCED_FARMING", "RESEARCH_INDUSTRIAL_AUTOMATION", "RESEARCH_CENTRAL_BANKING",
    "RESEARCH_WAR_ECONOMY"]],
  ["OFFENSE", ["RESEARCH_ADVANCED_WEAPONRY", "RESEARCH_NUCLEAR_PROGRAM", "RESEARCH_THERMONUCLEAR_PROGRAM",
    "RESEARCH_MIRV", "RESEARCH_NUCLEAR_SUBMARINES"]],
  ["DEFENSE", ["RESEARCH_FORTIFICATIONS", "RESEARCH_PRAETORIAN_GUARD"]],
  ["INTELLIGENCE", ["RESEARCH_CRYPTOGRAPHY", "RESEARCH_COUNTER_INTELLIGENCE_DOCTRINE", "RESEARCH_SATELLITE_NETWORK",
    "RESEARCH_ASAT_PROGRAM"]],
  ["POPULARITY", ["RESEARCH_MASS_MEDIA", "RESEARCH_PROPAGANDA_MINISTRY", "RESEARCH_IMPERIAL_CULT"]],
];

/** A group's actions as [section title or null, defs] pairs: Research in its sections, the rest as one run. */
function groupSections(key, defs) {
  if (key !== "RESEARCH") return [[null, defs]];
  const placed = new Set(RESEARCH_SECTIONS.flatMap(([, types]) => types));
  const sections = RESEARCH_SECTIONS.map(([title, types]) =>
    [title, types.map((type) => defs.find((d) => d.actionType === type)).filter(Boolean)]);
  sections.push(["OTHER", defs.filter((d) => !placed.has(d.actionType))]);
  return sections.filter(([, list]) => list.length);
}

/** The open/close chevron on group bars (Act tab categories, the palace, UN resolutions). */
const CHEVRON_SVG = '<svg class="chev" viewBox="0 0 8 8" aria-hidden="true"><path d="M2 1h1v1H2zM3 2h1v1H3zM4 3h1v2H4zM3 5h1v1H3zM2 6h1v1H2z"/></svg>';

/** 8x8 pixel icons for the action categories (same style as the tab bar). */
const GROUP_ICONS = {
  ECONOMY: "M6 0h1v1H6zM6 1h1v1H6zM0 2h1v1H0zM3 2h1v1H3zM6 2h2v1H6zM0 3h2v1H0zM3 3h2v1H3zM6 3h2v1H6zM0 4h8v1H0zM0 5h1v1H0zM2 5h1v1H2zM4 5h1v1H4zM6 5h2v1H6zM0 6h8v1H0zM0 7h8v1H0z",
  DEMOLITION: "M1 0h6v1H1zM1 1h6v1H1zM1 2h6v1H1zM3 3h2v1H3zM3 4h2v1H3zM3 5h2v1H3zM3 6h2v1H3zM3 7h2v1H3z",
  ARMY: "M2 2h3v1H2zM2 3h6v1H2zM1 4h6v1H1zM0 5h8v1H0zM0 6h1v1H0zM2 6h1v1H2zM4 6h1v1H4zM6 6h1v1H6zM1 7h6v1H1z",
  SPECIAL_WEAPONS: "M3 0h2v1H3zM2 1h4v1H2zM2 2h4v1H2zM2 3h4v1H2zM2 4h4v1H2zM1 5h6v1H1zM0 6h2v1H0zM3 6h2v1H3zM6 6h2v1H6zM0 7h1v1H0zM3 7h2v1H3zM7 7h1v1H7z",
  ESPIONAGE: "M2 1h4v1H2zM1 2h1v1H1zM6 2h1v1H6zM0 3h1v1H0zM3 3h2v1H3zM7 3h1v1H7zM0 4h1v1H0zM3 4h2v1H3zM7 4h1v1H7zM1 5h1v1H1zM6 5h1v1H6zM2 6h4v1H2z",
  PERSONAL_PROTECTION: "M0 0h8v1H0zM0 1h1v1H0zM7 1h1v1H7zM0 2h1v1H0zM7 2h1v1H7zM0 3h1v1H0zM7 3h1v1H7zM1 4h1v1H1zM6 4h1v1H6zM1 5h1v1H1zM6 5h1v1H6zM2 6h1v1H2zM5 6h1v1H5zM3 7h2v1H3z",
  RESEARCH: "M2 0h4v1H2zM3 1h2v1H3zM3 2h2v1H3zM2 3h4v1H2zM1 4h2v1H1zM4 4h3v1H4zM0 5h8v1H0zM0 6h3v1H0zM4 6h4v1H4zM1 7h6v1H1z",
  SPACE: "M3 0h2v1H3zM2 1h4v1H2zM2 2h1v1H2zM5 2h1v1H5zM2 3h4v1H2zM2 4h4v1H2zM1 5h6v1H1zM0 6h2v1H0zM3 6h2v1H3zM6 6h2v1H6zM0 7h1v1H0zM3 7h2v1H3zM7 7h1v1H7z",
  DIPLOMACY: "M1 0h5v1H1zM0 1h7v1H0zM0 2h1v1H0zM2 2h1v1H2zM4 2h1v1H4zM6 2h1v1H6zM0 3h7v1H0zM1 4h5v1H1zM1 5h2v1H1zM1 6h1v1H1z",
};

const LABELS = {
  BUILD_MISSILE_BATTERY: "BUILD DEFENSIVE DRONE UNIT",
  RECLAIM_LAND: "RECLAIM LAND FROM THE SEA",
  BUILD_MONUMENT: "BUILD MONUMENT",
  BUILD_EARLY_WARNING_RADAR: "BUILD EARLY WARNING RADAR",
  TOPPLE_MONUMENT: "TOPPLE MONUMENT",
  HIRE_DOUBLEGANGER: "HIRE BODY DOUBLE",
  BUILD_ESPIONAGE_SATELLITE: "BUILD SPY SATELLITE",
  POINT_SATELLITE: "POINT SATELLITE AT THEM",
  RELEASE_SATELLITE: "STOP WATCHING THEM",
  LAUNCH_ASAT: "LAUNCH ANTI-SATELLITE MISSILE",
  PERFORM_CYBER_ATTACK: "CYBER ATTACK",
  PERFORM_SABOTAGE: "SABOTAGE",
  PERFORM_HEIST: "HEIST",
  STOKE_INSURGENCY: "STOKE INSURGENCY",
  GATHER_INTELLIGENCE: "GATHER INTEL",
  INFILTRATE_SPACE_PROGRAM: "INFILTRATE SPACE PROGRAM",
  SPECIAL_WEAPON_ATTACK: "FISSION STRIKE",
  THERMONUCLEAR_STRIKE: "THERMONUCLEAR STRIKE",
  BUILD_NUKE: "BUILD FISSION WARHEAD",
  BUILD_AIR_DEFENSE_BATTERY: "BUILD ICBM/NUKE DEFENCE BATTERY",
  HIRE_COUNTER_INTEL: "HIRE SECRET POLICE",
  BUILD_FUSION_NUKE: "BUILD FUSION WARHEAD",
  BUILD_NUCLEAR_SUB: "BUILD NUCLEAR SUBMARINE",
  DEMOLISH_NUCLEAR_SUB: "DECOMMISSION NUCLEAR SUBMARINE",
  DEMOLISH_AIR_DEFENSE_BATTERY: "DEMOLISH ICBM/NUKE DEFENCE BATTERY",
  ATTACK: "ATTACK",
};

/** What each build/recruit/hire action adds to: [state section, field]. These take a quantity. */
const OWNED = {
  BUILD_FARM: ["economy", "farms"], BUILD_FACTORY: ["economy", "factories"],
  BUILD_ROBOT_FACTORY: ["economy", "robotFactories"], BUILD_BANK: ["economy", "banks"],
  BUILD_RESEARCH_LAB: ["economy", "researchLabs"], RECLAIM_LAND: ["economy", "landReclaimed"],
  BUILD_EARLY_WARNING_RADAR: ["economy", "earlyWarningRadars"],
  RECRUIT_INFANTRY: ["military", "infantry"], RECRUIT_TANK: ["military", "tanks"],
  BUILD_MISSILE_BATTERY: ["military", "missileBatteries"], BUILD_AIR_DEFENSE_BATTERY: ["military", "airDefenseBatteries"],
  BUILD_STEALTH_BOMBER: ["military", "stealthBombers"], RECRUIT_SPECIAL_OPS: ["military", "specialOps"],
  BUILD_NUCLEAR_SUB: ["military", "nuclearSubs"],
  BUILD_ESPIONAGE_SATELLITE: ["specialWeapons", "espionageSatellites"], BUILD_NUKE: ["specialWeapons", "nukes"], BUILD_FUSION_NUKE: ["specialWeapons", "fusionNukes"],
  HIRE_SPIES: ["espionage", "spies"], HIRE_COUNTER_INTEL: ["espionage", "counterIntel"],
  HIRE_DOUBLEGANGER: ["protection", "doublegangers"], BUILD_SECRET_BUNKER: ["protection", "bunkers"],
  HIRE_NINJA_BODYGUARDS: ["protection", "ninjaBodyguards"],
  DEMOLISH_FARM: ["economy", "farms"], DEMOLISH_FACTORY: ["economy", "factories"],
  DEMOLISH_ROBOT_FACTORY: ["economy", "robotFactories"], DEMOLISH_BANK: ["economy", "banks"],
  DEMOLISH_NUCLEAR_SUB: ["military", "nuclearSubs"],
  DEMOLISH_AIR_DEFENSE_BATTERY: ["military", "airDefenseBatteries"],
};

/** Industry the farms feed, e.g. "13/36"; over capacity means the extra runs at half output. */
function fedText(e) {
  if (e.industryCapacity == null) return "–";
  const industry = (e.factories ?? 0) + (e.robotFactories ?? 0);
  return `${industry}/${e.industryCapacity}${industry > e.industryCapacity ? " !" : ""}`;
}

const UPKEEP_RULE = "Troops cost upkeep every tick. If your treasury runs dry, some of them desert.";
const AGENT_UPKEEP_RULE = "Each one costs $50 upkeep every tick. If your treasury runs dry, some of them quit.";

const FOOD_RULE = "Each farm feeds 3 factories or robot factories. Any beyond that earn only half.";

/** Extra warnings shown in the dialog, from the game rules. */
const WARNINGS = {
  ASSASSINATE_LEADER: `Only possible if the target's popularity is below ${VULNERABLE_BELOW}%, and the lower it is, `
    + `the better your odds: your spies' chance is multiplied by 1 − popularity/${VULNERABLE_BELOW + 1} `
    + `(full odds at 0%, about 1/13 of them at ${VULNERABLE_BELOW - 1}%). You pay either way.`,
  BUILD_MONUMENT: "Your people settle at 50% popularity, plus 5 per monument (75% with five). Above that, unrest pulls you down; "
    + "below it, each monument lifts you 1 point every 20 minutes. The last stretch to 100% still takes parades and feasts. "
    + "Takes no land, but battles, cyber attacks, nukes and enemy spies can bring it down.",
  BUILD_EARLY_WARNING_RADAR: "Each radar makes nukes launched at you land 1 minute later and attacks 30 seconds later, "
    + "so you have longer to build defences. At most two, takes no land. Fragile: battles, cyber attacks and nukes "
    + "easily knock it out, so it may not last until the next strike.",
  TOPPLE_MONUMENT: "Pulls down one of their monuments: their popularity rests lower, and they lose 3 popularity at once.",
  POINT_SATELLITE: "Each satellite watches two rivals. Changing orbit takes a while and uses up the slot on the way. "
    + "Stop watching a nation to free its slot at once.",
  LAUNCH_ASAT: "Everyone sees the launch and you lose 2 popularity. When it arrives it destroys one satellite 90% of the time, "
    + "if it gets past their ICBM/nuke defence batteries (each takes a 10% shot at it). A nation that loses a satellite loses sight of the rivals it watched last. "
    + "One missile per nation at a time.",
  INFILTRATE_SPACE_PROGRAM: "The better your odds, the tighter the part count, and the likelier you learn what they are building now. "
    + "A finished ship is always spotted. A spy satellite sharpens the report. Allowed under an Espionage Convention.",
  SPECIAL_WEAPON_ATTACK: "Warheads take 2 minutes to arrive (1 more per early warning radar the target has), and the target is warned: defences they build meanwhile still count. "
    + "Every nation loses popularity when a nuke lands, you most of all; if every warhead is shot down, only you lose popularity. "
    + "Secret bunkers soften the blow for the nations that have them. "
    + "Each warhead that lands kills 35% of the target's infantry, tanks, spies and secret police (half that of stealth bombers "
    + "and special ops), and wrecks buildings.",
  BUILD_SECRET_BUNKER: "Shelters your people when nukes fly: each bunker spares you 20% of the popularity you would lose to a strike "
    + "(on you, or the drop every nation takes), up to 80% with four. It does not soften the penalty for launching one yourself. "
    + "Each strike that lands on you destroys one of your bunkers; strikes on others leave yours standing.",
  THERMONUCLEAR_STRIKE: "Warheads take 2 minutes to arrive (1 more per early warning radar the target has), and the target is warned. An H-bomb shakes the world harder than fission: everyone loses more popularity, you most of all (only you, if every warhead is shot down). Secret bunkers soften the blow. "
    + "Each warhead that lands kills 85% of the target's infantry, tanks, spies and secret police (half that of stealth bombers "
    + "and special ops), and wrecks buildings.",
  ATTACK: "Choose how much of your army to send: only that share fights and can be lost, the rest stays home, and armies "
    + "still marching hold their share, so you can attack several nations at once. Everyone sees it coming: the attack lands after a delay (30 seconds more per early warning radar the target has). One attack per nation at a time.",
  DECLARE_WAR: "Declaring war costs you popularity.",
  DECLARE_PEACE: "Only possible with a nation you are at war with. If the two of you fought (a battle or a nuclear "
    + "strike) since war was declared, making peace raises your popularity a little, and ending a war of 10 minutes "
    + "or more earns a palace improvement. A war never fought earns nothing.",
  SEND_MONEY: "Up to $150,000 at a time, and one gift every 10 minutes, whoever gets it. "
    + "Gifts of $10,000 or more raise your popularity, less each time (like parades).",
  TRANSFER_TECHNOLOGY: "The target gains one level, if it is still behind you when your scientists arrive. "
    + "Costs 40% of what your level cost to research and takes half its time. Not with a nation you are at war with. "
    + "Nuclear techs make world news.",
  HOLD_ELECTION: "Resets your parade bonus, but freezes all non-military actions for a while.",
  HOLD_PARADE: "Each parade adds less than the last; crowds slowly recover over time. One parade every 3 minutes.",
  HOLD_FEAST: "Costs the minimum plus 5% of your treasury, so it stings rich and poor alike. One feast every 10 minutes.",
  PRAISE_LEADER: "You can praise one leader every 10 minutes, whoever it is.",
  SET_DEFCON: "Pure posture: the whole world sees your new level, here and on the big screen, but nothing else changes. "
    + "5 is peacetime; 1 means nuclear war is imminent.",
  BUILD_BANK: "Each bank also earns 0.05% interest a minute on the cash in your treasury: "
    + "with 10 banks, $500,000 saved earns $2,500 a minute. Interest pays at most $25,000 a minute. "
    + "Central Banking boosts the income, not the interest.",
  RESEARCH_IMPERIAL_CULT: "You gain no popularity when it completes: parades, feasts and the rest simply stop at the higher ceiling. "
    + "Unrest still pulls you down above your rest point, fastest above 75%.",
  RECLAIM_LAND: "Each reclaimed plot is one more building slot for good; it doesn't use up a plot itself. Twenty at most.",
  BUILD_RESEARCH_LAB: "Each lab runs one more research project at a time and makes research 7.5% faster. The 2nd costs $75k, then $150k, $300k and $600k for the 5th.",
  DEMOLISH_FARM: "Torn down at once, with no refund. The land is free to build on. " + FOOD_RULE,
  BUILD_FACTORY: FOOD_RULE,
  BUILD_ROBOT_FACTORY: FOOD_RULE,
  BUILD_FARM: FOOD_RULE,
  RECRUIT_INFANTRY: UPKEEP_RULE,
  RECRUIT_TANK: UPKEEP_RULE,
  BUILD_STEALTH_BOMBER: UPKEEP_RULE,
  RECRUIT_SPECIAL_OPS: UPKEEP_RULE,
  HIRE_SPIES: AGENT_UPKEEP_RULE,
  HIRE_COUNTER_INTEL: AGENT_UPKEEP_RULE,
  BUILD_NUCLEAR_SUB: "One per nation. It never fights: attacks and nukes can't find it, and it doesn't defend you. "
    + "Its only use comes if your nation falls: for 10 minutes after (until its food runs out) you can still launch "
    + "up to 2 of your fission or fusion warheads at anyone, from your defeat screen, at the usual price. "
    + "Keep warheads and cash in hand for it. It is never lost, but its upkeep is steep and runs every tick.",
  RESEARCH_NUCLEAR_SUBMARINES: "Unlocks the nuclear submarine: a last strike from beyond the grave. "
    + "Needs the fission program.",
  DEMOLISH_FACTORY: "Torn down at once, with no refund. The land is free to build on.",
  DEMOLISH_ROBOT_FACTORY: "Torn down at once, with no refund. The land is free to build on.",
  DEMOLISH_BANK: "Torn down at once, with no refund. The land is free to build on.",
  DEMOLISH_NUCLEAR_SUB: "Scrapped at once, with no refund. Its steep upkeep stops, but so does your last strike: "
    + "if your nation falls, there is no sub left to launch from. You can build a new one later.",
  DEMOLISH_AIR_DEFENSE_BATTERY: "Torn down at once, with no refund. The land is free to build on, but each battery "
    + "gone is one less shot at incoming warheads.",
};

/** Spy operations: they need agents, and a failure can cost spies. */
const COVERT = new Set([
  "PERFORM_CYBER_ATTACK", "PERFORM_SABOTAGE", "PERFORM_HEIST", "STEAL_TECHNOLOGY",
  "GATHER_INTELLIGENCE", "INFILTRATE_SPACE_PROGRAM", "ASSASSINATE_LEADER", "VANDALIZE_PALACE", "STOKE_INSURGENCY", "TOPPLE_MONUMENT",
]);
const SPY_RISK = "If it fails, some of the spies you send may be caught, and the target may learn who sent them. "
  + "More spies mean better odds, but more to lose. Spies you send are busy until the operation ends; the rest can "
  + "run other operations at once, though never the same one against the same nation twice.";
const spyCount = (me) => me.espionage?.spies ?? 0;
/** Spies not already sent on an operation that is still under way. */
const freeSpies = (me) => Math.max(0, spyCount(me) - (me.espionage?.spiesOnOperations ?? 0));
/** Percentage of the army not already marching on an attack. */
const freeArmy = (me) => Math.max(0, 100 - (me.military?.armyShareOnAttacks ?? 0));
/** Actions whose quantity is what they send (spies, a share of the army), not how many are bought: priced once. */
const sendsForces = (type) => COVERT.has(type) || type === "ATTACK";

const actionLabel = (type) =>
  LABELS[type] || (type === "SPACE_LAUNCH" ? "LAUNCH TO MARS" : type.startsWith("RESEARCH_") ? researchName(type)
    : type.replace(/^SPACE_/, "").replaceAll("_", " "));
const titleCase = (s) => s.toLowerCase().replace(/\b\w/g, (c) => c.toUpperCase());
const isDemolish = (def) => def.actionType.startsWith("DEMOLISH_");
const uiGroup = (def) =>
  def.actionType === "ATTACK" ? "ARMY"
    : isStrike(def.actionType) ? "SPECIAL_WEAPONS"
      : isDemolish(def) ? "DEMOLITION" : def.category;
/** The server lets military actions through an election freeze. */
const isMilitary = (def) =>
  def.category === "ARMY" || def.actionType === "ATTACK" || isStrike(def.actionType);
const takesQuantity = (def) => def.actionType !== "BUILD_RESEARCH_LAB"   // labs: one at a time, each dearer
  && (def.actionType in OWNED || def.actionType === "SEND_MONEY" || def.actionType === "SET_DEFCON"
    || isStrike(def.actionType) || sendsForces(def.actionType));
/** Whether the price is per unit of quantity (builds, warheads) rather than once (spies, an army sent, a DEFCON level). */
const pricedPerUnit = (def) => takesQuantity(def) && !sendsForces(def.actionType) && def.actionType !== "SET_DEFCON";

/** A nation's DEFCON badge: 5 (peacetime, blue) to 1 (war is imminent, flashing). */
function defconBadge(level) {
  const n = level ?? 5;
  const badge = el("span", `defcon d${n}`, `DEFCON ${n}`);
  badge.title = DEFCON_MEANING[n] || "";
  return badge;
}
const DEFCON_MEANING = { 1: "Nuclear war is imminent", 2: "Armed forces ready to deploy", 3: "Air force ready to mobilise",
  4: "Intelligence watch stepped up", 5: "Peacetime readiness" };
/** What a project really takes: the game's speed, and for research (and sharing tech) the labs' speed-up. */
const actionMs = (def) => realMs(def.durationMillis) * eventTimeFactor(def)
  * (def.category === "RESEARCH" || def.actionType === "TRANSFER_TECHNOLOGY"
    ? (game.me?.economy?.researchTimeFactor || 1) : 1);
/** A research lab's price depends on how many the nation has; the catalog shows the first. */
const labCost = () => game.me?.economy?.nextResearchLabCost ?? null;
const ownedCount = (me, type) => (OWNED[type] ? me[OWNED[type][0]]?.[OWNED[type][1]] ?? 0 : null);
/** How many of an action with a per-game cap you have had this game (lost ones included); null if not tracked. */
const HIRED = { HIRE_DOUBLEGANGER: ["protection", "doublegangersHired"] };
const takenThisGame = (me, type) => (HIRED[type] ? me[HIRED[type][0]]?.[HIRED[type][1]] ?? 0 : null);
/** What is left of an action's per-game cap; Infinity when it has none. */
const leftThisGame = (me, def) =>
  (def.maxPerGame != null && takenThisGame(me, def.actionType) != null
    ? Math.max(0, def.maxPerGame - takenThisGame(me, def.actionType)) : Infinity);

const ROMAN = ["", "I", "II", "III", "IV", "V"];
/** Your level in a tech (0 = not researched). */
const techLevel = (me, type) => me.researchLevels?.[type] ?? ((me.research || []).includes(type) ? 1 : 0);
/** " II" for a leveled tech, "" for a one-off unlock. */
const levelSuffix = (type, level) => {
  const def = state.actions.find((a) => a.actionType === type);
  return (def?.maxLevel || 1) > 1 ? ` ${ROMAN[level] || level}` : "";
};
/** "CRYPTOGRAPHY II" for leveled techs, plain name for one-off unlocks. */
const techLabel = (type, level) => researchName(type) + levelSuffix(type, level);
/** The action as it applies to you now: research carries its next level's cost and time. */
function forMe(def, me) {
  if (def.category !== "RESEARCH" || !def.levelCosts?.length) return def;
  const level = techLevel(me, def.actionType);
  const next = Math.min(level + 1, def.levelCosts.length);
  return { ...def, costCash: def.levelCosts[next - 1], durationMillis: def.levelDurationsMillis[next - 1], level, nextLevel: next };
}

/** Techs you could share: everything you have researched, with your level. */
const sharableTechs = (me) => state.actions.filter((a) => a.category === "RESEARCH" && techLevel(me, a.actionType) > 0);
/** Transfer technology as it applies to sharing `tech`: a share of your level's research cost and time. */
function transferFor(def, me, tech) {
  const techDef = tech && actionDef(tech);
  if (!techDef) return { ...def, tech: null };
  const level = techLevel(me, tech);
  const at = (list, base) => (list?.length ? list[Math.min(level, list.length) - 1] : base);
  return {
    ...def,
    tech,
    costCash: Math.round(at(techDef.levelCosts, techDef.costCash) * (def.researchCostShare ?? 1)),
    durationMillis: Math.round(at(techDef.levelDurationsMillis, techDef.durationMillis) * (def.researchTimeShare ?? 1)),
  };
}

/** The most one gift may be (game.popularity.send-money-max-amount). */
const SEND_MONEY_MAX = 150000;

/** "$15,000", "Free", or "up to $150K" for sending money. */
const costLabel = (def) =>
  def.actionType === "SEND_MONEY" ? "up to $150K"
    // Priced from the tech shared (and not by world events, which price by category).
    : def.actionType === "TRANSFER_TECHNOLOGY" ? (def.tech ? fmtCash(def.costCash) : "By tech")
    : def.actionType === "HOLD_FEAST" ? `${fmtCash(def.costCash)} + 5%`   // plus a share of the treasury
    : def.actionType === "BUILD_RESEARCH_LAB" ? (labCost() === null ? "Max" : fmtCash(labCost()))
      : def.costCash > 0 ? fmtCash(Math.round(def.costCash * eventPriceFactor(def))) : "Free";

function fmtDuration(ms) {
  if (ms <= 0) return "Instant";
  const s = Math.ceil(ms / 1000);
  return s < 60 ? `${s}s` : `${Math.floor(s / 60)}m ${String(s % 60).padStart(2, "0")}s`;
}

/** Why an action can't be taken right now, or null. The server enforces all of this too. */
function blockReason(def, me, info) {
  const p = me.player;
  const research = me.research || [];
  if (p.eliminated) return "Your government has fallen";
  def = forMe(def, me);
  if (def.category === "RESEARCH" && techLevel(me, def.actionType) >= (def.maxLevel || 1)) {
    return (def.maxLevel || 1) > 1 ? "Max level" : "Researched";
  }
  if (def.category === "RESEARCH" && pendingOf(def.actionType).length) return "Research under way";
  const labs = me.economy?.researchLabs || 1;
  if (def.category === "RESEARCH" && pending.filter((p) => p.actionType.startsWith("RESEARCH_")).length >= labs) {
    return labs === 1 ? "Lab busy: build another to run more" : `All ${labs} labs busy`;
  }
  if (def.actionType === "BUILD_RESEARCH_LAB" && labCost() === null) return "Five labs: the most a nation can run";
  if (def.actionType === "BUILD_RESEARCH_LAB" && p.cash < labCost()) return "Not enough cash";
  if (def.requiredResearch && !research.includes(def.requiredResearch)) {
    return `Needs ${titleCase(researchName(def.requiredResearch))}`;
  }
  if (leftThisGame(me, def) === 0) return `All ${def.maxPerGame} used this game`;
  if (def.maxTotal != null && ownedCount(me, def.actionType) >= def.maxTotal) return `Maximum of ${def.maxTotal} reached`;
  if (isStrike(def.actionType) && !(warheadsFor(me, def.actionType) > 0)) return "No warheads built";
  if (isStrike(def.actionType)) {
    const selfDestruct = strikeSelfDestructs(me, def.actionType);
    if (selfDestruct) return selfDestruct;
  }
  if (def.actionType === "DECLARE_PEACE" && !(me.relations || []).some((r) => r.status === "WAR")) return "Not at war";
  if (def.actionType === "SPACE_LAUNCH") {
    const parts = me.spaceProgram || [];
    if (!SPACE_PARTS.every((part) => parts.includes(part))) return "Needs the whole ship";
  } else if (def.category === "SPACE") {
    const built = me.spaceProgram || [];
    if (built.includes(def.actionType)) return "Built";
    if (pendingOf(def.actionType).length) return "Under construction";
    if (def.requiresBuilt && !built.includes(def.requiresBuilt)) return `Needs ${titleCase(actionLabel(def.requiresBuilt))}`;
    if (pending.some((p) => p.actionType.startsWith("SPACE_"))) return "Engineers busy";
  }
  if (def.actionType === "HOLD_PARADE") {
    if (p.paradesLeft === 0) return "Hold an election first";
    const ticksLeft = (p.paradeReadyAtTick ?? 0) - info.currentTick;
    if (ticksLeft > 0) return `Next parade in ${fmtDuration(ticksLeft * (info.tickDurationMillis || 5000))}`;
    if (p.nextParadeGain === 0) return "Crowds are tired";
  }
  if (COVERT.has(def.actionType) && spyCount(me) === 0) return "Needs spies";
  if (COVERT.has(def.actionType) && freeSpies(me) === 0) return "All spies busy";
  if (def.actionType === "ATTACK" && freeArmy(me) === 0) return "Whole army on the march";
  if (def.actionType === "TRANSFER_TECHNOLOGY" && !sharableTechs(me).length) return "Research something first";
  if (p.frozenUntilTick > info.currentTick && !isMilitary(def)) return "Frozen by the election";
  const banned = unBan(def.actionType) || eventBan(def.actionType);
  if (banned) return banned;
  if (usesLand(def) && freeLand(me) === 0) return "No free land";
  if (isDemolish(def) && ownedCount(me, def.actionType) === 0) return "Nothing to demolish";
  if (def.actionType !== "SEND_MONEY" && p.cash < Math.round(def.costCash * eventPriceFactor(def))) return "Not enough cash";
  return null;
}

const actionRows = new Map();   // actionType → { btn, meta }

function savedGroups() {
  try { return JSON.parse(localStorage.getItem(GROUPS_KEY)) || ["ECONOMY"]; } catch { return ["ECONOMY"]; }
}

/** Builds the grouped action list once; later polls only update each row. */
function buildActionGroups() {
  const open = new Set(savedGroups());
  const chevron = '<svg class="chev" viewBox="0 0 8 8" aria-hidden="true"><path d="M2 1h1v1H2zM3 2h1v1H3zM4 3h1v2H4zM3 5h1v1H3zM2 6h1v1H2z"/></svg>';
  const icon = (key) => `<svg class="gicon" viewBox="0 0 8 8" aria-hidden="true"><path d="${GROUP_ICONS[key] || ""}"/></svg>`;
  const groups = GROUPS.map(([key, title]) => {
    const defs = state.actions.filter((d) => uiGroup(d) === key);
    if (!defs.length) return null;
    const details = el("details", "group");
    details.open = open.has(key);
    details.addEventListener("toggle", () => {
      const now = new Set(savedGroups());
      if (details.open) now.add(key); else now.delete(key);
      try { localStorage.setItem(GROUPS_KEY, JSON.stringify([...now])); } catch { /* ignore */ }
    });
    const summary = el("summary", "btn");
    summary.innerHTML = chevron + icon(key);
    summary.append(el("span", "grow", title));
    const rows = el("div", "group-rows");
    if (key === "SPACE") rows.append(el("div", "space-preview"));
    for (const [section, sectionDefs] of groupSections(key, defs)) {
      if (section) rows.append(el("div", "group-sub hd", section));
      for (const def of sectionDefs) {
        const btn = el("button", "action");
        btn.type = "button";
        const top = el("span", "top");
        const cost = el("span", "cost", costLabel(def));
        top.append(el("span", "name", actionLabel(def.actionType)), cost);
        const meta = el("span", "meta");
        btn.append(top, meta);
        // Alliance actions need a name or an alliance: they are done from the World tab's alliances window.
        btn.addEventListener("click", () => (ALLIANCE_ACTIONS.has(def.actionType) ? showAlliances() : openSheet(def.actionType, btn)));
        rows.append(btn);
        actionRows.set(def.actionType, { btn, meta, cost });
      }
    }
    details.append(summary, rows);
    return details;
  }).filter(Boolean);
  $("actionGroups").replaceChildren(...groups);
}

let missionSig = "";

/** The secret spaceship: large on the Nation tab, small atop the Space program group. */
function renderMission(me) {
  const built = me.spaceProgram;
  if (!built) return;
  const sig = JSON.stringify(built);
  if (sig === missionSig) return;
  missionSig = sig;
  const total = SPACE_PARTS.length;
  $("missionTitle").textContent = built.length === total ? "MARS MISSION · READY FOR LAUNCH" : `MARS MISSION ${built.length}/${total}`;
  // Each placement gets its own drawing: gradient ids must be unique on the page.
  $("missionScene").innerHTML = spaceshipArt(built);
  const preview = document.querySelector(".space-preview");
  if (preview) preview.innerHTML = spaceshipArt(built);
}

function renderActions(me, info) {
  if (!state.actions.length) return;
  if (!actionRows.size) { buildActionGroups(); missionSig = ""; }
  renderMission(me);
  for (const base of state.actions) {
    const row = actionRows.get(base.actionType);
    if (!row) continue;
    const def = forMe(base, me);
    const reason = blockReason(base, me, info);
    const done = reason === "Researched" || reason === "Max level" || reason === "Built";
    row.btn.disabled = !!reason;
    row.btn.classList.toggle("done", done);
    row.cost.textContent = done ? "" : costLabel(def);
    const busyCount = sendsForces(def.actionType) ? pendingOf(def.actionType).length
      : pendingOf(def.actionType).reduce((n, p) => n + p.quantity, 0);
    const levelNote = (def.maxLevel || 1) > 1 ? `Level ${def.level}/${def.maxLevel} · ` : "";
    const time = def.actionType === "TRANSFER_TECHNOLOGY" ? "" : `${fmtDuration(actionMs(def))} · `;   // by tech
    let text = `${levelNote}${reason || `${time}${def.description || ""}`}`;
    if (busyCount && !reason) text = `${busyCount} under way · ${text}`;
    row.meta.textContent = text;
  }
}

// ---------------------------------------------------------------------
// Actions: under-way markers (kept per device; the server has no list of them)
// ---------------------------------------------------------------------

const PENDING_KEY = "xmas.pending";
let pending = [];   // { actionType, quantity, targetId, targetName, completesAt (ms, server clock), pausedAtOrder, baseline }

const pendingTicker = makePoller(renderPending, 1000);
pollers.push(pendingTicker);

const serverNow = () => Date.now() + (state.clockSkew || 0);
const pendingOf = (type) => pending.filter((p) => p.actionType === type);

/** Real time the game has spent paused (ms); it keeps growing between polls while a pause is under way. */
function pausedMillis() {
  const info = game.info;
  if (!info) return 0;
  const base = info.pausedMillis || 0;
  return info.status === "PAUSED" ? base + Math.max(0, Date.now() - (game.infoAt || Date.now())) : base;
}
/** When an action lands: the server pushes timers back by every pause since it was ordered, so countdowns stand still. */
const dueAt = (p) => p.completesAt + pausedMillis() - (p.pausedAtOrder ?? pausedMillis());

/** Actions the server allows only one of per target at a time: attacks, and each spy operation on its own. */
const slotOf = (type) => (COVERT.has(type) || type === "ATTACK" ? type : null);
const underWayAgainst = (type, targetId) => {
  const slot = slotOf(type);
  return slot != null && pending.some((p) =>
    slotOf(p.actionType) === slot && p.targetId === targetId && serverNow() < dueAt(p));
};

function loadPending() {
  try {
    const saved = JSON.parse(localStorage.getItem(PENDING_KEY));
    pending = saved && saved.playerId === state.playerId ? saved.items : [];
  } catch { pending = []; }
}

function savePending() {
  try { localStorage.setItem(PENDING_KEY, JSON.stringify({ playerId: state.playerId, items: pending })); } catch { /* ignore */ }
}

function addPending(def, body, completesAt, targetName) {
  // Builds: the count this batch will be on top of (including batches still in flight).
  const inFlight = pendingOf(def.actionType).reduce((n, p) => n + p.quantity, 0);
  const owned = ownedCount(game.me, def.actionType);
  const baselineLevel = def.category === "RESEARCH" ? techLevel(game.me, def.actionType) : null;
  pending.push({
    actionType: def.actionType,
    quantity: takesQuantity(def) && def.actionType !== "SEND_MONEY" ? body.quantity : 1,
    targetId: body.targetPlayerId,
    researchType: body.researchType,
    baselineLevel,
    targetName,
    completesAt: Date.parse(completesAt),
    pausedAtOrder: pausedMillis(),
    baseline: owned == null ? null : owned + inFlight,
  });
  savePending();
  renderPending();
}

/** Short chip text: "FACTORY ×2 · 4S". */
function pendingText(p, remaining) {
  const label = actionLabel(p.actionType);
  const short = p.actionType in OWNED ? label.replace(/^\S+\s/, "") : label;
  const qty = COVERT.has(p.actionType) ? ` · ${p.quantity} SP${p.quantity === 1 ? "Y" : "IES"}`
    : p.actionType === "ATTACK" ? ` · ${p.quantity}% OF ARMY`
    : p.quantity > 1 ? ` ×${p.quantity}` : "";
  const tech = p.researchType ? ` ${researchName(p.researchType)}` : "";
  const target = p.targetName ? ` → ${p.targetName}` : "";
  const when = remaining > 0 ? fmtDuration(remaining).toUpperCase() : "DUE";
  return `${short}${tech}${qty}${target} · ${when}`;
}

/** True once the latest state shows the action took effect (builds and research only). */
function landed(p) {
  const me = game.me;
  if (!me) return false;
  if (p.baseline != null) return ownedCount(me, p.actionType) >= p.baseline + p.quantity;
  if (p.actionType.startsWith("RESEARCH_")) return techLevel(me, p.actionType) > (p.baselineLevel ?? 0);
  if (p.actionType.startsWith("SPACE_")) return (me.spaceProgram || []).includes(p.actionType);
  return false;
}

function renderPending() {
  // The server resolves due actions on its next tick. Builds and research are retired
  // as soon as the state shows them; anything else after a grace period (the news tells).
  const grace = (game.info?.tickDurationMillis || 5000) + 3000;
  const now = serverNow();
  const before = pending.length;
  pending = pending.filter((p) => {
    if (landed(p)) {
      toast(`${pendingText(p, 0).replace(/ · DUE$/, "")}: ready.`);
      return false;
    }
    return now < dueAt(p) + grace;
  });
  if (pending.length !== before) {
    savePending();
    if (game.me && game.info) renderActions(game.me, game.info);
  }
  $("pendingStrip").replaceChildren(...pending
    .slice().sort((a, b) => dueAt(a) - dueAt(b))
    .map((p) => el("span", "chip", pendingText(p, dueAt(p) - now))));
}

// ---------------------------------------------------------------------
// Actions: dialog (quantity, target, confirm)
// ---------------------------------------------------------------------

const sheet = { def: null, qty: 1, targetId: null, roster: [], opener: null, tech: null, falseFlag: false };

/** COST, TIME and the other facts of the open dialog; redrawn when the tech to share changes. */
function renderFacts() {
  const { def } = sheet;
  const type = def.actionType;
  const me = game.me;
  const facts = [];
  if (type !== "SEND_MONEY") facts.push([pricedPerUnit(def) && !isStrike(type) ? "EACH" : "COST", costLabel(def)]);
  facts.push(["TIME", fmtDuration(actionMs(def))]);
  if (type in OWNED) {
    const n = ownedCount(me, type);
    facts.push(["OWNED", def.maxTotal != null ? `${n}/${def.maxTotal}` : String(n)]);
  }
  if (leftThisGame(me, def) !== Infinity) facts.push(["THIS GAME", `${takenThisGame(me, type)}/${def.maxPerGame}`]);
  if (isStrike(type)) facts.push(["WARHEADS", String(warheadsFor(me, type))]);
  if (type === "HOLD_PARADE" && me.player.nextParadeGain != null) facts.push(["GAIN", `+${me.player.nextParadeGain}%`]);
  if (type === "HOLD_PARADE" && me.player.paradesLeft != null) facts.push(["BEFORE ELECTION", `${me.player.paradesLeft} left`]);
  if ((def.maxLevel || 1) > 1) facts.push(["LEVEL", `${def.level} → ${def.nextLevel} of ${def.maxLevel}`]);
  if (COVERT.has(type)) facts.push(["FREE SPIES", `${freeSpies(me)}/${spyCount(me)}`]);
  if (type === "ATTACK") facts.push(["ARMY FREE", `${freeArmy(me)}%`]);
  if (usesLand(def) && freeLand(me) !== Infinity) facts.push(["FREE LAND", String(freeLand(me))]);
  if (type === "TRANSFER_TECHNOLOGY" && def.tech) facts.push(["YOUR LEVEL", String(techLevel(me, def.tech))]);
  $("sheetFacts").replaceChildren(...facts.map(([k, v]) => {
    const f = el("div", "fact");
    f.append(el("span", "k", k), el("span", "v", v));
    return f;
  }));
}

function openSheet(type, opener, targetId = null) {
  const me = game.me;
  const base = state.actions.find((a) => a.actionType === type);
  if (!base || !me) return;
  const transfer = type === "TRANSFER_TECHNOLOGY";
  const tech = transfer ? (sharableTechs(me)[0]?.actionType ?? null) : null;
  const def = transfer ? transferFor(base, me, tech) : forMe(base, me);
  // Spy operations send every free spy unless told otherwise.
  const defcon = me.player.defcon ?? 5;
  const qty = type === "SEND_MONEY" ? 10000 : type === "SET_DEFCON" ? (defcon === 1 ? 2 : defcon - 1)
    : COVERT.has(type) ? Math.max(1, freeSpies(me))
    : type === "ATTACK" ? Math.max(1, freeArmy(me)) : 1;
  Object.assign(sheet, { def, qty, targetId, roster: [], opener, tech, falseFlag: false });

  $("sheetTitle").textContent = actionLabel(type);
  $("sheetDesc").textContent = def.description || "";

  renderFacts();

  const warning = [WARNINGS[type], COVERT.has(type) ? SPY_RISK : null].filter(Boolean).join(" ");
  $("sheetWarn").hidden = !warning;
  $("sheetWarn").textContent = warning;

  // False flag: caught spies point at random suspects instead of you
  const flaggable = def.falseFlagCostFactor != null;
  $("flagBlock").hidden = !flaggable;
  if (flaggable) {
    const factor = def.falseFlagCostFactor;
    $("flagNote").textContent = `If your spies are caught, the target is told the evidence points to up to four random `
      + `nations (perhaps including you) instead of you. Costs ${factor === 2 ? "double" : `${factor}×`}.`;
    $("flagPresets").replaceChildren(...[["OWN FLAG", false], [`FALSE FLAG ×${factor}`, true]].map(([label, value]) => {
      const b = el("button", "btn", label);
      b.type = "button";
      b.dataset.flag = String(value);
      b.addEventListener("click", () => { sheet.falseFlag = value; updateSheet(); });
      return b;
    }));
  }

  // Technology to share
  $("techBlock").hidden = !transfer;
  if (transfer) {
    $("techSelect").replaceChildren(...sharableTechs(me).map((t) => {
      const option = el("option", null, techLabel(t.actionType, techLevel(me, t.actionType)));
      option.value = t.actionType;
      return option;
    }));
    $("techSelect").value = tech ?? "";
  }

  // Quantity / amount
  $("qtyBlock").hidden = !takesQuantity(def);
  $("qtyLabel").textContent = type === "SEND_MONEY" ? "AMOUNT ($)" : type === "SET_DEFCON" ? "DEFCON LEVEL"
    : isStrike(type) ? "WARHEADS TO LAUNCH"
    : COVERT.has(type) ? "SPIES TO SEND" : type === "ATTACK" ? "ARMY TO SEND (%)" : "QUANTITY";
  const presets = type === "SEND_MONEY"
    ? [["$10K", 10000], ["$50K", 50000], ["$100K", 100000], ["$150K", SEND_MONEY_MAX]]
    : type === "SET_DEFCON" ? [5, 4, 3, 2, 1].map((n) => [String(n), n])
    : COVERT.has(type)   // a share of your free spies
      ? [["25%", "25%"], ["50%", "50%"], ["75%", "75%"], ["100%", "100%"]]
      : type === "ATTACK"   // a share of the whole army, as far as it is free
        ? [["25%", 25], ["50%", 50], ["75%", 75], ["100%", 100]]
        : [["1", 1], ["5", 5], ["10", 10], ["MAX", "max"]];
  $("qtyPresets").classList.toggle("five", presets.length === 5);   // DEFCON's five levels on one row
  $("qtyPresets").replaceChildren(...presets.map(([label, value]) => {
    const b = el("button", "btn", label);
    b.type = "button";
    b.dataset.value = value;
    b.addEventListener("click", () => { sheet.qty = presetQty(value); updateSheet(); });
    return b;
  }));

  // Targets
  $("targetBlock").hidden = !def.targeted;
  $("targetList").replaceChildren(el("p", "dim", "Loading nations…"));
  if (def.targeted) loadTargets();

  $("sheet").hidden = false;
  document.body.classList.add("sheet-open");
  updateSheet();
  $("sheet").querySelector(".gad-btn").focus();
}

function closeSheet() {
  $("sheet").hidden = true;
  document.body.classList.remove("sheet-open");
  sheet.def = null;
  if (sheet.opener && document.contains(sheet.opener)) sheet.opener.focus();
}

/** A quantity preset's value: a number, "max", or a share like "25%" of the most you can send (at least 1). */
function presetQty(value) {
  if (value === "max") return maxQty();
  if (typeof value === "string" && value.endsWith("%")) {
    return Math.max(1, Math.ceil(maxQty() * Number(value.slice(0, -1)) / 100));
  }
  return capToFreeArmy(Number(value));
}

/** An attack's share presets cannot ask for more of the army than is free. */
function capToFreeArmy(n) {
  return sheet.def?.actionType === "ATTACK" ? Math.min(n, maxQty()) : n;
}

/** The most you can do in one go: limited by cash, warheads and caps. */
function maxQty() {
  const { def } = sheet;
  const me = game.me;
  const cash = me.player.cash;
  if (def.actionType === "SEND_MONEY") return Math.max(0, Math.min(cash, SEND_MONEY_MAX));
  if (def.actionType === "SET_DEFCON") return 5;
  if (COVERT.has(def.actionType)) return freeSpies(me);
  if (def.actionType === "ATTACK") return freeArmy(me);
  let max = def.costCash > 0 ? Math.floor(cash / def.costCash) : 999;
  if (isStrike(def.actionType)) max = Math.min(max, warheadsFor(me, def.actionType));
  if (def.maxTotal != null) max = Math.min(max, def.maxTotal - ownedCount(me, def.actionType));
  max = Math.min(max, leftThisGame(me, def));
  if (usesLand(def)) max = Math.min(max, freeLand(me));
  if (isDemolish(def)) max = Math.min(max, ownedCount(me, def.actionType));
  return Math.max(0, max);
}

function sheetTotal() {
  const { def, qty } = sheet;
  if (def.actionType === "SEND_MONEY") return qty;
  const flag = sheet.falseFlag && def.falseFlagCostFactor != null ? def.falseFlagCostFactor : 1;
  return Math.round(def.costCash * (pricedPerUnit(def) ? qty : 1) * flag);
}

function updateSheet() {
  const { def } = sheet;
  if (!def) return;
  const cash = game.me.player.cash;
  const quantity = takesQuantity(def);
  if (quantity) {
    sheet.qty = Math.max(1, Math.floor(Number(sheet.qty) || 1));
    if (document.activeElement !== $("qtyInput")) $("qtyInput").value = sheet.qty;
    for (const b of $("qtyPresets").children) {
      const v = presetQty(b.dataset.value);
      b.classList.toggle("on", v === sheet.qty);
    }
  }
  for (const b of $("flagPresets").children) b.classList.toggle("on", b.dataset.flag === String(sheet.falseFlag));
  const total = sheetTotal();
  $("sheetTotal").textContent = fmtCash(total);
  const left = cash - total;
  $("sheetLeft").textContent = left >= 0 ? `${fmtCash(left)} left after` : "Not enough cash";
  $("sheetLeft").classList.toggle("bad", left < 0);

  let go;
  if (def.actionType === "SEND_MONEY") go = `SEND ${fmtCash(sheet.qty)}`;
  else if (def.actionType === "SET_DEFCON") go = sheet.qty === (game.me.player.defcon ?? 5) ? "ALREADY THERE" : `GO TO DEFCON ${sheet.qty}`;
  else if (COVERT.has(def.actionType)) go = `SEND ${sheet.qty} SP${sheet.qty === 1 ? "Y" : "IES"}`;
  else if (def.actionType === "ATTACK") go = `ATTACK WITH ${sheet.qty}%`;
  else if (quantity) go = `${actionLabel(def.actionType).split(" ")[0]} ×${sheet.qty}`;
  else go = actionLabel(def.actionType).length <= 16 ? actionLabel(def.actionType) : "CONFIRM";

  const busyTarget = def.targeted && underWayAgainst(def.actionType, sheet.targetId);
  const noTech = def.actionType === "TRANSFER_TECHNOLOGY" && !sheet.tech;
  // Popularity can fall while the sheet is open, so check again here and not only on the action list.
  const selfDestruct = isStrike(def.actionType) && strikeSelfDestructs(game.me, def.actionType);
  if (busyTarget) go = "UNDER WAY";
  if (selfDestruct) go = "TOO UNPOPULAR";
  $("sheetGo").textContent = go;
  if (selfDestruct) {
    $("sheetLeft").textContent = selfDestruct;
    $("sheetLeft").classList.add("bad");
  }

  // A gift is checked against the cap only: the cash check (left < 0) covers the rest.
  const overCap = quantity && (def.actionType === "SEND_MONEY" ? sheet.qty > SEND_MONEY_MAX : sheet.qty > maxQty());
  if (overCap && def.actionType === "SEND_MONEY") {
    $("sheetLeft").textContent = `At most ${fmtCash(SEND_MONEY_MAX)} at a time`;
    $("sheetLeft").classList.add("bad");
  }
  const sameDefcon = def.actionType === "SET_DEFCON" && sheet.qty === (game.me.player.defcon ?? 5);
  $("sheetGo").disabled = left < 0 || overCap || busyTarget || noTech || !!selfDestruct || sameDefcon
    || (def.targeted && !sheet.targetId);
}

async function loadTargets() {
  const forType = sheet.def.actionType;
  try {
    const roster = await api("GET", `/games/${state.gameId}/players`);
    if (!sheet.def || sheet.def.actionType !== forType) return;   // dialog changed meanwhile
    sheet.roster = roster;
    renderTargets();
  } catch (e) {
    $("targetList").replaceChildren(el("p", "dim", "Could not load nations."));
    toastError(e);
  }
}

function renderTargets() {
  const relations = new Map((game.me.relations || []).map((r) => [r.otherPlayerId, r.status]));
  const targets = sheet.roster
    .filter((p) => p.id !== state.playerId && !p.admin && !p.eliminated)
    // War and peace only make sense against the opposite relation.
    .filter((p) => sheet.def.actionType !== "DECLARE_PEACE" || relations.get(p.id) === "WAR")
    .filter((p) => sheet.def.actionType !== "DECLARE_WAR" || relations.get(p.id) !== "WAR")
    .filter((p) => sheet.def.actionType !== "TRANSFER_TECHNOLOGY" || relations.get(p.id) !== "WAR")
    .sort((a, b) => formatNation(a.nation).localeCompare(formatNation(b.nation)));
  if (!targets.length) {
    $("targetList").replaceChildren(el("p", "dim", "No other nations to target."));
    return;
  }
  $("targetList").replaceChildren(...targets.map((p) => {
    const row = el("label", `target${stanceClass(p.id)}`);
    const radio = el("input");
    radio.type = "radio";
    radio.name = "target";
    radio.value = p.id;
    radio.checked = p.id === sheet.targetId;
    radio.addEventListener("change", () => { sheet.targetId = p.id; updateSheet(); });

    const flag = el("span", "flag");
    flag.dataset.nation = p.nation;
    flag.setAttribute("aria-hidden", "true");
    const who = el("span", "who");
    who.append(el("span", "hd", displayNation(p)), el("span", "user", p.username));
    row.append(radio, flag, who);

    const rel = relations.get(p.id);
    if (rel) row.append(el("span", `tag ${rel === "WAR" ? "bad" : "good"}`, rel));
    if (p.popularity < VULNERABLE_BELOW) row.append(el("span", "tag bad", "WEAK"));
    const bar = el("span", "minibar");
    const fill = el("span", popLevel(p.popularity));
    fill.style.width = `${Math.min(100, p.popularity)}%`;
    bar.append(fill);
    row.append(bar, el("span", "pct", `${p.popularity}%`));
    return row;
  }));
}

async function submitSheet() {
  const { def } = sheet;
  if (!def) return;
  const body = { gameId: state.gameId, actionType: def.actionType };
  if (def.targeted) body.targetPlayerId = sheet.targetId;
  if (takesQuantity(def)) body.quantity = sheet.qty;
  if (def.actionType === "TRANSFER_TECHNOLOGY") body.researchType = sheet.tech;
  if (sheet.falseFlag && def.falseFlagCostFactor != null) body.falseFlag = true;
  const target = sheet.roster.find((p) => p.id === sheet.targetId);
  const targetName = target ? formatNation(target.nation) : null;

  await busy([$("sheetGo")], async () => {
    try {
      const result = await api("POST", "/actions", body);
      const label = actionLabel(def.actionType);
      closeSheet();
      if (result.completedImmediately) {
        toast(def.targeted ? `${label} → ${targetName}: done. Watch the news.` : `${label}: done.`);
      } else {
        addPending(def, body, result.completesAt, targetName);
        const wait = Date.parse(result.completesAt) - serverNow();
        toast(`${label}: under way, ready in ${fmtDuration(wait)}.`);
      }
      gamePoller.now();
    } catch (e) {
      toastError(e);
    }
  });
}

function initSheet() {
  for (const node of document.querySelectorAll("#sheet [data-close]")) node.addEventListener("click", closeSheet);
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && !$("sheet").hidden) closeSheet();
  });
  $("qtyInput").addEventListener("input", () => {
    const digits = $("qtyInput").value.replace(/\D/g, "");
    $("qtyInput").value = digits;
    if (digits) { sheet.qty = Number(digits); updateSheet(); }
  });
  $("qtyInput").addEventListener("blur", updateSheet);
  const step = () => (sheet.def?.actionType === "SEND_MONEY" ? 10000 : 1);
  $("qtyMinus").addEventListener("click", () => { sheet.qty = Math.max(1, sheet.qty - step()); updateSheet(); });
  $("qtyPlus").addEventListener("click", () => { sheet.qty += step(); updateSheet(); });
  $("sheetGo").addEventListener("click", submitSheet);
  $("techSelect").addEventListener("change", () => {
    if (sheet.def?.actionType !== "TRANSFER_TECHNOLOGY") return;
    sheet.tech = $("techSelect").value || null;
    sheet.def = transferFor(actionDef("TRANSFER_TECHNOLOGY"), game.me, sheet.tech);
    renderFacts();
    updateSheet();
  });
}

// ---------------------------------------------------------------------
// News
// ---------------------------------------------------------------------

const NEWS_SEEN_KEY = "xmas.newsSeen";
const NEWS_LIMIT = 50;

const news = {
  events: [],
  filter: "all",
  seen: 0,            // newest gameTime (ms) the player has looked at
  openedMark: null,   // `seen` as it was when the tab was opened: newer items get NEW
  loaded: false,
  signature: "",
};

const NEWS_TAGS = { ATTACK: ["ATTACK", "bad"], ESPIONAGE: ["SPY", "warn"], DIPLOMACY: ["DIPLO", ""], UN: ["UN", "accent"], WORLD: ["WORLD", "warn"], GAME_STARTED: ["GAME", "accent"] };
const INTEL_RE = /^INTEL on (.+?) \((\d+)% confidence\) — Army: (.+?)\. Economy: (.+?)\. Tech detected: (.+?)\.$/s;
/** An Infiltrate Space Program report (only ever your own). */
const SPACE_INTEL_RE = /^SPACE INTEL on /;
const evTime = (ev) => Date.parse(ev.gameTime);
/** Unread = newer than the last look, not counting echoes of your own public moves. */
const isUnreadAfter = (ev, mark) => evTime(ev) > mark
  && !(ev.actorPlayerId === state.playerId && ev.visibility !== "ACTOR_ONLY");
/** Short labels for the intel report, matching the Nation tab. */
const INTEL_LABELS = {
  "stealth bombers": "Bombers", "special ops": "Spec. ops", "nuke defence": "Nuke def.", "air defense": "Nuke def.",
  "defensive drone units": "Drones", "missile batteries": "Drones", "robot factories": "Robot fac.",
};
const involvesMe = (ev) => ev.actorPlayerId === state.playerId || ev.targetPlayerId === state.playerId;

function newsTag(ev) {
  if (SPACE_INTEL_RE.test(ev.headline)) return ["MARS", "good"];
  if (INTEL_RE.test(ev.headline)) return ["INTEL", "good"];
  if (/nuclear|warhead/i.test(ev.headline)) return ["NUKE", "bad"];
  if (/palace/i.test(ev.headline)) return ["PALACE", "accent"];
  return NEWS_TAGS[ev.type] || [ev.type, ""];
}

const NEWS_FILTERS = {
  all: () => true,
  me: involvesMe,
  war: (ev) => ev.type === "ATTACK" || /nuclear|warhead/i.test(ev.headline),
  spy: (ev) => ev.type === "ESPIONAGE",
  diplo: (ev) => ev.type === "DIPLOMACY" || ev.type === "UN",
};

/** Makes server text read nicely: nation and research codes, dollar amounts. */
function tidy(text) {
  return text
    .replace(/\bRESEARCH_[A-Z_]+\b/g, (m) => titleCase(researchName(m)))
    .replace(/\b(NORTH_KOREA|SOUTH_AFRICA|SAUDI_ARABIA)\b/g, (m) => m.replace("_", " "))
    .replace(/\$(\d{4,})/g, (_, n) => fmtCash(Number(n)));
}

/** The tick an event happened on, from its game time. */
function eventTick(ev) {
  const info = game.info;
  if (!info) return null;
  const ticksAgo = Math.round((Date.parse(info.gameTime) - evTime(ev)) / info.tickDurationMillis);
  return Math.max(0, info.currentTick - ticksAgo);
}

/** Text with the player's own nation picked out. */
function withMyNation(text) {
  const mine = formatNation(game.me?.player.nation);
  const span = el("span");
  if (!mine) { span.textContent = text; return span; }
  text.split(mine).forEach((part, i) => {
    if (i) span.append(el("strong", "", mine));
    span.append(part);
  });
  return span;
}

function intelBlock(match) {
  const [, nation, confidence, army, economy, tech] = match;
  const box = el("div", "intel");
  const rows = (list) => list.split(", ").map((item) => {
    const m = item.match(/^(.*) (\d+)-(\d+)$/);
    const row = el("div", "row");
    const value = m ? (m[2] === m[3] ? m[2] : `${m[2]}–${m[3]}`) : "";
    const label = m ? INTEL_LABELS[m[1]] || titleCase(m[1]) : item;
    row.append(el("span", "k", label), el("span", "", value));
    return row;
  });
  box.append(el("span", "sub", "ARMY"), ...rows(army), el("span", "sub", "ECONOMY"), ...rows(economy));
  const techLine = el("div", "full");
  techLine.append(el("span", "k dim", "Tech: "), tech === "none" ? "none detected" : tech);
  box.append(el("span", "sub", "TECHNOLOGY"), techLine);
  const intro = el("p", "news-text", `Recon on ${nation}: ${confidence}% confidence.`);
  return [intro, box];
}

function newsItem(ev) {
  const item = el("article", "news-item");
  const head = el("div", "news-head");
  const [tagText, tagKind] = newsTag(ev);
  head.append(el("span", `tag ${tagKind}`, tagText));
  const tick = eventTick(ev);
  if (tick !== null) head.append(el("span", "when", `TICK ${tick}`));
  if (ev.visibility === "ACTOR_ONLY") head.append(el("span", "who", "· ONLY YOU"));
  else if (ev.visibility === "INVOLVED_ONLY") head.append(el("span", "who", "· SECRET"));
  head.append(el("span", "grow"));
  if (news.openedMark !== null && isUnreadAfter(ev, news.openedMark)) head.append(el("span", "tag accent", "NEW"));
  item.append(head);

  const text = tidy(ev.headline);
  const intel = text.match(INTEL_RE);
  if (intel) {
    item.append(...intelBlock(intel));
    return item;
  }
  // First sentence is the news; the rest (losses etc.) is detail.
  const split = text.match(/^(.+?[.!?])\s+(.+)$/s);
  const main = el("p", "news-text");
  main.append(withMyNation(split ? split[1] : text));
  item.append(main);
  if (split) item.append(el("p", "news-more", split[2]));
  return item;
}

function loadNewsSeen() {
  try {
    const saved = JSON.parse(localStorage.getItem(NEWS_SEEN_KEY));
    news.seen = saved && saved.playerId === state.playerId ? saved.at : 0;
  } catch { news.seen = 0; }
}

function markNewsSeen() {
  const newest = news.events.reduce((t, ev) => Math.max(t, evTime(ev)), news.seen);
  if (newest === news.seen) return;
  news.seen = newest;
  try { localStorage.setItem(NEWS_SEEN_KEY, JSON.stringify({ playerId: state.playerId, at: newest })); } catch { /* ignore */ }
}

const newsTabOpen = () => !$("tab-news").hidden;

function onNewsTabOpened() {
  news.openedMark = news.seen;
  markNewsSeen();
  news.signature = "";          // force a redraw with NEW tags
  renderNews();
}

function receiveNews(feed) {
  const known = new Set(news.events.map((ev) => ev.id));
  const fresh = feed.filter((ev) => !known.has(ev.id));
  news.events = feed;

  // Heads-up when someone acts against you and you're looking elsewhere.
  if (news.loaded && !newsTabOpen()) {
    for (const ev of fresh) {
      if (ev.targetPlayerId === state.playerId && ev.actorPlayerId !== state.playerId && !impactOf(ev)) {
        toast(tidy(ev.headline).match(/^(.+?[.!?])(\s|$)/)?.[1] || tidy(ev.headline), "alert");
      }
    }
  }
  // Hits on you land with a full-screen card, whatever tab you are on; so does every Space Race milestone.
  if (news.loaded) {
    for (const ev of fresh) {
      const race = spaceRaceOf(ev, fresh);
      if (race) showImpact(race);
    }
    for (const ev of fresh) {
      if (ev.targetPlayerId !== state.playerId || ev.actorPlayerId === state.playerId) continue;
      const hit = impactOf(ev);
      if (hit) showImpact(hit);
    }
  }
  if (!news.loaded) {
    news.loaded = true;
    if (newsTabOpen()) news.openedMark = news.seen;
  }
  if (newsTabOpen()) markNewsSeen();
  renderNews();
}

function renderNews() {
  const unread = news.events.filter((ev) => isUnreadAfter(ev, news.seen)).length;
  $("newsBadge").hidden = unread === 0 || newsTabOpen();
  $("newsBadge").textContent = unread > 9 ? "9+" : String(unread);

  if (!news.loaded) return;
  const shown = news.events.filter(NEWS_FILTERS[news.filter]);
  const signature = `${news.filter}|${news.openedMark}|${shown.map((ev) => ev.id).join(",")}`;
  if (signature === news.signature) return;
  news.signature = signature;

  if (!shown.length) {
    const msg = news.events.length ? "Nothing here with this filter." : "No news yet. Make some.";
    $("newsList").replaceChildren(el("p", "dim news-empty", msg));
    return;
  }
  $("newsList").replaceChildren(...shown.map(newsItem));
}

function resetNews() {
  Object.assign(news, { events: [], filter: news.filter, openedMark: null, loaded: false, signature: "" });
  loadNewsSeen();
  $("newsList").replaceChildren(el("p", "dim news-empty", "Loading news…"));
  $("newsBadge").hidden = true;
}

function initNews() {
  for (const btn of $("newsFilters").querySelectorAll("[data-filter]")) {
    btn.addEventListener("click", () => {
      news.filter = btn.dataset.filter;
      for (const b of $("newsFilters").querySelectorAll("[data-filter]")) {
        b.setAttribute("aria-pressed", String(b === btn));
      }
      renderNews();
    });
  }
}

// ---------------------------------------------------------------------
// United Nations
// ---------------------------------------------------------------------

/** Short tags for a resolution in force on a nation (World cards). */
const UN_TAGS = {
  ECONOMIC_SANCTIONS: "SANCTIONED", ARMS_EMBARGO: "EMBARGO", NUCLEAR_NON_PROLIFERATION: "NO NUKES",
  PEACEKEEPING_MISSION: "PEACEKEPT", ASSET_FREEZE: "FROZEN", ESPIONAGE_CONVENTION: "NO SPIES",
  SPACE_MORATORIUM: "GROUNDED",
};
const UN_STRIKES = new Set(["ATTACK", "SPECIAL_WEAPON_ATTACK", "THERMONUCLEAR_STRIKE", "LAUNCH_ASAT"]);
const UN_NUCLEAR = new Set(["BUILD_NUKE", "BUILD_FUSION_NUKE", "RESEARCH_NUCLEAR_PROGRAM",
  "RESEARCH_THERMONUCLEAR_PROGRAM", "RESEARCH_MIRV"]);
const UN_COVERT = new Set(["PERFORM_CYBER_ATTACK", "PERFORM_SABOTAGE", "PERFORM_HEIST", "STEAL_TECHNOLOGY",
  "ASSASSINATE_LEADER", "VANDALIZE_PALACE", "STOKE_INSURGENCY", "TOPPLE_MONUMENT"]);
const UN_RECORD_SHOWN = 10;

const un = {
  overview: null,        // UnOverview from the last poll
  types: [],             // UnResolutionTypeInfo[], fetched once
  form: { type: null, targetId: null },
  formOpen: false,
  signature: "",
  formSig: "",
};

const unType = (type) => un.types.find((t) => t.type === type);
const unLabel = (type) => unType(type)?.label || titleCase(type.replaceAll("_", " "));
const nationOf = (id) => displayNation(rosterEntry(id)) || "A NATION";
const ticksMs = (ticks) => Math.max(0, ticks) * (game.info?.tickDurationMillis || 5000);
const unTick = () => un.overview?.currentTick ?? game.info?.currentTick ?? 0;
const unInForce = () => (un.overview?.proposals || []).filter((p) => p.inForce);
const unOn = (id) => unInForce().filter((p) => p.targetPlayerId === id);
const myUnVote = (p) => p.votes.find((v) => v.playerId === state.playerId)?.vote || null;
const canVeto = () => (un.overview?.vetoPlayerIds || []).includes(state.playerId) || !!game.me?.player?.canVeto;
const iStand = () => !!game.me && !game.me.player.eliminated;

/** "7:30" */
function fmtClock(ms) {
  const s = Math.max(0, Math.ceil(ms / 1000));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
}

/** "ECONOMIC SANCTIONS ON IRAN", "GLOBAL CEASEFIRE", "REPEAL: ARMS EMBARGO ON USA" */
function unTitle(p) {
  if (p.type === "REPEAL") {
    const repealed = (un.overview?.proposals || []).find((x) => x.id === p.repealsProposalId);
    return `REPEAL: ${repealed ? unTitle(repealed) : "A RESOLUTION"}`;
  }
  const label = unLabel(p.type).toUpperCase();
  if (!p.targetPlayerId) return label;
  const prep = p.type === "AID_PACKAGE" || p.type === "PEACEKEEPING_MISSION" ? "FOR" : "ON";
  return `${label} ${prep} ${nationOf(p.targetPlayerId)}`;
}

/** Why a UN resolution in force stops you taking this action, or null (the server has the final word). */
function unBan(type, targetId = null) {
  for (const r of unInForce()) {
    const onMe = r.targetPlayerId === state.playerId;
    const onTarget = targetId && r.targetPlayerId === targetId;
    const def = state.actions.find((d) => d.actionType === type);
    const hit = r.type === "GLOBAL_CEASEFIRE" ? UN_STRIKES.has(type)
      : r.type === "ARMS_EMBARGO" ? onMe && def?.category === "ARMY"
      : r.type === "NUCLEAR_NON_PROLIFERATION" ? onMe && UN_NUCLEAR.has(type)
      : r.type === "PEACEKEEPING_MISSION" ? (onMe || onTarget) && UN_STRIKES.has(type)
      : r.type === "ASSET_FREEZE" ? (onMe || onTarget) && type === "SEND_MONEY"
      : r.type === "ESPIONAGE_CONVENTION" ? onMe && UN_COVERT.has(type)
      : r.type === "SPACE_MORATORIUM" ? onMe && def?.category === "SPACE"
      : false;
    if (hit) return `UN ${unLabel(r.type)} (${fmtClock(ticksMs(r.effectiveUntilTick - unTick()))})`;
  }
  return null;
}

/** Banner lines for resolutions that bind you, and for a ceasefire. */
function unBanners() {
  const lines = [];
  for (const r of unInForce()) {
    const left = fmtClock(ticksMs(r.effectiveUntilTick - unTick()));
    if (r.type === "GLOBAL_CEASEFIRE") lines.push(["info", `UN CEASEFIRE: NO STRIKES FOR ${left}`]);
    else if (r.targetPlayerId === state.playerId) {
      const help = r.type === "PEACEKEEPING_MISSION";
      lines.push([help ? "info" : "warn", `UN ${unLabel(r.type).toUpperCase()} ${help ? "GUARDS" : "ON"} YOU: ${left}`]);
    }
  }
  return lines;
}

async function loadUnTypes() {
  if (un.types.length) return;
  try {
    un.types = await api("GET", "/un/resolution-types");
    un.signature = ""; un.formSig = "";
    renderUn();
  } catch (e) { toastError(e); }
}

function receiveUn(overview) {
  un.overview = overview;
  renderUn();
}

function resetUn() {
  Object.assign(un, { overview: null, form: { type: null, targetId: null }, signature: "", formSig: "" });
  $("unFloor").replaceChildren(el("p", "dim news-empty", "Loading the UN…"));
  $("unForce").replaceChildren();
  $("unPropose").replaceChildren();
  $("unRecord").replaceChildren();
  $("unBadge").hidden = true;
}

function renderUn() {
  const ov = un.overview;
  if (!ov || !game.me) return;
  const waiting = iStand() ? ov.proposals.filter((p) => p.status === "OPEN" && !myUnVote(p)).length : 0;
  $("unBadge").hidden = waiting === 0;
  $("unBadge").textContent = String(waiting);

  const signature = JSON.stringify([ov, un.types.length, world.roster.length, iStand()]);
  if (signature !== un.signature) {
    un.signature = signature;
    const open = ov.proposals.filter((p) => p.status === "OPEN");
    $("unFloor").replaceChildren(...(open.length ? open.map(floorCard)
      : [el("p", "dim news-empty", "Nothing on the floor. Propose something.")]));
    const force = unInForce();
    $("unForce").replaceChildren(...(force.length ? force.map(forceCard)
      : [el("p", "dim news-empty", "No resolutions in force.")]));
    const closed = ov.proposals.filter((p) => p.status !== "OPEN").slice(0, UN_RECORD_SHOWN);
    $("unRecord").replaceChildren(...(closed.length ? closed.map(recordCard)
      : [el("p", "dim news-empty", "No votes held yet.")]));
  }
  renderUnForm();
}

function floorCard(p) {
  const card = el("article", "un-card");
  const head = el("div", "un-head");
  head.append(el("span", "hd un-title", unTitle(p)),
    el("span", "tag warn", fmtClock(ticksMs(p.closesTick - unTick()))));
  card.append(head, el("p", "un-by dim", `Proposed by ${nationOf(p.proposerPlayerId)}`));
  const desc = unType(p.type)?.description;
  if (desc) card.append(el("p", "un-desc", desc));
  card.append(tallyLine(p));
  if (iStand()) card.append(voteButtons(p));
  card.append(voters(p));
  return card;
}

function tallyLine(p) {
  const line = el("p", "un-tally");
  const cast = p.yesVotes + p.noVotes + p.abstentions;
  line.append(el("span", "yes", `YES ${p.yesVotes}`), el("span", "no", `NO ${p.noVotes}`),
    el("span", "", `ABSTAIN ${p.abstentions}`));
  if (p.status === "OPEN") {
    const quorum = un.overview.quorum;
    line.append(el("span", "dim", cast >= quorum ? "quorum reached" : `${quorum - cast} more to count`));
  }
  return line;
}

function voteButtons(p) {
  const wrap = el("div", "stack6");
  const row = el("div", "un-votes");
  const mine = myUnVote(p);
  const buttons = [];
  for (const vote of ["YES", "NO", "ABSTAIN"]) {
    const btn = el("button", "btn", vote);
    btn.type = "button";
    btn.setAttribute("aria-pressed", String(mine === vote));
    btn.addEventListener("click", () => castVote(p, vote, buttons));
    buttons.push(btn);
    row.append(btn);
  }
  wrap.append(row);
  if (canVeto()) {
    const veto = el("button", "btn veto", "VETO");
    veto.type = "button";
    veto.addEventListener("click", () => {
      if (confirm(`Veto ${unTitle(p)}? It ends the vote now, and it costs you popularity.`)) castVote(p, "VETO", buttons);
    });
    buttons.push(veto);
    wrap.append(veto);
  }
  return wrap;
}

/** The public voting record, and who still hasn't voted. */
function voters(p) {
  const wrap = el("div", "un-voters");
  for (const v of p.votes) wrap.append(el("span", `chip ${v.vote.toLowerCase()}`, `${nationOf(v.playerId)} ${v.vote}`));
  if (p.status === "OPEN") {
    const voted = new Set(p.votes.map((v) => v.playerId));
    const missing = world.roster.filter((r) => !r.admin && !r.eliminated && !voted.has(r.id));
    if (missing.length) wrap.append(el("span", "dim small", `Waiting: ${missing.map((r) => displayNation(r)).join(", ")}`));
  }
  return wrap;
}

async function castVote(p, vote, buttons) {
  await busy(buttons, async () => {
    try {
      const updated = await api("POST", `/un/proposals/${p.id}/votes`, { vote });
      un.overview.proposals = un.overview.proposals.map((x) => (x.id === updated.id ? updated : x));
      un.signature = "";
      renderUn();
      if (vote === "VETO") toast(`You vetoed ${unTitle(updated)}.`);
      else if (updated.status !== "OPEN") toast(`Vote closed: ${unTitle(updated)} ${updated.status}.`);
      else toast(`You voted ${vote} on ${unTitle(updated)}.`);
      gamePoller.now();
    } catch (e) { toastError(e); }
  });
}

function forceCard(p) {
  const card = el("article", "un-card");
  const head = el("div", "un-head");
  head.append(el("span", "hd un-title", unTitle(p)),
    el("span", "tag accent", fmtClock(ticksMs(p.effectiveUntilTick - unTick()))));
  card.append(head);
  const desc = unType(p.type)?.description;
  if (desc) card.append(el("p", "un-desc", desc));
  if (iStand()) {
    const btn = el("button", "btn", "PROPOSE REPEAL");
    btn.type = "button";
    btn.addEventListener("click", () => {
      if (confirm(`Put a repeal of ${unTitle(p)} to the vote for ${fmtCash(un.overview.filingFee)}?`)) {
        fileProposal({ type: "REPEAL", repealProposalId: p.id }, [btn]);
      }
    });
    card.append(btn);
  }
  return card;
}

function recordCard(p) {
  const card = el("article", "un-card");
  const head = el("div", "un-head");
  const kind = p.status === "PASSED" ? "good" : p.status === "VETOED" ? "bad" : "";
  head.append(el("span", "hd un-title", unTitle(p)), el("span", `tag ${kind}`, p.status));
  card.append(head);
  const by = p.vetoedByPlayerId ? `Vetoed by ${nationOf(p.vetoedByPlayerId)}`
    : `${p.yesVotes} for, ${p.noVotes} against, ${p.abstentions} abstained`;
  card.append(el("p", "un-by dim", `${by} · proposed by ${nationOf(p.proposerPlayerId)}`));
  return card;
}

// ---------- Jukebox ----------
// While a song plays on the observer screen, the nations vote on which of four songs (each from its own
// category) plays next. The vote closes 15 seconds before the song ends; no votes means a random pick.

const jukebox = {
  state: null,      // JukeboxState from the last poll
  at: 0,            // when it arrived (our clock), so the countdown can run on between polls
  sig: "",
  ticker: null,
  version: 0,       // counts your votes, so a poll that was already under way cannot undo one on screen
};

function resetJukebox() {
  Object.assign(jukebox, { state: null, at: 0, sig: "" });
  $("jukebox").replaceChildren(el("p", "dim", "Tuning in…"));
}

function receiveJukebox(s) {
  jukebox.state = s;
  jukebox.at = Date.now();
  renderJukebox();
  if (!jukebox.ticker) jukebox.ticker = setInterval(tickJukebox, 1000);
}

/** Milliseconds until the vote closes, run on from the server's own clock; null while unknown. */
function jukeboxLeft() {
  const s = jukebox.state;
  if (!s?.votingClosesAt) return null;
  return Date.parse(s.votingClosesAt) - Date.parse(s.serverTime) - (Date.now() - jukebox.at);
}

const songLine = (song) => (song ? `${song.artist} – ${song.title}` : "");

function renderJukebox() {
  const s = jukebox.state;
  if (!s) return;
  const sig = JSON.stringify([s.roundId, s.nowPlaying?.id, s.startedAt, s.votingOpen, s.next?.id, s.myVote,
    s.candidates.map((c) => c.votes), s.active]);
  if (sig === jukebox.sig) { tickJukebox(); return; }
  jukebox.sig = sig;

  const box = $("jukebox");
  if (!s.active) {
    box.replaceChildren(el("p", "dim", "The jukebox has gone quiet: the game is over."));
    return;
  }
  const now = el("div", "jb-now");
  now.append(el("span", "tag good", s.startedAt ? "NOW PLAYING" : "UP NEXT ON THE BIG SCREEN"),
    el("span", "jb-song", songLine(s.nowPlaying)));

  const head = el("div", "un-head");
  head.append(el("span", "hd un-title", s.votingOpen ? "VOTE FOR THE NEXT SONG" : "THE VOTE HAS CLOSED"));
  const count = el("span", `tag ${s.votingOpen ? "warn" : "accent"}`);
  count.id = "jbCount";
  head.append(count);

  const list = el("div", "jb-choices");
  const buttons = [];
  for (const c of s.candidates) {
    const btn = el("button", "btn jb-choice");
    btn.type = "button";
    btn.setAttribute("aria-pressed", String(s.myVote === c.song.id));
    btn.disabled = !s.votingOpen;
    if (!s.votingOpen && s.next?.id === c.song.id) btn.classList.add("won");
    btn.append(el("span", "jb-cat", c.song.categoryLabel.toUpperCase()),
      el("span", "jb-title", c.song.title), el("span", "jb-artist", c.song.artist),
      el("span", "jb-votes", c.votes === 1 ? "1 VOTE" : `${c.votes} VOTES`));
    btn.addEventListener("click", () => castJukeboxVote(c.song, buttons));
    buttons.push(btn);
    list.append(btn);
  }
  const foot = el("p", "dim small", s.votingOpen
    ? "One vote per nation; tap another song to change it. No votes? The jukebox picks one at random."
    : `Next up: ${songLine(s.next)}`);
  box.replaceChildren(now, head, list, foot);
  tickJukebox();
}

function tickJukebox() {
  const count = $("jbCount");
  if (!count || !jukebox.state) return;
  const left = jukeboxLeft();
  count.textContent = !jukebox.state.votingOpen ? "CLOSED"
    : left == null ? "OPEN" : `CLOSES IN ${fmtClock(Math.max(0, left))}`;
}

async function castJukeboxVote(song, buttons) {
  await busy(buttons, async () => {
    try {
      const updated = await api("PUT", `/games/${state.gameId}/jukebox/vote`, { songId: song.id });
      jukebox.version += 1;
      receiveJukebox(updated);
      toast(`You voted for ${song.title}.`);
    } catch (e) { toastError(e); }
  });
}

// ---------- Proposal form ----------

/** Why you can't file a proposal right now, or null. */
function proposeBlock() {
  const ov = un.overview;
  if (!iStand()) return "Fallen nations have no seat at the UN.";
  if (game.info?.status !== "RUNNING") return "The UN only sits while the game is running.";
  if (ov.proposals.some((p) => p.status === "OPEN" && p.proposerPlayerId === state.playerId)) {
    return "Your proposal is on the floor. One at a time.";
  }
  if (ov.nextProposalTick != null && ov.nextProposalTick > unTick()) {
    return `You may propose again in ${fmtClock(ticksMs(ov.nextProposalTick - unTick()))}.`;
  }
  if (ov.proposals.filter((p) => p.status === "OPEN").length >= 3) return "The floor is full. Wait for a vote to close.";
  return null;
}

function renderUnForm() {
  const blocked = proposeBlock();
  const targets = world.roster.filter((p) => p.id !== state.playerId && !p.admin && !p.eliminated)
    .sort((a, b) => formatNation(a.nation).localeCompare(formatNation(b.nation)));
  const sig = JSON.stringify([blocked, un.types.length, un.form, un.formOpen, targets.map((p) => p.id)]);
  if (sig === un.formSig) { updateFileButton(); return; }
  un.formSig = sig;

  if (blocked) {
    $("unPropose").replaceChildren(el("p", "dim", blocked));
    return;
  }
  // A group bar like the Act tab's categories, so filing a resolution is easy to find.
  const details = el("details", "group");
  details.open = un.formOpen;
  details.addEventListener("toggle", () => { un.formOpen = details.open; });
  const summary = el("summary", "btn");
  summary.innerHTML = CHEVRON_SVG;
  summary.append(el("span", "grow", `CHOOSE A RESOLUTION · ${fmtCash(un.overview.filingFee)} TO FILE`));
  details.append(summary);

  const types = el("div", "targets");
  for (const t of un.types.filter((x) => !x.targetsResolution)) {
    const row = el("label", "target un-type");
    const radio = el("input");
    radio.type = "radio";
    radio.name = "unType";
    radio.value = t.type;
    radio.checked = un.form.type === t.type;
    radio.addEventListener("change", () => {
      un.form = { type: t.type, targetId: t.targeted ? un.form.targetId : null };
      renderUnForm();
    });
    const who = el("span", "who");
    const span = t.durationTicks ? ` · ${fmtClock(ticksMs(t.durationTicks))}` : "";
    who.append(el("span", "hd", `${t.label.toUpperCase()}${span}`), el("span", "desc", t.description));
    row.append(radio, who);
    types.append(row);
  }
  details.append(types);

  const chosen = unType(un.form.type);
  if (chosen?.targeted) {
    details.append(el("p", "un-step hd", "WHICH NATION?"));
    const list = el("div", "targets");
    for (const p of targets) {
      const row = el("label", `target${stanceClass(p.id)}`);
      const radio = el("input");
      radio.type = "radio";
      radio.name = "unTarget";
      radio.value = p.id;
      radio.checked = un.form.targetId === p.id;
      radio.addEventListener("change", () => { un.form.targetId = p.id; updateFileButton(); });
      const flag = el("span", "flag");
      flag.dataset.nation = p.nation;
      flag.setAttribute("aria-hidden", "true");
      const who = el("span", "who");
      who.append(el("span", "hd", displayNation(p)), el("span", "user", p.username));
      row.append(radio, flag, who);
      for (const r of unOn(p.id)) if (UN_TAGS[r.type]) row.append(el("span", "tag warn", UN_TAGS[r.type]));
      list.append(row);
    }
    details.append(list);
  }
  const file = el("button", "btn pri", "FILE PROPOSAL");
  file.type = "button";
  file.id = "unFile";
  file.addEventListener("click", () => {
    const body = { type: un.form.type };
    if (unType(un.form.type)?.targeted) body.targetPlayerId = un.form.targetId;
    fileProposal(body, [file]);
  });
  details.append(file);
  $("unPropose").replaceChildren(details);
  updateFileButton();
}

function updateFileButton() {
  const file = $("unFile");
  if (!file) return;
  const chosen = unType(un.form.type);
  const poor = (game.me?.player.cash ?? 0) < (un.overview?.filingFee ?? 0);
  file.disabled = !chosen || (chosen.targeted && !un.form.targetId) || poor;
  file.textContent = poor ? "NOT ENOUGH CASH"
    : !chosen ? "CHOOSE A RESOLUTION"
    : chosen.targeted && !un.form.targetId ? "CHOOSE A NATION"
    : `FILE PROPOSAL · ${fmtCash(un.overview.filingFee)}`;
}

async function fileProposal(body, buttons) {
  await busy(buttons, async () => {
    try {
      const proposal = await api("POST", `/games/${state.gameId}/un/proposals`, body);
      un.overview.proposals = [proposal, ...un.overview.proposals];
      un.form = { type: null, targetId: null };
      un.formOpen = false;
      un.signature = ""; un.formSig = "";
      renderUn();
      toast(`${unTitle(proposal)} is on the floor. Voting closes in ${fmtClock(ticksMs(proposal.closesTick - unTick()))}.`);
      window.scrollTo(0, 0);
      gamePoller.now();
    } catch (e) { toastError(e); }
  });
}

// ---------------------------------------------------------------------
// World
// ---------------------------------------------------------------------

/** Shown up front on a nation card ("DIPLOMACY" = war or peace, whichever applies). */
// ---------------------------------------------------------------------
// Alliances (World tab): found one, ask to join, answer requests, leave.
// Founding and asking are actions (POST /actions); the rest are /games/{id}/alliances calls.
// ---------------------------------------------------------------------

const ALLIANCE_ACTIONS = new Set(["CREATE_ALLIANCE", "JOIN_ALLIANCE"]);
const alliances = { overview: null, signature: "" };

const allianceById = (id) => alliances.overview?.alliances.find((a) => a.id === id) || null;
const allianceOf = (playerId) => alliances.overview?.alliances.find((a) => a.members.some((m) => m.playerId === playerId)) || null;
const myAlliance = () => allianceById(alliances.overview?.myAllianceId);
const iLead = () => myAlliance()?.leaderPlayerId === state.playerId;

function receiveAlliances(overview) {
  alliances.overview = overview;
  renderAlliances();
}

function resetAlliances() {
  Object.assign(alliances, { overview: null, signature: "" });
  $("allianceMine").replaceChildren(el("p", "dim", "Loading alliances…"));
  $("allianceList").replaceChildren();
  $("allianceName").value = "";
  $("worldBadge").hidden = true;
}

/** Opens the World tab at the alliances window (the Act tab's alliance actions lead here). */
function showAlliances() {
  selectTab("world");
  $("allianceWin").scrollIntoView({ block: "start" });
}

function allianceBlock() {
  if (!iStand()) return "Fallen nations take no part in alliances.";
  const status = game.info?.status;
  if (status !== "RUNNING" && status !== "PAUSED") return "Alliances form while the game is under way.";
  return null;
}

function memberChips(a) {
  const wrap = el("div", "alliance-members");
  for (const m of a.members) {
    const lead = m.playerId === a.leaderPlayerId;
    const name = m.playerId === state.playerId ? "YOU" : nationOf(m.playerId);
    wrap.append(el("span", `chip${lead ? " lead" : ""}`, lead ? `★ ${name}` : name));
  }
  return wrap;
}

function allianceHead(a, tagText, tagClass) {
  const head = el("div", "un-head");
  head.append(el("span", "hd un-title", a.name));
  if (tagText) head.append(el("span", `tag ${tagClass}`, tagText));
  return head;
}

async function allianceCall(method, path, buttons, done) {
  await busy(buttons, async () => {
    try {
      receiveAlliances(await api(method, `/games/${state.gameId}/alliances${path}`));
      if (done) toast(done);
      gamePoller.now();
    } catch (e) { toastError(e); }
  });
}

async function allianceAction(body, buttons, done) {
  await busy(buttons, async () => {
    try {
      await api("POST", "/actions", { gameId: state.gameId, ...body });
      toast(done);
      receiveAlliances(await api("GET", `/games/${state.gameId}/alliances`));
      gamePoller.now();
    } catch (e) { toastError(e); }
  });
}

function myAllianceCard(a, blocked) {
  const card = el("article", "un-card");
  card.append(allianceHead(a, iLead() ? "YOU LEAD" : "MEMBER", iLead() ? "accent" : "good"), memberChips(a));
  card.append(el("p", "un-by dim", `Led by ${a.leaderPlayerId === state.playerId ? "you" : nationOf(a.leaderPlayerId)}. `
    + "If the leader leaves or falls, the longest-standing member takes over."));
  if (iLead()) {
    card.append(a.requests.length ? el("p", "hd", `WAITING TO JOIN · ${a.requests.length}`)
      : el("p", "dim small", "No requests to join."));
    for (const r of a.requests) {
      const row = el("div", "stack6");
      row.append(el("p", "", `${nationOf(r.playerId)} asks to join.`));
      const answer = el("div", "alliance-answer");
      const yes = el("button", "btn pri", "APPROVE");
      const no = el("button", "btn", "REJECT");
      yes.type = no.type = "button";
      yes.disabled = no.disabled = !!blocked;
      yes.addEventListener("click", () => allianceCall("POST", `/${a.id}/requests/${r.playerId}/approve`, [yes, no],
        `${nationOf(r.playerId)} joined ${a.name}.`));
      no.addEventListener("click", () => allianceCall("POST", `/${a.id}/requests/${r.playerId}/reject`, [yes, no],
        `You turned ${nationOf(r.playerId)} away.`));
      answer.append(yes, no);
      row.append(answer);
      card.append(row);
    }
  }
  const leave = el("button", "btn", "LEAVE ALLIANCE");
  leave.type = "button";
  leave.disabled = !!blocked;
  leave.addEventListener("click", () => {
    const others = a.members.length - 1;
    const note = !others ? " It has no other members, so it dissolves."
      : iLead() ? ` ${nationOf(a.members.find((m) => m.playerId !== state.playerId).playerId)} will lead it.` : "";
    if (confirm(`Leave ${a.name}?${note}`)) allianceCall("POST", "/leave", [leave], `You left ${a.name}.`);
  });
  card.append(leave);
  return card;
}

function myRequestCard(req, blocked) {
  const a = allianceById(req.allianceId);
  const card = el("article", "un-card");
  card.append(allianceHead(a || { name: "?" }, "WAITING", "warn"),
    el("p", "", `Your request to join is waiting for ${a ? nationOf(a.leaderPlayerId) : "the leader"} to answer.`));
  const cancel = el("button", "btn", "WITHDRAW REQUEST");
  cancel.type = "button";
  cancel.disabled = !!blocked;
  cancel.addEventListener("click", () => allianceCall("DELETE", "/my-request", [cancel], "Request withdrawn."));
  card.append(cancel);
  return card;
}

function otherAllianceCard(a, blocked) {
  const card = el("article", "un-card");
  const waiting = alliances.overview.myRequest?.allianceId === a.id;
  card.append(allianceHead(a, `${a.members.length} ${a.members.length === 1 ? "NATION" : "NATIONS"}`, ""), memberChips(a));
  const ask = el("button", "btn", waiting ? "REQUEST WAITING" : "ASK TO JOIN");
  ask.type = "button";
  ask.disabled = !!blocked || waiting;
  ask.addEventListener("click", () => {
    const leaving = myAlliance() ? ` If ${nationOf(a.leaderPlayerId)} approves, you leave ${myAlliance().name}.` : "";
    const replacing = alliances.overview.myRequest ? " This replaces your other waiting request." : "";
    if (!leaving && !replacing || confirm(`Ask to join ${a.name}?${leaving}${replacing}`)) {
      allianceAction({ actionType: "JOIN_ALLIANCE", allianceId: a.id }, [ask],
        `Request sent. ${nationOf(a.leaderPlayerId)} decides.`);
    }
  });
  card.append(ask);
  return card;
}

function renderAlliances() {
  const ov = alliances.overview;
  if (!ov || !game.me) return;
  const blocked = allianceBlock();
  const waiting = iLead() ? myAlliance().requests.length : 0;
  $("worldBadge").hidden = waiting === 0;
  $("worldBadge").textContent = String(waiting);
  const others = ov.alliances.filter((a) => a.id !== ov.myAllianceId);
  $("allianceTitle").textContent = ov.alliances.length ? `ALLIANCES ${ov.alliances.length}` : "ALLIANCES";

  const def = actionDef("CREATE_ALLIANCE");
  const priced = def ? forMe(def, game.me) : null;
  const short = priced && game.me.player.cash < priced.costCash;
  $("allianceCreateBtn").disabled = !!blocked || !def || short;
  $("allianceCreateBtn").textContent = priced ? `FOUND ALLIANCE · ${costLabel(priced)}` : "FOUND ALLIANCE";
  $("allianceCreateNote").textContent = blocked || (short ? "Not enough cash."
    : myAlliance() ? `You will leave ${myAlliance().name}${iLead() && myAlliance().members.length > 1 ? " and hand it over" : ""}.`
      : "Nations ask to join; you approve or reject each one.");
  $("allianceName").maxLength = ov.maxNameLength || 30;

  const signature = JSON.stringify([ov, blocked, world.roster.map((p) => [p.id, p.nickname, p.eliminated])]);
  if (signature === alliances.signature) return;
  alliances.signature = signature;
  const mine = [];
  if (myAlliance()) mine.push(myAllianceCard(myAlliance(), blocked));
  if (ov.myRequest) mine.push(myRequestCard(ov.myRequest, blocked));
  if (!mine.length) mine.push(el("p", "dim", "You are in no alliance. Found one, or ask to join one below."));
  $("allianceMine").replaceChildren(...mine);
  $("allianceList").replaceChildren(...others.map((a) => otherAllianceCard(a, blocked)));
}

function initAlliances() {
  $("allianceForm").addEventListener("submit", (ev) => {
    ev.preventDefault();
    const name = $("allianceName").value.trim().replace(/\s+/g, " ");
    if (!name) { toast("Give your alliance a name.", "error"); return; }
    if (myAlliance() && !confirm(`Found ${name}? You leave ${myAlliance().name}.`)) return;
    allianceAction({ actionType: "CREATE_ALLIANCE", allianceName: name }, [$("allianceCreateBtn")],
      `You founded ${name}.`).then(() => { if (myAlliance()?.name === name) $("allianceName").value = ""; });
  });
}

const QUICK_ACTIONS = ["ATTACK", "GATHER_INTELLIGENCE", "DIPLOMACY", "SEND_MONEY"];
const DETAIL_REFRESH_MS = 10000;

const world = {
  roster: [],
  openId: null,           // the expanded nation
  moreOpen: false,        // "More actions" expanded on it
  detail: new Map(),      // playerId → { at, state }: their (limited or satellite) state
  buttons: [],            // quick-action buttons on the open card, to update per poll
  signature: "",
};

const relationWith = (id) => (game.me?.relations || []).find((r) => r.otherPlayerId === id)?.status || null;
/** Colour code for another nation's row: red when at war with me, green when in my alliance. */
function stanceClass(id) {
  if (relationWith(id) === "WAR") return " at-war";
  const mine = alliances.overview?.myAllianceId;
  return mine && allianceOf(id)?.id === mine ? " allied" : "";
}
const rosterEntry = (id) => world.roster.find((p) => p.id === id);
const latestIntel = (id) => news.events.find((ev) =>
  ev.targetPlayerId === id && ev.actorPlayerId === state.playerId && INTEL_RE.test(ev.headline));
const latestSpaceIntel = (id) => news.events.find((ev) =>
  ev.targetPlayerId === id && ev.actorPlayerId === state.playerId && SPACE_INTEL_RE.test(ev.headline));

function receiveRoster(roster) {
  world.roster = roster;
  renderWorld();
}

/** Their state as we may see it: relations always, full stats only with satellite intel. */
async function loadDetail(id, force = false) {
  const cached = world.detail.get(id);
  if (!force && cached && Date.now() - cached.at < DETAIL_REFRESH_MS) return;
  world.detail.set(id, { ...cached, at: Date.now() });   // no duplicate fetches meanwhile
  try {
    const theirs = await api("GET", `/players/${id}`);
    world.detail.set(id, { at: Date.now(), state: theirs });
    if (world.openId === id) { world.signature = ""; renderWorld(); }
  } catch { /* keep what we had; the game poll reports connection trouble */ }
}

function toggleNation(id) {
  world.openId = world.openId === id ? null : id;
  world.moreOpen = false;
  world.signature = "";
  renderWorld();
  if (world.openId) {
    loadDetail(id, true);
    document.querySelector(`[data-nation-id="${id}"]`)?.scrollIntoView({ block: "nearest" });
  }
}

function quickButton(def, targetId) {
  const btn = el("button", "btn qa");
  btn.type = "button";
  btn.append(el("span", "qn", actionLabel(def.actionType)), el("span", "qm"));
  btn.addEventListener("click", () => openSheet(def.actionType, btn, targetId));
  world.buttons.push({ btn, def });
  return btn;
}

function updateQuickButtons() {
  if (!game.me || !game.info) return;
  for (const { btn, def } of world.buttons) {
    const reason = blockReason(def, game.me, game.info);
    btn.disabled = !!reason;
    btn.querySelector(".qm").textContent = reason || costLabel(def);
  }
}

function nationHead(p) {
  const mine = p.id === state.playerId;
  const open = world.openId === p.id;
  const interactive = !mine && !p.eliminated;
  const head = el(interactive ? "button" : "div",
    `nation-head${mine ? " me" : ""}${p.eliminated ? " out" : ""}${interactive ? stanceClass(p.id) : ""}`);
  head.dataset.nationId = p.id;
  if (interactive) {
    head.type = "button";
    head.setAttribute("aria-expanded", String(open));
    head.setAttribute("aria-controls", `nation-body-${p.id}`);
    head.addEventListener("click", () => toggleNation(p.id));
  }
  const flag = el("span", "flag");
  flag.dataset.nation = p.nation || "";
  flag.setAttribute("aria-hidden", "true");
  const who = el("span", "who");
  who.append(el("span", "hd", displayNation(p)), el("span", "user", p.username));
  const face = avatarEl(p);
  if (face) head.append(face);
  head.append(flag, who);

  if (mine) head.append(el("span", "tag", "YOU"));
  const ally = allianceOf(p.id);
  if (ally) {
    const tag = el("span", `tag ally${ally.id === alliances.overview.myAllianceId ? " mine" : ""}`, ally.name);
    tag.title = `${ally.name} alliance${ally.leaderPlayerId === p.id ? " (leader)" : ""}`;
    head.append(tag);
  }
  if (p.score != null && !p.eliminated) {
    const score = el("span", "palace-score");
    score.title = `Score ${fmtCash(p.score)} · palace worth ${fmtCash(p.palaceValue ?? 0)}`;
    score.innerHTML = CROWN_SVG;
    score.append(fmtShortCash(p.score));
    head.append(score);
  }
  if (p.eliminated) {
    head.append(el("span", "tag bad", "FALLEN"));
    return head;
  }
  const rel = relationWith(p.id);
  if (rel) head.append(el("span", `tag ${rel === "WAR" ? "bad" : "good"}`, rel));
  if (p.popularity < VULNERABLE_BELOW) head.append(el("span", "tag bad", "WEAK"));
  for (const r of unOn(p.id)) if (UN_TAGS[r.type]) head.append(el("span", "tag warn", UN_TAGS[r.type]));
  const bar = el("span", "minibar");
  const fill = el("span", popLevel(p.popularity));
  fill.style.width = `${Math.min(100, p.popularity)}%`;
  bar.append(fill);
  head.append(bar, el("span", "pct", `${p.popularity}%`));
  return head;
}

/** Who they're at war with: public, from their relations. */
function warsLine(theirs) {
  const line = el("p", "wars");
  if (!theirs) { line.append(el("span", "k", "Checking their wars…")); return line; }
  const enemies = (theirs.relations || []).filter((r) => r.status === "WAR")
    .map((r) => (r.otherPlayerId === state.playerId ? "YOU" : formatNation(rosterEntry(r.otherPlayerId)?.nation) || "?"));
  line.append(el("span", "k", "At war with: "), enemies.length ? enemies.join(", ") : "nobody");
  return line;
}

/** Full stats, when satellite intel lets us see them. */
function satelliteBlock(theirs) {
  const box = el("div", "intel");
  for (const section of SECTIONS) {
    box.append(el("span", "sub", section.title));
    for (const [field, label] of section.fields) {
      if (field === "upkeepPerTick") continue;   // own state only
      const row = el("div", "row");
      row.append(el("span", "k", label), el("span", "", String(theirs[section.key]?.[field] ?? "?")));
      box.append(row);
    }
  }
  const tech = (theirs.research || []).map((r) => titleCase(researchName(r)) + levelSuffix(r, techLevel(theirs, r)));
  const techLine = el("div", "full");
  techLine.append(el("span", "k dim", "Tech: "), tech.length ? tech.join(", ") : "none");
  box.append(el("span", "sub", "TECHNOLOGY"), techLine);
  return box;
}

/** "$190k", "$1.3M": compact money for tight spots. */
const fmtShortCash = (n) => (n >= 1e6 ? `$${(n / 1e6).toFixed(n >= 1e7 ? 0 : 1)}M` : n >= 1e3 ? `$${Math.round(n / 1e3)}k` : `$${n}`);

let boardSig = "";

/** Leaderboard rows: the living ranked by score, then the fallen (greyed out), also by score. */
function boardRows(nations) {
  return [...nations]
    .sort((a, b) => Number(a.eliminated) - Number(b.eliminated) || (b.score ?? 0) - (a.score ?? 0))
    .map((p) => {
      const li = el("li", `${p.id === state.playerId ? "me" : ""}${p.eliminated ? " out" : ""}`.trim());
      const flag = el("span", "flag");
      flag.dataset.nation = p.nation || "";
      flag.setAttribute("aria-hidden", "true");
      const face = avatarEl(p);
      if (face) li.append(face);
      li.append(flag, el("span", "name", `${displayNation(p)} · ${p.username}`));
      if (!p.eliminated && (p.defcon ?? 5) < 5) li.append(defconBadge(p.defcon));   // only a raised alert
      li.append(el("span", "value", fmtCash(p.score ?? 0)));
      li.title = `${p.eliminated ? "Fallen · " : ""}Score ${fmtCash(p.score ?? 0)} · palace worth ${fmtCash(p.palaceValue ?? 0)}`;
      return li;
    });
}

function renderLeaderboard(nations) {
  const sig = JSON.stringify(nations.map((p) => [p.id, p.score, p.palaceValue, p.eliminated, p.avatarUrl, p.defcon]));
  if (sig === boardSig) return;
  boardSig = sig;
  $("leaderboard").replaceChildren(...boardRows(nations));
}

// ---------------------------------------------------------------------
// Finale: the winner launched to Mars. Launch, winner, final standings.
// ---------------------------------------------------------------------

let finaleFor = null;      // game id the finale was set up for
let finaleInfo = null;     // ...and the game and roster it showed, for sharing the final standings
let finaleRoster = [];
const finaleTimers = [];

async function showFinale(info, roster) {
  if (finaleFor === info.id) return;
  finaleFor = info.id;
  finaleInfo = info;
  finaleRoster = roster;
  const nations = roster.filter((p) => !p.admin);
  const winner = roster.find((p) => p.id === info.winnerPlayerId) || {};
  let palace = null;
  try { palace = (await api("GET", `/players/${info.winnerPlayerId}`)).palace; } catch { /* drawn bare */ }

  const name = `${formatNation(winner.nation)} · ${winner.username || "?"}`;
  for (const [flagId, nameId] of [["winnerFlag", "winnerName"], ["overallFlag", "overallName"]]) {
    $(flagId).dataset.nation = winner.nation || "";
    $(nameId).textContent = name;
  }
  $("winnerPalace").innerHTML = palaceArt(palace || {});
  $("winnerAvatar").hidden = !winner.avatarUrl;
  if (winner.avatarUrl) $("winnerAvatar").src = state.baseUrl + winner.avatarUrl;
  $("winnerLine").textContent = winner.id === state.playerId
    ? "Your colonists are on their way to Mars. You win!"
    : `${formatNation(winner.nation)} reached Mars first and wins the game.`;
  $("launchCaption").textContent = `${formatNation(winner.nation)} launches its colony ship.`;
  $("finalBoard").replaceChildren(...boardRows(nations));
  renderClickAwards(roster, info);
  openFinale("launch");
}

/** The end screen's click awards: the Golden Mouse (most clicks) and the Speed Demon (most actions a minute). */
function renderClickAwards(roster, info) {
  const { clicks, apm } = clickAwards(roster, info);
  const award = (title, winner, value) => {
    const row = el("div", "click-award");
    row.append(el("span", "hd", title));
    if (!winner) { row.append(el("span", "dim", "Nobody")); return row; }
    const who = el("span", "winner-name");
    const flag = el("span", "flag");
    flag.dataset.nation = winner.nation || "";
    flag.setAttribute("aria-hidden", "true");
    who.append(flag, el("span", "", `${displayNation(winner)} · ${winner.username || "?"}`));
    row.append(who, el("span", "dim", value));
    return row;
  };
  const c = clicks[0];
  const a = apm[0];
  $("finalClicks").replaceChildren(
    award("THE GOLDEN MOUSE · MOST CLICKS", c,
      c ? `${(c.clicks || 0).toLocaleString("en-US")} clicks (${perMinute(c.clicks, info).toFixed(1)} a minute)` : ""),
    award("THE SPEED DEMON · MOST ACTIONS PER MINUTE", a,
      a ? `${perMinute(a.actionsTaken, info).toFixed(1)} actions a minute (${a.actionsTaken || 0} in all)` : ""));
}

function openFinale(step) {
  $("finale").hidden = false;
  for (const node of document.querySelectorAll(".finale-step")) node.hidden = node.dataset.step !== step;
  if (step === "launch") playLaunch();
  $("finale").scrollTop = 0;
}

/** Countdown, ignition, liftoff: the winner's finished ship leaves for Mars. */
function playLaunch() {
  finaleTimers.splice(0).forEach(clearTimeout);
  const scene = $("launchScene");
  scene.classList.remove("launching");
  scene.innerHTML = spaceshipArt(SPACE_PARTS, { tall: true });
  void scene.offsetWidth;                         // restart the CSS animations
  scene.classList.add("launching");
  const say = (text, at) => finaleTimers.push(setTimeout(() => { $("countdown").textContent = text; }, at));
  say("3", 0); say("2", 1000); say("1", 2000); say("LIFTOFF!", 3000); say("", 5200);
}

function initFinale() {
  $("shareFinalBoard").addEventListener("click", () => shareLeaderboard($("shareFinalBoard"), true));
  $("shareBoard").addEventListener("click", () => shareLeaderboard($("shareBoard"), false));
  for (const btn of document.querySelectorAll("[data-finale]")) {
    btn.addEventListener("click", () => {
      const go = btn.dataset.finale;
      if (go === "close") { finaleTimers.splice(0).forEach(clearTimeout); $("finale").hidden = true; return; }
      openFinale(go === "replay" ? "launch" : go);
    });
  }
}

/** Their palace (public to everyone), once their state has loaded. */
function palaceThumb(p) {
  const wrap = el("div", "palace-thumb");
  const palace = world.detail.get(p.id)?.state?.palace;
  if (!palace) return wrap;
  const title = el("div", "intel-title");
  title.append(el("span", "tag accent", "PALACE"), el("span", "hd", `WORTH ${fmtCash(palace.value ?? 0)}`));
  const art = el("div");
  art.innerHTML = palaceArt(palace);
  wrap.append(title, art);
  return wrap;
}

/** What a spy satellite makes out of a rival's Mars programme from orbit. */
const SIGHTINGS = {
  NONE: "No launch tower: no sign of a programme",
  LAUNCH_TOWER: "A launch tower, nothing more yet (1 of 10)",
  EARLY: "Early stages (2-4 of 10 parts)",
  HALFWAY: "About halfway (5-7 of 10 parts)",
  NEARLY_DONE: "Nearly done (8-9 of 10 parts)",
  READY: "SHIP ON THE PAD: it can launch at any moment!",
};

/** Mars intel on a rival: the satellite's view from orbit and the spies' latest report. */
function marsIntel(p, theirs) {
  const out = [];
  if (theirs?.spaceSighting) {
    const line = el("div", "full");
    line.append(el("span", "k", "Mars (from orbit): "),
      el("span", theirs.spaceSighting === "READY" ? "bad" : "", SIGHTINGS[theirs.spaceSighting] || theirs.spaceSighting));
    out.push(line);
  }
  const report = latestSpaceIntel(p.id);
  if (report) {
    const line = el("div", "full");
    const body = tidy(report.headline).replace(/^SPACE INTEL on .+? — /, "");
    line.append(el("span", "k", `Mars (spies, tick ${eventTick(report) ?? "?"}): `),
      el("span", /SHIP COMPLETE/.test(body) ? "bad" : "", body));
    out.push(line);
  }
  if (!out.length) {
    out.push(el("p", "dim small", "Their Mars programme is a secret. Infiltrate Space Program needs spies; a satellite sees the pad from orbit."));
  }
  return out;
}

function intelSection(p) {
  const wrap = el("div", "stack6");
  const theirs = world.detail.get(p.id)?.state;
  wrap.append(warsLine(theirs), ...marsIntel(p, theirs));

  if (theirs?.military) {
    const title = el("div", "intel-title");
    title.append(el("span", "tag good", "SATELLITE"), el("span", "hd", "LIVE VIEW"));
    wrap.append(title, satelliteBlock(theirs));
    return wrap;
  }
  const report = latestIntel(p.id);
  if (report) {
    const title = el("div", "intel-title");
    title.append(el("span", "tag good", "INTEL"), el("span", "hd", `LAST RECON · TICK ${eventTick(report) ?? "?"}`));
    wrap.append(title, ...intelBlock(tidy(report.headline).match(INTEL_RE)).slice(1));
    return wrap;
  }
  wrap.append(el("p", "dim small", "No intel on their army yet. Gather Intel needs spies; point a satellite at them (Satellite Network) to see everything."));
  return wrap;
}

function nationBody(p) {
  const body = el("div", "nation-body");
  body.id = `nation-body-${p.id}`;
  const targeted = state.actions.filter((d) => d.targeted);
  const rel = relationWith(p.id);
  const quickTypes = QUICK_ACTIONS.map((t) => (t === "DIPLOMACY" ? (rel === "WAR" ? "DECLARE_PEACE" : "DECLARE_WAR") : t));
  const quick = el("div", "quick");
  for (const type of quickTypes) {
    const def = targeted.find((d) => d.actionType === type);
    if (def) quick.append(quickButton(def, p.id));
  }
  const rest = targeted.filter((d) => !quickTypes.includes(d.actionType)
    && !(d.actionType === "DECLARE_WAR" || d.actionType === "DECLARE_PEACE"));
  const more = el("details", "more-actions");
  more.open = world.moreOpen;
  more.addEventListener("toggle", () => { world.moreOpen = more.open; });
  more.append(el("summary", "hd", `MORE ACTIONS (${rest.length})`));
  const moreGrid = el("div", "quick");
  for (const def of rest) moreGrid.append(quickButton(def, p.id));
  more.append(moreGrid);
  body.append(quick, more, palaceThumb(p), intelSection(p));
  return body;
}

function renderWorld() {
  if (!game.me || !game.info || !world.roster.length) return;
  const rank = (p) => (p.id === state.playerId ? 0 : p.eliminated ? 2 : 1);
  const nations = world.roster.filter((p) => !p.admin)
    .sort((a, b) => rank(a) - rank(b) || formatNation(a.nation).localeCompare(formatNation(b.nation)));

  const alive = nations.filter((p) => !p.eliminated).length;
  const wars = (game.me.relations || []).filter((r) => r.status === "WAR").length;
  $("worldTitle").textContent = wars ? `NATIONS ${alive} · AT WAR ${wars}` : `NATIONS ${alive}`;

  // Rebuild only when something visible changed; cash-dependent button states update in place.
  const signature = JSON.stringify([
    nations.map((p) => [p.id, p.popularity, p.eliminated, relationWith(p.id), p.score, p.palaceValue, p.avatarUrl]),
    world.openId, state.actions.length, unInForce().map((r) => r.id),
    world.openId && latestIntel(world.openId)?.id,
    nations.map((p) => allianceOf(p.id)?.name || ""), alliances.overview?.myAllianceId,
  ]);
  if (signature !== world.signature) {
    world.signature = signature;
    world.buttons = [];
    $("worldList").replaceChildren(...nations.flatMap((p) =>
      (world.openId === p.id ? [nationHead(p), nationBody(p)] : [nationHead(p)])));
  }
  renderLeaderboard(nations);
  updateQuickButtons();
  if (world.openId) loadDetail(world.openId);   // throttled refresh while a card is open
}

function resetWorld() {
  boardSig = "";
  Object.assign(world, { roster: [], openId: null, moreOpen: false, detail: new Map(), buttons: [], signature: "" });
  $("worldList").replaceChildren(el("p", "dim news-empty", "Loading nations…"));
}

function initGame() {
  initRename();
  initSheet();
  initPortrait();
  initFinale();
  initDefeat();
  for (const node of document.querySelectorAll("[data-close-picker]")) {
    node.addEventListener("click", () => { $("stylePicker").hidden = true; });
  }
  initNews();
  initAlliances();
  for (const btn of document.querySelectorAll("#tabbar [data-tab]")) {
    btn.addEventListener("click", () => selectTab(btn.dataset.tab));
  }
  for (const btn of document.querySelectorAll("[data-logout]")) {
    btn.addEventListener("click", logout);
  }
  for (const btn of document.querySelectorAll("[data-gm-view]")) {
    btn.addEventListener("click", () => selectGmView(btn.dataset.gmView));
  }
  $("pauseBtn").addEventListener("click", () => setPaused(true));
  $("resumeBtn").addEventListener("click", () => setPaused(false));
}

// ---------------------------------------------------------------------
// Site admin: the balance sheet (every price and stat, changed live)
// ---------------------------------------------------------------------

const balance = { groups: [], open: new Set(), query: "" };

/** Shows the SITE ADMIN entry in the menu to the accounts the server lists as admins. */
async function checkSiteAdmin() {
  try {
    const me = await api("GET", "/admin/me");
    $("adminEntry").hidden = !me.admin;
  } catch { $("adminEntry").hidden = true; }
}

async function openBalanceSheet() {
  gameListPoller.stop();
  show("admin");
  $("adminGroups").replaceChildren(el("p", "dim", "Loading the balance sheet…"));
  try {
    balance.groups = (await api("GET", "/admin/balance")).groups;
    renderBalance();
  } catch (e) {
    toastError(e);
    openMenu();
  }
}

const isMs = (s) => s.unit === "ms";
/** What the input shows: durations in seconds. */
const shownValue = (s, v) => (isMs(s) && v !== "" ? String(Number(v) / 1000) : v);
/** What the server gets back: seconds turned into milliseconds. */
function sentValue(s, v) {
  const t = v.trim();
  if (!isMs(s) || t === "") return t;
  const n = Number(t.replace(",", "."));
  return Number.isFinite(n) ? String(Math.round(n * 1000)) : t;
}
const changedCount = (g) => g.settings.filter((s) => s.overridden).length;
const matches = (s, q) => !q || `${s.label} ${s.section || ""} ${s.key} ${s.hint || ""}`.toLowerCase().includes(q);

function renderBalance() {
  const q = balance.query.trim().toLowerCase();
  let shown = 0, total = 0, changed = 0;
  const chevron = '<svg class="chev" viewBox="0 0 8 8" aria-hidden="true"><path d="M2 1h1v1H2zM3 2h1v1H3zM4 3h1v2H4zM3 5h1v1H3zM2 6h1v1H2z"/></svg>';
  const groups = balance.groups.map((g) => {
    const hits = g.settings.filter((s) => matches(s, q));
    total += g.settings.length;
    changed += changedCount(g);
    shown += hits.length;
    if (!hits.length) return null;
    const details = el("details", `group balance-group${g.key.startsWith("shop-") ? " shop" : ""}`);
    details.open = !!q || balance.open.has(g.key);
    details.addEventListener("toggle", () => {
      if (q) return;
      if (details.open) balance.open.add(g.key); else balance.open.delete(g.key);
    });
    const summary = el("summary", "btn");
    summary.innerHTML = chevron;
    const n = changedCount(g);
    summary.append(el("span", "grow", g.title.toUpperCase()),
      el("span", "small", n ? `${n} CHANGED · ${g.settings.length}` : String(g.settings.length)));
    const body = el("div", "group-rows balance-rows");
    if (g.description) body.append(el("p", "dim balance-desc", g.description));
    if (g.key.startsWith("shop-")) body.append(...shopRows(hits));
    else body.append(...hits.map(settingRow));
    details.append(summary, body);
    return details;
  }).filter(Boolean);
  $("adminGroups").replaceChildren(...(groups.length ? groups : [el("p", "dim", "No setting matches the search.")]));
  $("adminCount").textContent = q ? `${shown} of ${total}` : `${total} settings · ${changed} changed`;
}

/** The shop: one card per item, its price, time and limit side by side and the description below. */
function shopRows(settings) {
  const items = new Map();
  for (const s of settings) {
    if (!items.has(s.section)) items.set(s.section, []);
    items.get(s.section).push(s);
  }
  return [...items].map(([name, list]) => {
    const card = el("div", "balance-item");
    card.append(el("span", "balance-item-name", name.toUpperCase()));
    const nums = el("div", "balance-item-nums");
    nums.append(...list.filter((s) => s.type !== "TEXT").map((s) => field(s, true)));
    card.append(nums, ...list.filter((s) => s.type === "TEXT").map((s) => field(s, true)));
    return card;
  });
}

function settingRow(s) {
  const row = el("div", "balance-row");
  const text = el("div", "balance-label");
  text.append(el("span", "", s.label + (isMs(s) ? " (s)" : "")));
  if (s.hint) text.append(el("span", "dim balance-hint", s.hint));
  row.append(text, field(s, false));
  return row;
}

/** An input for one setting: saved when it loses focus or on Enter; orange when it differs from the default. */
function field(s, labelled) {
  const wrap = el("label", `balance-field${s.overridden ? " changed" : ""}${s.type === "TEXT" ? " text" : ""}`);
  if (labelled) wrap.append(el("span", "balance-field-label", s.label + (isMs(s) ? " (s)" : "")));
  let input;
  if (s.type === "BOOLEAN") {
    input = el("select", "event-target");
    for (const v of ["true", "false"]) { const o = el("option", "", v.toUpperCase()); o.value = v; input.append(o); }
  } else {
    input = el("input", "event-target");
    input.type = "text";
    if (s.type !== "TEXT") input.inputMode = s.type.startsWith("INTEGER") && !isMs(s) ? "numeric" : "decimal";
    if (s.key.endsWith(".max-total")) input.placeholder = "no limit";
  }
  input.value = shownValue(s, s.value);
  input.setAttribute("aria-label", `${s.section ? s.section + ": " : ""}${s.label}`);
  const def = shownValue(s, s.defaultValue);
  wrap.title = `Default: ${def === "" ? "none" : def}${s.updatedBy ? ` · changed by ${s.updatedBy}` : ""}\n${s.key}`;
  const reset = el("button", "balance-reset", "↺");
  reset.type = "button";
  reset.title = `Back to the default (${def === "" ? "none" : def})`;
  reset.hidden = !s.overridden;
  reset.addEventListener("click", (e) => {
    e.preventDefault();
    saveSetting(s, null, wrap);
  });
  const save = () => {
    const v = sentValue(s, input.value);
    if (v === s.value) return;
    saveSetting(s, v, wrap);
  };
  input.addEventListener("change", save);
  input.addEventListener("keydown", (e) => { if (e.key === "Enter") { e.preventDefault(); input.blur(); } });
  wrap.append(input, reset);
  return wrap;
}

async function saveSetting(s, value, wrap) {
  try {
    const updated = value === null
      ? await api("DELETE", `/admin/balance/settings?key=${encodeURIComponent(s.key)}`)
      : await api("PUT", "/admin/balance/settings", { key: s.key, value });
    Object.assign(s, updated);
    toast(value === null ? `${s.section ? s.section + ": " : ""}${s.label} is back at ${shownValue(s, s.value) || "none"}.`
      : `${s.section ? s.section + ": " : ""}${s.label} is now ${shownValue(s, s.value) || "none"}.`);
  } catch (e) { toastError(e); }
  renderBalance();
  // keep the eye where it was: flash the field that just saved
  const again = [...document.querySelectorAll("#adminGroups .balance-field")].find((f) => f.title.endsWith(s.key));
  if (again) { again.classList.add("saved"); setTimeout(() => again.classList.remove("saved"), 1200); }
}

function initAdmin() {
  $("adminOpenBtn").addEventListener("click", openBalanceSheet);
  $("adminBackBtn").addEventListener("click", openMenu);
  $("adminSearch").addEventListener("input", () => { balance.query = $("adminSearch").value; renderBalance(); });
}

// ---------------------------------------------------------------------
// Boot
// ---------------------------------------------------------------------

function init() {
  restore();
  initTheme();
  initAuth();
  initLobby();
  initGame();
  initAdmin();
  initObserver();
  if (state.sessionToken) enterLobby();
  else showAuth();
}

init();
