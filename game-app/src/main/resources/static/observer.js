/* =====================================================================
   The observer screen: a wide, big-screen view of a game for someone who
   is not playing it. Public information only (the server sends nothing
   else): the news on the left, the world map in the middle and the
   scoreboard on the right.
   Loaded before app.js; it uses app.js's helpers ($, el, api, state, ...)
   only when called, never while loading.
   ===================================================================== */

const OBS_POLL_MS = 3000;
const OBS_TREND_MS = 5 * 60 * 1000;   // scoreboard arrows compare with five minutes ago
const OBS_NEW_MS = 12000;             // how long a fresh headline stays highlighted
const OBS_MOVE_LABEL = { ATTACK: "ARMY", LAUNCH_ASAT: "ANTI-SAT" };

const obs = {
  view: null,           // the latest ObserverView
  viewAt: 0,            // when it arrived (ms, our clock): countdowns run on from here
  poller: null,
  ticker: null,         // one-second timer for countdowns
  frame: null,          // requestAnimationFrame id for moving armies
  mapBuilt: false,
  seenNews: null,       // ids of headlines already shown (null until the first view)
  freshNews: new Map(), // id -> when it first appeared
  moveTotals: new Map(),// move id -> its whole journey in ms, to place it along the way
  history: [],          // [{ at, ranks: {playerId: rank} }] for the trend arrows
  durations: {},        // action type -> catalog duration (normal speed)
  sigs: {},
};

// ----- Entering and leaving -----

async function watchGame(gameId) {
  await api("POST", `/games/${gameId}/observers`);
  Object.assign(state, { observeGameId: gameId, gameId: null, playerId: null, isAdmin: false });
  persist();
  openObserver();
}

function openObserver() {
  gameListPoller.stop();
  lobbyPoller.stop();
  Object.assign(obs, { view: null, seenNews: null, history: [], sigs: {} });
  obs.freshNews.clear();
  obs.moveTotals.clear();
  show("observer");
  if (!obs.mapBuilt) {
    $("obsMapBase").innerHTML = worldMapSvg();
    obs.mapBuilt = true;
  }
  ann.known = null;   // the players already in the lobby are not announced again
  obs.lobbySeen = false;
  $("obsMarkers").replaceChildren();
  $("obsWars").replaceChildren();
  $("obsMoveLines").replaceChildren();
  $("obsFlashes").replaceChildren();
  loadMoveDurations();
  if (!obs.poller) {
    obs.poller = makePoller(pollObserver, OBS_POLL_MS);
    obs.ticker = makePoller(async () => tickObserver(), 1000);
    pollers.push(obs.poller, obs.ticker);
  }
  obs.poller.start();
  obs.ticker.start();
  openJukeboxScreen();
  startMoveAnimation();
}

function closeObserver() {
  dropStartSong();
  obs.poller?.stop();
  obs.ticker?.stop();
  closeJukeboxScreen();
  cancelAnimationFrame(obs.frame);
  obs.frame = null;
  state.observeGameId = null;
  persist();
  openMenu();
}

async function stopWatching() {
  const gameId = state.observeGameId;
  closeObserver();
  try {
    await api("DELETE", `/games/${gameId}/observers`);
  } catch (e) { toastError(e); }
}

/** Catalog durations for the moves the map draws, to know how far along its way each one is. */
async function loadMoveDurations() {
  if (Object.keys(obs.durations).length) return;
  try {
    const catalog = await api("GET", "/actions");
    for (const d of catalog) if (d.actionType in OBS_MOVE_LABEL) obs.durations[d.actionType] = d.durationMillis;
  } catch { /* the first sighting stands in for the start of the journey */ }
}

async function pollObserver() {
  let view;
  pollJukebox(state.observeGameId);
  try {
    view = await api("GET", `/games/${state.observeGameId}/observer-view`);
  } catch (e) {
    if (e.status === 403 || e.status === 404) {
      toast(e.status === 404 ? "That game no longer exists." : "You are no longer watching that game.", "error");
      closeObserver();
      return;
    }
    throw e;
  }
  obs.view = view;
  obs.viewAt = Date.now();
  renderObserver();
}

// ----- Helpers -----

const obsNations = () => new Map((obs.view?.nations || []).map((n) => [n.playerId, n]));
const obsName = (id) => obsNationName(obsNations().get(id)) || "A NATION";
const obsNationName = (n) => (n?.nickname ? n.nickname.toUpperCase() : formatNation(n?.nation));
const obsPaused = () => obs.view?.game.status !== "RUNNING";
const obsTickMs = () => obs.view?.game.tickDurationMillis || 5000;
/** Real time left on a countdown the server gave in ms, run on locally (it stands still while paused). */
const obsLeft = (ms) => Math.max(0, ms - (obsPaused() ? 0 : Date.now() - obs.viewAt));
const obsSpeed = () => {
  const g = obs.view?.game;
  return g?.normalTickMillis && g?.tickDurationMillis ? g.tickDurationMillis / g.normalTickMillis : 1;
};
const obsPopLevel = (p) => (p >= 50 ? "good" : p >= 25 ? "warn" : "bad");

/** Rebuilds a part of the screen only when what it shows has changed. */
function obsChanged(key, value) {
  const sig = JSON.stringify(value);
  if (obs.sigs[key] === sig) return false;
  obs.sigs[key] = sig;
  return true;
}

// ----- Rendering -----

function renderObserver() {
  const v = obs.view;
  const status = v.game.status;
  $("obsStatus").textContent = status === "LOBBY" ? "WAITING TO START" : status;
  $("obsStatus").className = `tag ${status === "RUNNING" ? "good" : status === "PAUSED" ? "warn" : "accent"}`;
  $("obsTick").textContent = `TICK ${v.game.currentTick}`;
  noteObserverRanks(v.nations);
  noteLobbyJoins(v);
  noteObserverStart(status);
  if (obsChanged("banners", [v.un, v.worldEvents, status])) renderObsBanners();
  renderObsNews();
  if (obsChanged("board", [v.nations, obs.history.length && obs.history[0].at])) renderObsBoard();
  if (obsChanged("clicks", [v.nations.map((n) => [n.playerId, n.clicks, n.actionsTaken]), v.game.currentTick, v.game.status])) renderObsClicks();
  if (obsChanged("markers", v.nations)) renderObsMarkers();
  if (obsChanged("wars", v.wars)) renderObsWars();
  if (obsChanged("alliances", [v.alliances, v.nations.map((n) => [n.playerId, n.nickname])])) renderObsAlliances();
  if (obsChanged("moves", v.inFlight.map((m) => m.id))) renderObsMoveLines();
  renderObsMapBanner();
  tickObserver();
}

/** Countdowns, once a second. */
function tickObserver() {
  tickJukeboxScreen();
  if (!obs.view) return;
  renderObsMoves();
  for (const row of document.querySelectorAll("#obsBanners [data-left]")) {
    row.textContent = fmtClock(obsLeft(Number(row.dataset.left)));
  }
  for (const li of document.querySelectorAll("#obsNews li.new")) {
    if (Date.now() - (obs.freshNews.get(li.dataset.id) || 0) > OBS_NEW_MS) li.classList.remove("new");
  }
}

function renderObsMapBanner() {
  const status = obs.view.game.status;
  const text = status === "PAUSED" ? "PAUSED" : status === "ENDED" ? "GAME OVER"
    : status === "LOBBY" ? "WAITING FOR THE GAME TO START" : "";
  $("obsMapBanner").hidden = !text;
  $("obsMapBanner").textContent = text;
}

/** World events and UN resolutions in force, and UN votes under way. */
function renderObsBanners() {
  const v = obs.view;
  const tick = v.worldEvents.currentTick;
  const rows = [];
  for (const e of v.worldEvents.events.filter((x) => x.inForce)) {
    const row = el("div", "obs-line");
    row.append(el("span", "tag warn", "WORLD"), el("span", "grow", (e.label || e.type).toUpperCase()
      + (e.targetPlayerId ? ` · ${obsName(e.targetPlayerId)}` : "")));
    if (e.effectiveUntilTick > tick) {
      const left = el("span", "obs-count");
      left.dataset.left = String((e.effectiveUntilTick - tick) * obsTickMs());
      row.append(left);
    }
    rows.push(row);
  }
  for (const p of v.un.proposals.filter((x) => x.status === "OPEN" || x.inForce)) {
    const row = el("div", "obs-line");
    const voting = p.status === "OPEN";
    row.append(el("span", `tag ${voting ? "accent" : "good"}`, voting ? "UN VOTE" : "UN"), el("span", "grow", obsUnTitle(p)));
    if (voting) row.append(el("span", "obs-votes", `${p.yesVotes ?? 0}–${p.noVotes ?? 0}`));
    const until = voting ? p.closesTick : p.effectiveUntilTick;
    if (until != null && until > v.un.currentTick) {
      const left = el("span", "obs-count");
      left.dataset.left = String((until - v.un.currentTick) * obsTickMs());
      row.append(left);
    }
    rows.push(row);
  }
  $("obsBanners").replaceChildren(...(rows.length ? rows : [el("p", "dim", "Nothing in force.")]));
}

function obsUnTitle(p) {
  const label = p.type.replaceAll("_", " ");
  if (p.type === "REPEAL") return "REPEAL OF A RESOLUTION";
  if (!p.targetPlayerId) return label;
  const prep = p.type === "AID_PACKAGE" || p.type === "PEACEKEEPING_MISSION" ? "FOR" : "ON";
  return `${label} ${prep} ${obsName(p.targetPlayerId)}`;
}

/** Armies on the march and anti-satellite missiles, with their countdowns. */
function renderObsMoves() {
  const moves = obs.view.inFlight;
  if (!moves.length) {
    if (obsChanged("moveList", [])) $("obsMoves").replaceChildren(el("p", "dim", "No army on the march."));
    return;
  }
  obsChanged("moveList", moves.map((m) => m.id));
  $("obsMoves").replaceChildren(...moves.map((m) => {
    const row = el("div", `obs-line move-${m.actionType === "ATTACK" ? "march" : "asat"}`);
    row.append(el("span", `tag ${m.actionType === "ATTACK" ? "bad" : "accent"}`, OBS_MOVE_LABEL[m.actionType] || m.actionType),
      el("span", "grow", `${obsName(m.actorPlayerId)} → ${obsName(m.targetPlayerId)}`),
      el("span", "obs-count", fmtClock(obsLeft(m.landsInMillis))));
    return row;
  }));
}

/** Alliances are public: each one's name, its leader (★) and its members, oldest alliance first. */
function renderObsAlliances() {
  const list = obs.view.alliances || [];
  $("obsAlliancesTitle").textContent = list.length ? `ALLIANCES ${list.length}` : "ALLIANCES";
  if (!list.length) {
    $("obsAlliances").replaceChildren(el("p", "dim", "No alliances yet."));
    return;
  }
  $("obsAlliances").replaceChildren(...list.map((a) => {
    const row = el("div", "obs-alliance");
    const head = el("div", "obs-line");
    head.append(el("span", "tag accent", `${a.members.length}`), el("span", "grow obs-alliance-name", a.name));
    const members = el("div", "alliance-members");
    for (const m of a.members) {
      const lead = m.playerId === a.leaderPlayerId;
      members.append(el("span", `chip${lead ? " lead" : ""}`, `${lead ? "★ " : ""}${obsName(m.playerId)}`));
    }
    row.append(head, members);
    return row;
  }));
}

/** Public news, newest first; fresh headlines glow for a while, and strikes flash on the map. */
function renderObsNews() {
  const news = obs.view.news;
  const first = obs.seenNews === null;
  if (first) obs.seenNews = new Set();
  const now = Date.now();
  for (const n of news) {
    if (obs.seenNews.has(n.id)) continue;
    obs.seenNews.add(n.id);
    if (first) continue;
    obs.freshNews.set(n.id, now);
    flashForNews(n);
  }
  if (!obsChanged("news", news.map((n) => n.id))) return;
  if (!news.length) {
    $("obsNews").replaceChildren(el("li", "dim", "No news yet."));
    return;
  }
  const kind = { ATTACK: "bad", UN: "accent", WORLD: "warn", DIPLOMACY: "good", GAME_STARTED: "good" };
  $("obsNews").replaceChildren(...news.map((n) => {
    const fresh = now - (obs.freshNews.get(n.id) || 0) < OBS_NEW_MS;
    const li = el("li", fresh ? "new" : "");
    li.dataset.id = n.id;
    li.append(el("span", `tag ${kind[n.type] || ""}`, n.type === "GAME_STARTED" ? "START" : n.type),
      el("span", "obs-headline", n.headline));
    return li;
  }));
}

/** Remembers the ranks, to show who climbed or fell over the last five minutes. */
function noteObserverRanks(nations) {
  const now = Date.now();
  obs.history.push({ at: now, ranks: Object.fromEntries(nations.map((n) => [n.playerId, n.rank])) });
  while (obs.history.length > 2 && now - obs.history[1].at >= OBS_TREND_MS) obs.history.shift();
}

/** Party statistics: who clicks the most, and who takes the most actions a minute. At the end: the awards. */
function renderObsClicks() {
  const v = obs.view;
  const { clicks, apm } = clickAwards(v.nations, v.game);
  const over = v.game.status === "ENDED";
  $("obsClicksTitle").textContent = over ? "THE CLICK AWARDS" : "CLICK-O-METER";
  const list = (title, rows, value) => {
    const box = el("div", "obs-click-list");
    box.append(el("span", "hd obs-click-head", title));
    const ol = el("ol", "obs-click-rows");
    for (const n of rows.slice(0, over ? 1 : 3)) {
      const li = el("li");
      li.append(el("span", "grow", obsNationName(n)), el("span", "obs-count", value(n)));
      ol.append(li);
    }
    box.append(ol);
    return box;
  };
  $("obsClicks").replaceChildren(
    list(over ? "GOLDEN MOUSE · MOST CLICKS" : "MOST CLICKS", clicks,
      (n) => `${(n.clicks || 0).toLocaleString("en-US")} · ${perMinute(n.clicks, v.game).toFixed(0)}/MIN`),
    list(over ? "SPEED DEMON · ACTIONS/MIN" : "ACTIONS PER MINUTE", apm,
      (n) => `${perMinute(n.actionsTaken, v.game).toFixed(1)} APM`));
}

function renderObsBoard() {
  const then = obs.history[0]?.ranks || {};
  $("obsBoard").replaceChildren(...obs.view.nations.map((n) => {
    const li = el("li", n.eliminated ? "out" : "");
    const flag = el("span", "flag");
    flag.dataset.nation = n.nation || "";
    flag.setAttribute("aria-hidden", "true");
    li.append(el("span", "obs-rank", n.eliminated ? "–" : `${n.rank}`));
    const face = avatarEl(n);
    if (face) li.append(face);
    const who = el("span", "obs-who");
    who.append(el("span", "obs-nation", obsNationName(n)), el("span", "obs-user dim", n.username || ""));
    if (!n.eliminated) who.append(defconBadge(n.defcon));   // under the name, so it never squeezes it
    li.append(flag, who);
    const before = then[n.playerId];
    if (!n.eliminated && before && before !== n.rank) {
      li.append(el("span", `obs-trend ${before > n.rank ? "up" : "down"}`, before > n.rank ? "▲" : "▼"));
    }
    const score = el("span", "obs-score");
    const value = el("span", "obs-value", fmtCash(n.score ?? 0));
    value.title = `Score · palace worth ${fmtCash(n.palaceValue ?? 0)}`;
    score.append(value);
    if (n.eliminated) {
      score.append(el("span", "tag bad", "FALLEN"));
    } else {
      const bar = el("span", "obs-pop");
      const fill = el("span", obsPopLevel(n.popularity));
      fill.style.width = `${Math.min(100, n.popularity)}%`;
      bar.append(fill);
      score.append(bar, el("span", "obs-pct", `${n.popularity}%`));
    }
    li.append(score);
    return li;
  }));
}

// ----- The map -----

/** Where a nation sits, as a share of the map's width and height (for the HTML markers). */
function spotOf(nation) {
  const spot = NATION_SPOTS[nation];
  if (!spot) return null;
  const [x, y] = mapPoint(spot);
  return { x, y, left: (x / MAP_W) * 100, top: (y / MAP_H) * 100 };
}

function renderObsMarkers() {
  $("obsMarkers").replaceChildren(...obs.view.nations.filter((n) => spotOf(n.nation)).map((n) => {
    const spot = spotOf(n.nation);
    const m = el("div", `obs-marker ${n.eliminated ? "out" : obsPopLevel(n.popularity)}`);
    m.style.left = `${spot.left}%`;
    m.style.top = `${spot.top}%`;
    m.dataset.player = n.playerId;
    const flag = el("span", "flag");
    flag.dataset.nation = n.nation;
    const tag = el("span", "obs-tag pos-s");
    tag.append(flag, el("span", "obs-marker-name", NATION_CODES[n.nation] || formatNation(n.nation)));
    // A raised alert shows on the map too: a number beside the nation's code.
    if (!n.eliminated && (n.defcon ?? 5) < 5) tag.append(el("span", `defcon d${n.defcon}`, `D${n.defcon}`));
    m.append(el("span", "obs-dot"), tag);
    m.title = `#${n.rank} ${obsNationName(n)}${n.username ? ` · ${n.username}` : ""}`
      + (n.eliminated ? " · fallen" : ` · ${n.popularity}% · DEFCON ${n.defcon ?? 5}`);
    return m;
  }));
  layoutObsMarkers();
}

/** Where a label may sit around its nation's dot, in order of preference; then the same again, further out (twice). */
const TAG_PLACES = ["s", "n", "e", "w", "se", "ne", "sw", "nw"];

const overlapArea = (a, b) => Math.max(0, Math.min(a.right, b.right) - Math.max(a.left, b.left))
  * Math.max(0, Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top));

/**
 * Places each nation's label around its dot so labels don't cover each other, other dots or run off the map.
 * Neighbours such as Israel, Iran, Pakistan and India sit close together, and how close depends on the screen,
 * so this measures and tries each place in turn (the most crowded nations first), keeping the first that is free, or else the least
 * crowded one. Runs whenever the markers change and when the map changes size.
 */
function layoutObsMarkers() {
  if (!$("obsMap").getBoundingClientRect().width) return;
  // Flag and code if they all fit; else the code alone.
  $("obsMarkers").classList.remove("compact");
  if (placeObsTags() > 0) {
    $("obsMarkers").classList.add("compact");
    placeObsTags();
  }
}

/** Places every label, returning how much they still collide (0: not at all). */
function placeObsTags() {
  const bounds = $("obsMap").getBoundingClientRect();
  let collisions = 0;
  const dots = [...document.querySelectorAll("#obsMarkers .obs-dot")].map((d) => d.getBoundingClientRect());
  const taken = [...dots];
  // The most crowded first, while they still have the most room to choose from.
  const crowd = (i) => dots.filter((d) => Math.hypot(d.x - dots[i].x, d.y - dots[i].y) < 160).length;
  const tags = [...document.querySelectorAll("#obsMarkers .obs-tag")]
    .map((tag, i) => ({ tag, crowd: crowd(i), i }))
    .sort((a, b) => b.crowd - a.crowd || a.i - b.i)
    .map((t) => t.tag);
  for (const tag of tags) {
    let best = null;
    search:
    for (const ring of ["", " far", " farther"]) {
      for (const place of TAG_PLACES) {
        tag.className = `obs-tag pos-${place}${ring}`;
        const r = tag.getBoundingClientRect();
        const offMap = Math.max(0, bounds.left - r.left) + Math.max(0, r.right - bounds.right)
          + Math.max(0, bounds.top - r.top) + Math.max(0, r.bottom - bounds.bottom);
        const cost = taken.reduce((sum, t) => sum + overlapArea(r, t), 0) + offMap * 1000;
        if (!best || cost < best.cost) best = { cost, className: tag.className, rect: r };
        if (cost === 0) break search;
      }
    }
    tag.className = best.className;
    taken.push(best.rect);
    collisions += best.cost;
    drawLeader(tag.parentElement, tag);
  }
  return collisions;
}

/** A thin line from the dot to its label, when the label had to move away from it. */
function drawLeader(marker, tag) {
  let line = marker.querySelector(".obs-leader");
  const at = marker.getBoundingClientRect();   // the marker is a zero-size point on the map
  const r = tag.getBoundingClientRect();
  const x = Math.max(r.left, Math.min(at.left, r.right)) - at.left;
  const y = Math.max(r.top, Math.min(at.top, r.bottom)) - at.top;
  const length = Math.hypot(x, y);
  if (length < 20) {
    line?.remove();
    return;
  }
  if (!line) {
    line = el("span", "obs-leader");
    marker.prepend(line);   // under the dot
  }
  line.style.width = `${length.toFixed(1)}px`;
  line.style.transform = `rotate(${Math.atan2(y, x).toFixed(3)}rad)`;
}

const SVG_NS = "http://www.w3.org/2000/svg";
function svgEl(tag, attrs) {
  const node = document.createElementNS(SVG_NS, tag);
  for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
  return node;
}

/** A gentle arc from one nation to another, bowed upwards (northwards). */
function arcPath(fromId, toId) {
  const nations = obsNations();
  const a = spotOf(nations.get(fromId)?.nation);
  const b = spotOf(nations.get(toId)?.nation);
  if (!a || !b) return null;
  const mx = (a.x + b.x) / 2;
  const my = (a.y + b.y) / 2 - Math.max(20, Math.hypot(b.x - a.x, b.y - a.y) * 0.25);
  return `M${a.x.toFixed(1)} ${a.y.toFixed(1)} Q${mx.toFixed(1)} ${my.toFixed(1)} ${b.x.toFixed(1)} ${b.y.toFixed(1)}`;
}

function renderObsWars() {
  $("obsWars").replaceChildren(...obs.view.wars.map((w) => {
    const d = arcPath(w.playerA, w.playerB);
    return d ? svgEl("path", { d, class: "war-line" }) : null;
  }).filter(Boolean));
}

function renderObsMoveLines() {
  const g = $("obsMoveLines");
  g.replaceChildren();
  for (const m of obs.view.inFlight) {
    const d = arcPath(m.actorPlayerId, m.targetPlayerId);
    if (!d) continue;
    if (!obs.moveTotals.has(m.id)) {
      const known = (obs.durations[m.actionType] || 0) * obsSpeed();
      obs.moveTotals.set(m.id, Math.max(known, m.landsInMillis, 1));
    }
    const kind = m.actionType === "ATTACK" ? "march" : "asat";
    const line = svgEl("path", { d, class: `move-line ${kind}` });
    const dot = svgEl("circle", { r: kind === "march" ? 7 : 5, class: `move-dot ${kind}` });
    dot.dataset.move = m.id;
    g.append(line, dot);
  }
  placeMoveDots();
}

/** Puts each army or missile where it should be along its arc, from the time it has left. */
function placeMoveDots() {
  if (!obs.view) return;
  const byId = new Map(obs.view.inFlight.map((m) => [m.id, m]));
  for (const dot of document.querySelectorAll("#obsMoveLines .move-dot")) {
    const m = byId.get(dot.dataset.move);
    const line = dot.previousSibling;
    if (!m || !line) continue;
    const total = obs.moveTotals.get(m.id) || 1;
    const done = Math.min(1, Math.max(0, 1 - obsLeft(m.landsInMillis) / total));
    const p = line.getPointAtLength(line.getTotalLength() * done);
    dot.setAttribute("cx", p.x.toFixed(1));
    dot.setAttribute("cy", p.y.toFixed(1));
  }
}

function startMoveAnimation() {
  cancelAnimationFrame(obs.frame);
  const reduce = window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
  const step = () => {
    if ($("observer").hidden) { obs.frame = null; return; }   // logged out or left: stop drawing
    placeMoveDots();
    obs.frame = reduce ? null : requestAnimationFrame(step);
  };
  step();
}

/** A strike that lands lights up its target: a battle a red burst, a nuke a blinding flash. */
function flashForNews(n) {
  if (n.type !== "ATTACK" || !n.targetPlayerId) return;
  const spot = spotOf(obsNations().get(n.targetPlayerId)?.nation);
  if (!spot) return;
  const nuke = /warhead/i.test(n.headline);
  const kind = nuke ? "nuke" : "battle";
  const g = svgEl("g", { class: `flash ${kind}`, transform: `translate(${spot.x.toFixed(1)} ${spot.y.toFixed(1)})` });
  g.append(svgEl("circle", { r: nuke ? 60 : 26, class: "flash-ring" }), svgEl("circle", { r: nuke ? 26 : 10, class: "flash-core" }));
  $("obsFlashes").append(g);
  setTimeout(() => g.remove(), nuke ? 4000 : 2500);
}

// ----- The stadium announcer: every player who joins the lobby gets a booming welcome -----
//
// The server has ElevenLabs speak "Give a hand to player NAME, who just joined the game!!!" (once per name); here the
// clip is made bigger: five semitones deeper at nearly the same speed (time-squeezed, then played slower), bass up,
// highs softened, PA echoes off the far stands, a long stadium reverb, an electric teleport arrival first and a crowd
// roaring underneath. The jukebox ducks while the announcer speaks. Sound follows "Play music on this screen"; the card
// shows either way. Without a voice (no API key on the server, or ElevenLabs failed) the announcement is skipped.

const ANN = {
  pitch: 0.75,       // the voice plays at 0.75x: five semitones down...
  tempo: 0.93,       // ...and ends up at 93% of its speed (squeezed first, so it does not drag)
  reverbSeconds: 3.2,
  wet: 0.35,         // reverb level against the dry voice
  echoes: [[0.08, 0.45], [0.17, 0.35], [0.30, 0.25], [0.48, 0.15], [0.70, 0.08]],   // PA slaps: [seconds, level]
  hornLead: 1.3,     // seconds of teleport arrival before the voice
  minCardMs: 5000,
};
const ann = { known: null, queue: [], busy: false, ctx: null, reverb: null, gameId: null };
/** The observer's own ElevenLabs key, kept in this browser only and sent with each announcement request. */
const ANN_KEY = "xmas.announcerKey";
const ANN_KEY_PATTERN = /^[A-Za-z0-9_-]{16,200}$/;   // what the server accepts as a key

function announcerKey() {
  try { return localStorage.getItem(ANN_KEY) || ""; } catch { return ""; }
}

function setAnnouncerKey(key) {
  try {
    if (key) localStorage.setItem(ANN_KEY, key); else localStorage.removeItem(ANN_KEY);
  } catch { /* private mode: the key lasts until the page closes */ }
  renderAnnouncerKey();
}

function renderAnnouncerKey() {
  const key = announcerKey();
  $("obsAnnKey").textContent = key ? "VOICE KEY \u2713" : "VOICE KEY";
  $("obsKeyState").textContent = key
    ? `A key ending in ...${key.slice(-4)} is saved on this screen.`
    : "No key saved here: the announcer speaks only if the server has a key of its own.";
  $("obsKeyRemove").hidden = !key;
}

function openAnnouncerKey() {
  renderAnnouncerKey();
  $("obsKeyInput").value = "";
  $("obsKey").hidden = false;
  $("obsKeyInput").focus();
}

function closeAnnouncerKey() {
  $("obsKeyInput").value = "";
  $("obsKey").hidden = true;
}

function initAnnouncer() {
  // Browsers only play sound after a tap (unless the kiosk browser was started to allow it): try again on each tap.
  document.addEventListener("pointerdown", () => {
    if (!$("observer").hidden) openAnnouncerAudio();
  });
  $("obsAnnTest").addEventListener("click", () => {
    const nations = obs.view?.nations || [];
    const latest = nations[nations.length - 1];
    if (!latest) { toast("Nobody has joined yet: the announcer needs a player to welcome.", "info"); return; }
    announceJoin({ ...latest, test: true });
  });
  $("obsAnnKey").addEventListener("click", openAnnouncerKey);
  for (const node of document.querySelectorAll("[data-close-key]")) node.addEventListener("click", closeAnnouncerKey);
  $("obsKeyForm").addEventListener("submit", (e) => {
    e.preventDefault();
    const key = $("obsKeyInput").value.trim();
    if (!ANN_KEY_PATTERN.test(key)) {
      toast("That does not look like an ElevenLabs API key: paste the whole key.", "error");
      return;
    }
    setAnnouncerKey(key);
    closeAnnouncerKey();
    toast("Voice key saved on this screen. Try TEST ANNOUNCER.", "info");
  });
  $("obsKeyRemove").addEventListener("click", () => {
    setAnnouncerKey("");
    closeAnnouncerKey();
    toast("Voice key removed from this screen.", "info");
  });
  renderAnnouncerKey();
}

function openAnnouncerAudio() {
  try {
    ann.ctx = ann.ctx || new (window.AudioContext || window.webkitAudioContext)();
    if (ann.ctx.state === "suspended") ann.ctx.resume();
  } catch { /* no audio */ }
}

/** Players new since the last look: welcomed while the game is still in the lobby (never those already there). */
function noteLobbyJoins(v) {
  const ids = v.nations.map((n) => n.playerId);
  if (ann.known === null || ann.gameId !== state.observeGameId) {
    ann.known = new Set(ids);
    ann.gameId = state.observeGameId;
    return;
  }
  for (const n of v.nations) {
    if (ann.known.has(n.playerId)) continue;
    ann.known.add(n.playerId);
    if (v.game.status === "LOBBY") announceJoin(n);
  }
}

function announceJoin(n) {
  ann.queue.push(n);
  if (!ann.busy) nextAnnouncement();
}

async function nextAnnouncement() {
  const n = ann.queue.shift();
  if (!n) {
    ann.busy = false;
    $("obsAnnounce").hidden = true;
    return;
  }
  ann.busy = true;
  const name = n.username || "A NEW PLAYER";
  // The clip first, so the card can show the words the announcer says. No clip (no key, or the voice failed): skip.
  const clip = await announcementClip(n);
  if (!clip) {
    if (n.test) {
      toast(announcerKey()
        ? "No voice: ElevenLabs did not accept the key saved here, or could not be reached."
        : "No voice: set VOICE KEY with your ElevenLabs key (the server has none of its own).", "error");
    }
    nextAnnouncement();
    return;
  }
  const [kicker, sub] = announcementWords(clip?.text, name);
  $("obsAnnKicker").textContent = kicker;
  $("obsAnnSub").textContent = sub;
  $("obsAnnName").textContent = name.toUpperCase();
  $("obsAnnAvatar").hidden = !n.avatarUrl;
  if (n.avatarUrl) $("obsAnnAvatar").src = state.baseUrl + n.avatarUrl;
  const box = $("obsAnnounce");
  box.hidden = false;
  box.classList.remove("show");
  void box.offsetWidth;   // restart the entrance
  box.classList.add("show");
  let seconds = 0;
  try {
    if (jukeboxHere()) openAnnouncerAudio();
    if (jukeboxHere() && ann.ctx?.state === "running") seconds = await playAnnouncement(clip?.mp3);
  } catch { /* the card still shows */ }
  await new Promise((r) => setTimeout(r, Math.max(ANN.minCardMs, seconds * 1000)));
  nextAnnouncement();
}

/** The spoken welcome ({text, mp3}), or null when there is none to play (no voice, or it failed). */
async function announcementClip(n) {
  try {
    const headers = { "X-Session-Token": state.sessionToken };
    const key = announcerKey();
    if (key) headers["X-ElevenLabs-Key"] = key;
    const res = await fetch(`${state.baseUrl}/games/${state.observeGameId}/players/${n.playerId}/join-announcement`,
      { headers });
    if (res.status !== 200) return null;   // 204: the server has no announcer voice
    const text = decodeURIComponent((res.headers.get("X-Announcement-Text") || "").replace(/\+/g, " "));
    return { text, mp3: await res.arrayBuffer() };
  } catch { return null; }
}

/** The words around the name on the card: "MAKE SOME NOISE FOR" / NAME / "!". */
function announcementWords(text, name) {
  const at = text ? text.indexOf(name) : -1;
  if (at < 0) return ["GIVE A HAND TO", "WHO JUST JOINED THE GAME!"];
  const tidy = (s) => s.replace(/\.\.\./g, "…").replace(/^[\s,…]+|[\s,]+$/g, "").replace(/!+/g, "!").toUpperCase();
  return [tidy(text.slice(0, at)), tidy(text.slice(at + name.length)).replace(/^!$/, "")];
}

/** Plays horn, crowd and (if there is a clip) the deepened voice in the stadium; returns how long it all takes. */
async function playAnnouncement(mp3) {
  const ctx = ann.ctx;
  const t = ctx.currentTime + 0.05;
  const out = ctx.createDynamicsCompressor();
  out.threshold.value = -8;
  out.ratio.value = 3;
  out.connect(ctx.destination);
  const reverb = ctx.createConvolver();
  reverb.buffer = ann.reverb || (ann.reverb = stadiumImpulse(ctx, ANN.reverbSeconds));
  const wet = ctx.createGain();
  wet.gain.value = ANN.wet;
  reverb.connect(wet).connect(out);
  // The PA's echoes off the far stands: distinct slaps that also feed the hall.
  const echoes = ctx.createGain();
  for (const [seconds, level] of ANN.echoes) {
    const delay = ctx.createDelay(1);
    delay.delayTime.value = seconds;
    const gain = ctx.createGain();
    gain.gain.value = level;
    echoes.connect(delay).connect(gain);
    gain.connect(out);
    gain.connect(reverb);
  }

  teleportArrival(ctx, t, out, reverb);
  let voiceSeconds = 0;
  if (mp3) {
    const decoded = await ctx.decodeAudioData(mp3);
    const src = ctx.createBufferSource();
    src.buffer = squeeze(ctx, decoded, ANN.tempo / ANN.pitch);
    src.playbackRate.value = ANN.pitch;
    const lowpass = ctx.createBiquadFilter();
    lowpass.type = "lowpass";
    lowpass.frequency.value = 7000;
    const bass = ctx.createBiquadFilter();
    bass.type = "lowshelf";
    bass.frequency.value = 100;
    bass.gain.value = 10;
    const dry = ctx.createGain();
    dry.gain.value = 0.9;
    src.connect(lowpass).connect(bass);
    bass.connect(dry).connect(out);
    bass.connect(echoes);
    bass.connect(reverb);
    src.start(t + ANN.hornLead);
    voiceSeconds = src.buffer.duration / ANN.pitch;
  }
  const total = ANN.hornLead + voiceSeconds + ANN.reverbSeconds * 0.6;
  crowdRoar(ctx, t, total, out);
  duckJukebox(total);
  return total;
}

/** Speeds a recording up without changing its pitch (overlap-add with a search for the best fit: WSOLA). */
function squeeze(ctx, buffer, speed) {
  const N = 2048;
  const hop = N / 2;
  const tolerance = 400;
  const win = new Float32Array(N).map((_, i) => 0.5 - 0.5 * Math.cos((2 * Math.PI * i) / (N - 1)));
  const frames = Math.floor((buffer.length - N - tolerance) / (hop * speed));
  const length = frames * hop + N;
  const result = ctx.createBuffer(buffer.numberOfChannels, Math.max(1, length), buffer.sampleRate);
  const guide = buffer.getChannelData(0);
  const positions = [];
  let previous = 0;
  for (let k = 0; k < frames; k++) {
    const nominal = Math.round(k * hop * speed);
    let best = nominal;
    if (k > 0) {
      const natural = previous + hop;   // where the last frame would have carried on
      let bestScore = -Infinity;
      for (let d = -tolerance; d <= tolerance; d += 4) {
        const p = nominal + d;
        if (p < 0 || p + N > guide.length || natural + N > guide.length) continue;
        let score = 0;
        for (let i = 0; i < N / 2; i += 8) score += guide[natural + i] * guide[p + i];
        if (score > bestScore) { bestScore = score; best = p; }
      }
    }
    positions.push(best);
    previous = best;
  }
  for (let c = 0; c < buffer.numberOfChannels; c++) {
    const input = buffer.getChannelData(c);
    const output = result.getChannelData(c);
    const weight = new Float32Array(length);
    positions.forEach((pos, k) => {
      for (let i = 0; i < N; i++) {
        output[k * hop + i] += input[pos + i] * win[i];
        weight[k * hop + i] += win[i];
      }
    });
    for (let i = 0; i < length; i++) if (weight[i] > 1e-3) output[i] /= weight[i];
  }
  return result;
}

/** A big hall's echo: stereo noise that dies away over the given seconds, after a short pre-delay. */
function stadiumImpulse(ctx, seconds) {
  const rate = ctx.sampleRate;
  const preDelay = Math.round(rate * 0.04);
  const length = Math.round(rate * seconds);
  const impulse = ctx.createBuffer(2, length, rate);
  for (let c = 0; c < 2; c++) {
    const d = impulse.getChannelData(c);
    for (let i = preDelay; i < length; i++) {
      const x = (i - preDelay) / (length - preDelay);
      d[i] = (Math.random() * 2 - 1) * Math.pow(1 - x, 3.5) * (0.6 + 0.4 * Math.exp(-x * 6));
    }
  }
  return impulse;
}

/** An electric teleport arrival: an arc that buzzes and crackles ever harder, then one big snapping crack on landing. */
function teleportArrival(ctx, t, out, reverb) {
  const land = t + 0.95;   // the moment the player materialises
  const rate = ctx.sampleRate;
  const bus = ctx.createGain();
  bus.gain.value = 0.9;
  bus.connect(out);
  bus.connect(reverb);

  // A random 0..1 flicker per few milliseconds, the way an arc sputters.
  const flicker = (sec, stepMs, rise) => {
    const n = Math.round(rate * sec);
    const step = Math.round(rate * stepMs / 1000);
    const env = new Float32Array(n);
    let level = 0;
    for (let i = 0; i < n; i++) {
      if (i % step === 0) {
        const p = rise(i / rate);
        level = Math.random() < p ? 0.3 + Math.random() * 0.7 : Math.random() * 0.15;
      }
      env[i] = level;
    }
    return env;
  };
  const charge = (s) => (s < 0.95 ? 0.15 + 0.8 * (s / 0.95) ** 1.5 : Math.max(0, 0.9 * Math.exp(-(s - 0.95) * 5)));

  // The hum: a distorted 100 Hz buzz with its harmonics, sputtering with the arc.
  const humSeconds = 1.5;
  const humEnv = flicker(humSeconds, 12, charge);
  const hum = ctx.createBuffer(1, humEnv.length, rate);
  const h = hum.getChannelData(0);
  for (let i = 0; i < h.length; i++) {
    const s = i / rate;
    const raw = Math.sin(2 * Math.PI * 100 * s) + 0.6 * Math.sin(2 * Math.PI * 150 * s + 1) + 0.4 * Math.sin(2 * Math.PI * 300 * s);
    h[i] = Math.tanh(raw * 3) * humEnv[i];
  }
  const humSrc = ctx.createBufferSource();
  humSrc.buffer = hum;
  const humTone = ctx.createBiquadFilter();
  humTone.type = "lowpass";
  humTone.frequency.value = 2200;
  const humGain = ctx.createGain();
  humGain.gain.value = 0.28;
  humSrc.connect(humTone).connect(humGain).connect(bus);
  humSrc.start(t);

  // The crackle: raw noise in short bursts of every length, denser as the charge builds; a storm right after landing.
  const crackSeconds = 1.8;
  const cracks = ctx.createBuffer(2, Math.round(rate * crackSeconds), rate);
  for (let c = 0; c < 2; c++) {
    const d = cracks.getChannelData(c);
    let i = 0;
    while (i < d.length) {
      const s = i / rate;
      const intensity = charge(s);
      const gapMs = 4 + (1 - intensity) * 60 * Math.random();
      i += Math.round(rate * gapMs / 1000);
      const burst = Math.round(rate * (0.5 + Math.random() * (Math.random() < 0.2 ? 25 : 6)) / 1000);
      const amp = (0.3 + Math.random() * 0.7) * Math.min(1, intensity + 0.1);
      for (let k = 0; k < burst && i + k < d.length; k++) {
        d[i + k] += (Math.random() * 2 - 1) * amp * (1 - k / burst) ** 0.5;
      }
      i += burst;
    }
  }
  const crackSrc = ctx.createBufferSource();
  crackSrc.buffer = cracks;
  const crackLow = ctx.createBiquadFilter();
  crackLow.type = "highpass";
  crackLow.frequency.value = 350;
  const crackBody = ctx.createBiquadFilter();
  crackBody.type = "peaking";
  crackBody.frequency.value = 1800;
  crackBody.gain.value = 6;
  const crackGain = ctx.createGain();
  crackGain.gain.value = 0.55;
  crackSrc.connect(crackLow).connect(crackBody).connect(crackGain).connect(bus);
  crackSrc.start(t);

  // The landing: one big snapping crack of noise that darkens as it dies, over a low thump.
  const snapLength = Math.round(rate * 0.5);
  const snap = ctx.createBuffer(2, snapLength, rate);
  for (let c = 0; c < 2; c++) {
    const d = snap.getChannelData(c);
    for (let i = 0; i < snapLength; i++) d[i] = (Math.random() * 2 - 1) * Math.exp(-i / (rate * 0.06));
  }
  const snapSrc = ctx.createBufferSource();
  snapSrc.buffer = snap;
  const snapTone = ctx.createBiquadFilter();
  snapTone.type = "lowpass";
  snapTone.frequency.setValueAtTime(9000, land);
  snapTone.frequency.exponentialRampToValueAtTime(500, land + 0.4);
  const snapGain = ctx.createGain();
  snapGain.gain.value = 0.8;
  snapSrc.connect(snapTone).connect(snapGain).connect(bus);
  snapSrc.start(land);
  const thump = ctx.createOscillator();
  thump.type = "sine";
  thump.frequency.setValueAtTime(100, land);
  thump.frequency.exponentialRampToValueAtTime(38, land + 0.35);
  const thumpGain = ctx.createGain();
  thumpGain.gain.setValueAtTime(0.0001, land);
  thumpGain.gain.exponentialRampToValueAtTime(0.8, land + 0.01);
  thumpGain.gain.exponentialRampToValueAtTime(0.0001, land + 0.5);
  thump.connect(thumpGain).connect(bus);
  thump.start(land);
  thump.stop(land + 0.55);
}

/** A crowd that roars up with the horn, cheers under the voice and dies away with the echo. */
function crowdRoar(ctx, t, seconds, out) {
  const rate = ctx.sampleRate;
  const length = Math.round(rate * (seconds + 0.5));
  const noise = ctx.createBuffer(2, length, rate);
  for (let c = 0; c < 2; c++) {
    const d = noise.getChannelData(c);
    let a = 0;
    let b = 0;
    for (let i = 0; i < length; i++) {
      // Rumbling, uneven noise: many voices, rising and falling.
      a = 0.97 * a + 0.03 * (Math.random() * 2 - 1);
      b = 0.6 * b + 0.4 * (Math.random() * 2 - 1);
      d[i] = (a * 3 + b * 0.5) * (0.75 + 0.25 * Math.sin(i / rate * (5 + c)));
    }
  }
  const src = ctx.createBufferSource();
  src.buffer = noise;
  const band = ctx.createBiquadFilter();
  band.type = "bandpass";
  band.frequency.value = 900;
  band.Q.value = 0.5;
  const gain = ctx.createGain();
  gain.gain.setValueAtTime(0.0001, t);
  gain.gain.exponentialRampToValueAtTime(0.5, t + 1.0);                      // the roar as the player lands
  gain.gain.exponentialRampToValueAtTime(0.16, t + ANN.hornLead + 0.6);      // hushed under the voice
  gain.gain.exponentialRampToValueAtTime(0.55, t + seconds - ANN.reverbSeconds * 0.6 + 0.2);   // the cheer at the name's end
  gain.gain.exponentialRampToValueAtTime(0.0001, t + seconds + 0.4);
  src.connect(band).connect(gain).connect(out);
  src.start(t);
}

/** Fades the jukebox down while the announcer speaks, and back up as the echo dies away. */
function duckJukebox(seconds) {
  fadeJukebox(20, 1200);
  clearTimeout(ann.unduck);
  ann.unduck = setTimeout(() => fadeJukebox(100, 2500), Math.max(0, seconds * 1000 - 1500));
}

/** Moves the jukebox's volume to a level (0-100) over the given time, in small steps. */
function fadeJukebox(target, ms) {
  clearInterval(ann.fade);
  const from = jb.volume;
  const started = Date.now();
  ann.fade = setInterval(() => {
    const k = Math.min(1, (Date.now() - started) / ms);
    jb.volume = Math.round(from + (target - from) * k);
    try { jb.player?.setVolume(jb.volume); } catch { /* no player */ }
    if (k >= 1) clearInterval(ann.fade);
  }, 50);
}

/**
 * The big screen counts down to the start with the players: it loads the countdown song while the game waits in the
 * lobby, and when the game master starts it, the jukebox fades away under the countdown and comes back after it.
 * A screen with the music off here counts down in silence; one opened on a game already under way does not count down.
 */
function noteObserverStart(status) {
  if (status === "LOBBY") {
    obs.lobbySeen = true;
    if (jukeboxHere()) prepareStartSong(() => !$("observer").hidden && obs.view?.game.status === "LOBBY");
    else dropStartSong();
    return;
  }
  if (!obs.lobbySeen) return;
  obs.lobbySeen = false;
  if (status !== "RUNNING") { dropStartSong(); return; }
  fadeJukebox(0, 800);
  startCountdown(() => fadeJukebox(100, 2500));
}

function initObserver() {
  initJukeboxScreen();
  initAnnouncer();
  new ResizeObserver(() => layoutObsMarkers()).observe($("obsMap"));
  // Labels are measured: measure again once the pixel fonts have arrived and changed their widths.
  document.fonts?.addEventListener("loadingdone", () => layoutObsMarkers());
  $("obsLeaveBtn").addEventListener("click", () => {
    if (confirm("Stop watching this game? You can watch it again from Open games.")) stopWatching();
  });
}
