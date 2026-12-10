/* =====================================================================
   The UN jukebox on the observer screen: plays the song the nations voted
   for in a hidden YouTube player, shows what plays and the vote on the
   next song along the bottom of the screen, and tells the server when a
   song really starts (after any advert), ends, or cannot be played.

   Adverts: YouTube does not let a page skip them. Each song starts muted
   and the sound only comes on once the song itself is playing (its clock
   moves), so a pre-roll advert plays silently. If the clock stands still
   while "playing" later on (a mid-roll advert), the sound goes off again
   until it moves. A song that has not started after 45 seconds is skipped.

   Loaded before app.js; it uses app.js's helpers ($, el, api, state, ...)
   only when called, never while loading.
   ===================================================================== */

const JB_START_TIMEOUT_MS = 45000;   // give up on a song that has not started by then
const JB_HERE_KEY = "xmas.jukeboxHere";
const PLAYER_STATE = { UNSTARTED: -1, ENDED: 0, PLAYING: 1, PAUSED: 2, BUFFERING: 3, CUED: 5 };

const jb = {
  state: null,        // JukeboxState from the last poll or report
  at: 0,              // when it arrived (our clock)
  player: null,       // YT.Player once the API has loaded
  apiLoading: null,   // promise for the IFrame API script
  songId: null,       // the video loaded in the player
  loadedAt: 0,
  started: false,     // the song itself (not an advert) is playing and the server knows
  lastTime: 0,        // player clock at the last check, to spot adverts
  lastMoveAt: 0,
  reported: new Set(),// "songId:EVENT" already sent, so a report goes once
  watchdog: null,
  needsClick: false,  // the browser blocked sound until someone taps the screen
  volume: 100,        // 0-100; the stadium announcer fades it down while it speaks
  sig: "",
};

function jukeboxHere() {
  try { return localStorage.getItem(JB_HERE_KEY) !== "off"; } catch { return true; }
}

function initJukeboxScreen() {
  const box = $("obsJbHere");
  box.checked = jukeboxHere();
  box.addEventListener("change", () => {
    try { localStorage.setItem(JB_HERE_KEY, box.checked ? "on" : "off"); } catch { /* ignore */ }
    if (box.checked) syncJukeboxPlayer(); else stopJukeboxPlayer();
  });
  // Browsers only allow sound after a tap unless the kiosk browser was started to allow it.
  document.addEventListener("pointerdown", () => {
    if (!jb.needsClick || !jb.player) return;
    jb.needsClick = false;
    jb.player.unMute();
    jb.player.playVideo();
    renderJukeboxScreen();
  });
}

function openJukeboxScreen() {
  Object.assign(jb, { state: null, sig: "", songId: null, started: false, needsClick: false });
  jb.reported.clear();
  $("obsJbSong").textContent = "Tuning in…";
  $("obsJbChoices").replaceChildren();
  if (!jb.watchdog) jb.watchdog = setInterval(checkJukeboxPlayer, 500);
}

function closeJukeboxScreen() {
  stopJukeboxPlayer();
  clearInterval(jb.watchdog);
  jb.watchdog = null;
  jb.state = null;
}

/** Called with each observer poll. */
async function pollJukebox(gameId) {
  try {
    receiveJukeboxScreen(await api("GET", `/games/${gameId}/jukebox`));
  } catch { /* the rest of the screen still works without music */ }
}

function receiveJukeboxScreen(s) {
  jb.state = s;
  jb.at = Date.now();
  renderJukeboxScreen();
  syncJukeboxPlayer();
}

// ----- The player -----

function loadYouTubeApi() {
  if (window.YT?.Player) return Promise.resolve();
  if (!jb.apiLoading) {
    jb.apiLoading = new Promise((resolve, reject) => {
      const previous = window.onYouTubeIframeAPIReady;
      window.onYouTubeIframeAPIReady = () => { previous?.(); resolve(); };
      const script = document.createElement("script");
      script.src = "https://www.youtube.com/iframe_api";
      script.onerror = () => { jb.apiLoading = null; reject(new Error("YouTube could not be reached")); };
      document.head.append(script);
    });
  }
  return jb.apiLoading;
}

/** Makes the player play the song the server says plays now. */
async function syncJukeboxPlayer() {
  const s = jb.state;
  if (!s || !jukeboxHere() || !state.observeGameId) return;
  const want = s.nowPlaying?.id;
  if (!want || want === jb.songId) return;
  if (!s.active && jb.songId) return;   // game over: let the last song finish, start no new one
  jb.songId = want;
  jb.started = false;
  jb.loadedAt = Date.now();
  jb.lastTime = 0;
  try {
    await loadYouTubeApi();
  } catch {
    $("obsJbSong").textContent = "No music: YouTube cannot be reached from this screen.";
    return;
  }
  if (jb.songId !== want) return;   // a newer song arrived while the API loaded
  if (!jb.player) {
    jb.player = new window.YT.Player("obsJbPlayer", {
      width: 200, height: 200, videoId: want,
      playerVars: { autoplay: 1, controls: 0, disablekb: 1, fs: 0, rel: 0, playsinline: 1, iv_load_policy: 3 },
      events: {
        onReady: (e) => { e.target.mute(); e.target.playVideo(); },
        onStateChange: onJukeboxPlayerState,
        onError: (e) => jukeboxReport("FAILED", jb.songId, e.data),
      },
    });
  } else {
    jb.player.mute();
    jb.player.loadVideoById(want);
  }
}

function stopJukeboxPlayer() {
  try { jb.player?.destroy(); } catch { /* already gone */ }
  jb.player = null;
  jb.songId = null;
  jb.started = false;
  jb.needsClick = false;
  // The API replaces the placeholder with its iframe; put a fresh one back for next time.
  const old = $("obsJbPlayer");
  if (old && old.tagName !== "DIV") {
    const div = el("div", "obs-jb-player");
    div.id = "obsJbPlayer";
    div.setAttribute("aria-hidden", "true");
    old.replaceWith(div);
  }
}

function onJukeboxPlayerState(e) {
  if (e.data === PLAYER_STATE.ENDED && jb.started) jukeboxReport("ENDED", jb.songId);
}

/** Twice a second: has the song itself started, is an advert playing, has it stalled for good? */
function checkJukeboxPlayer() {
  const p = jb.player;
  if (!p || !jb.songId || typeof p.getPlayerState !== "function") return;
  const playerState = p.getPlayerState();
  const time = p.getCurrentTime?.() || 0;
  const ours = p.getVideoData?.()?.video_id === jb.songId;
  const moving = time > jb.lastTime + 0.2;
  if (moving) jb.lastMoveAt = Date.now();
  jb.lastTime = time;

  if (!jb.started) {
    if (ours && playerState === PLAYER_STATE.PLAYING && moving && time > 0.3) {
      jb.started = true;
      p.unMute();
      p.setVolume(jb.volume);
      jukeboxReport("STARTED", jb.songId, null, Math.round(p.getDuration() || 0) || null);
      // A browser that blocks sound pauses or re-mutes the video: ask for one tap.
      setTimeout(() => {
        if (jb.player && (jb.player.isMuted() || jb.player.getPlayerState() === PLAYER_STATE.PAUSED)) {
          jb.needsClick = true;
          renderJukeboxScreen();
        }
      }, 1200);
    } else if (Date.now() - jb.loadedAt > JB_START_TIMEOUT_MS) {
      jukeboxReport("SKIPPED", jb.songId);
    }
    return;
  }
  // Mid-roll advert: "playing" but the song's clock stands still. Mute until it moves again.
  if (playerState === PLAYER_STATE.PLAYING && !jb.needsClick) {
    const stalled = Date.now() - jb.lastMoveAt > 1500;
    if (stalled && !p.isMuted()) p.mute();
    else if (!stalled && p.isMuted()) p.unMute();
  }
}

async function jukeboxReport(event, songId, errorCode, durationSeconds) {
  const key = `${songId}:${event}`;
  if (!songId || jb.reported.has(key) || !state.observeGameId) return;
  jb.reported.add(key);
  if (event !== "STARTED") jb.songId = event === "FAILED" || event === "SKIPPED" ? null : jb.songId;
  try {
    const body = { songId, event };
    if (durationSeconds) body.durationSeconds = durationSeconds;
    receiveJukeboxScreen(await api("POST", `/games/${state.observeGameId}/jukebox/reports`, body));
  } catch {
    jb.reported.delete(key);   // try again on the next check
  }
}

// ----- The bar along the bottom of the screen -----

const jbSong = (song) => (song ? `${song.artist} – ${song.title}` : "");
/** Milliseconds from the server's clock now to an instant it gave. */
const jbUntil = (iso) => Date.parse(iso) - Date.parse(jb.state.serverTime) - (Date.now() - jb.at);

function renderJukeboxScreen() {
  const s = jb.state;
  if (!s) return;
  const sig = JSON.stringify([s.roundId, s.nowPlaying?.id, s.startedAt, s.votingOpen, s.next?.id,
    s.candidates.map((c) => [c.song.id, c.votes]), s.active, jb.needsClick, jb.started]);
  if (sig !== jb.sig) {
    jb.sig = sig;
    const tag = $("obsJbState");
    const advert = jukeboxHere() && s.startedAt == null && jb.songId === s.nowPlaying?.id;
    tag.textContent = !s.active ? "GAME OVER" : jb.needsClick ? "TAP FOR SOUND"
      : s.startedAt ? "NOW PLAYING" : advert ? "ADVERT · SONG SOON" : "UP NEXT";
    tag.className = `tag ${jb.needsClick ? "bad" : s.startedAt ? "good" : "warn"}`;
    $("obsJbSong").textContent = jbSong(s.nowPlaying) || "No songs";
    $("obsJbChoices").replaceChildren(...s.candidates.map((c) => {
      const li = el("li", !s.votingOpen && s.next?.id === c.song.id ? "won" : "");
      li.append(el("span", "obs-jb-cat", c.song.categoryLabel.toUpperCase()),
        el("span", "obs-jb-title", jbSong(c.song)),
        el("span", "obs-jb-votes", String(c.votes)));
      return li;
    }));
    $("obsJbVoteTitle").textContent = s.votingOpen ? "NEXT SONG · VOTE IN THE UN TAB" : `NEXT: ${jbSong(s.next)}`;
  }
  tickJukeboxScreen();
}

/** Progress bar and countdown, once a second. */
function tickJukeboxScreen() {
  const s = jb.state;
  if (!s) return;
  let played = 0;
  let total = 0;
  if (s.startedAt && s.durationSeconds) {
    total = s.durationSeconds * 1000;
    played = Math.min(total, Math.max(0, -jbUntil(s.startedAt)));
  }
  $("obsJbProgress").style.width = total ? `${(played / total) * 100}%` : "0%";
  $("obsJbTime").textContent = total ? `${fmtClock(played)} / ${fmtClock(total)}` : "";
  $("obsJbCount").textContent = !s.votingOpen ? "VOTE CLOSED"
    : s.votingClosesAt ? `VOTE CLOSES IN ${fmtClock(Math.max(0, jbUntil(s.votingClosesAt)))}` : "VOTE OPEN";
}
