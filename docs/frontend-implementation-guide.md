# Frontend Implementation Guide

A guide for building the phone-first web client with plain **HTML + CSS + JavaScript** (no framework, no build step). The whole app is one `index.html`, one `styles.css`, one `app.js`.

The backend is a set of REST endpoints (OpenAPI-generated). The client is a thin layer: authenticate, join a game, then **poll** the server on the game tick and render the returned state.

---

## 1. Architecture

- **Single page, screen-switching.** Three screens toggled by CSS: `#auth`, `#lobby`, `#game`. Only one visible at a time.
- **Server is the source of truth.** The client holds almost no logic — it renders whatever the API returns and posts actions. All rules (costs, timers, combat, popularity) live server-side.
- **Polling, not push.** There is no websocket. Poll `GET /players/{id}` and the news feed every few seconds (roughly the tick length). The game clock advances on the server via Quartz.
- **Everything authenticated goes through one header:** `X-Session-Token`.

Client state to keep in memory (and mirror to `localStorage` so a refresh doesn't log you out):

```js
const state = {
  baseUrl: "",          // same origin: the UI is served by game-app from /static
  sessionToken: null,   // from login
  accountId: null,      // from login
  gameId: null,         // the game you created/joined
  playerId: null,       // YOUR player id (from joinGame) — needed to read your own state
  isAdmin: false,       // from your PlayerResponse
  actions: [],          // action catalog (GET /actions), fetched once
};
```

---

## 2. API reference (what the client calls)

Base URL + JSON everywhere. Auth endpoints need **no** token; everything else needs `X-Session-Token` except where noted.

| Call | Method / path | Auth | Body / notes |
|---|---|---|---|
| Register | `POST /account/register` | no | `{username, password}` → `{id, username}` (201) |
| Login | `POST /account/login` | no | `{username, password}` → `{accountId, sessionToken}` |
| List games | `GET /games` | yes | → `GameListing[]` `{id, status, createdAt, adminUsername?, nations, maxNations, joined, watching}` — every lobby and every game under way (to rejoin, or to watch) |
| Create game | `POST /games` | no | → `GameResponse` (then join it: the first joiner is the admin) |
| Game status | `GET /games/{gameId}` | yes | → `GameResponse` — poll in the lobby for `RUNNING`; gives `currentTick` for the election freeze |
| Roster | `GET /games/{gameId}/players` | yes | → `GamePlayerSummary[]` `{id, username, nation?, popularity, eliminated, admin, palaceValue, score}` — use for the target picker and the leaderboard |
| Join game | `POST /games/{gameId}/players` | yes | no body → `PlayerResponse` (**save `id` as your playerId**; first joiner is admin) |
| Start game | `POST /games/{gameId}/start` | yes | admin only → `GameResponse` |
| Pause / Resume | `POST /games/{gameId}/pause` `…/resume` | yes | admin only |
| Player state | `GET /players/{playerId}` | yes | → `PlayerStateResponse` (full for you / satellite intel, limited otherwise) |
| Action catalog | `GET /actions` | no | → `ActionDefinition[]` (fetch once, cache) |
| Submit action | `POST /actions` | yes | `{gameId, actionType, targetPlayerId?, quantity?, researchType?, falseFlag?, allianceName?, allianceId?}` → `ActionResult` (you act as your player in `gameId`; `allianceName` only for `CREATE_ALLIANCE`, `allianceId` only for `JOIN_ALLIANCE`) |
| News feed | `GET /players/{playerId}/news?limit=50` | yes | → `NewsEvent[]` filtered for that player; you may only read **your own** (403 otherwise) |
| All news (GM) | `GET /games/{gameId}/news?limit=80` | yes | → every `NewsEvent` in the game, secret ones included, newest first; **game admin only** (403 otherwise) |
| Action history (GM) | `GET /games/{gameId}/activity?limit=500` | yes | → `GameActivity`: every action the nations started (instant ones included), newest first, with `serverTime`; **game admin only** (400 otherwise) |
| Site admin? | `GET /admin/me` | yes | → `AdminStatus` (`admin` true for the usernames in `game.admin.usernames`) |
| Balance sheet | `GET /admin/balance` | yes | → `BalanceSheet`: every price and stat with current and default value; **site admin only** (403) |
| Change a setting | `PUT /admin/balance/settings` `{key, value}` | yes | → `BalanceSetting`; live in all games and saved; lists comma-separated, durations in ms |
| Reset a setting | `DELETE /admin/balance/settings?key=…` | yes | → `BalanceSetting` back at the config default |
| UN resolution types | `GET /un/resolution-types` | no | → `UnResolutionTypeInfo[]` (fetch once, cache) |
| UN overview | `GET /games/{gameId}/un` | yes | → `UnOverview`: open proposals, then the last 20 closed; veto holders; your cooldown |
| Propose | `POST /games/{gameId}/un/proposals` | yes | `{type, targetPlayerId?, repealProposalId?}` → `UnProposal` (201); costs the filing fee |
| Vote | `POST /un/proposals/{proposalId}/votes` | yes | `{vote: YES\|NO\|ABSTAIN\|VETO}` → `UnProposal`; change your vote any time until it closes |
| Alliances | `GET /games/{gameId}/alliances` | yes | → `AllianceOverview`: every alliance, your own and your waiting request. See §9a |
| Approve / reject a request | `POST /games/{gameId}/alliances/{allianceId}/requests/{playerId}/approve` `…/reject` | yes | the alliance's leader only (403 otherwise) → `AllianceOverview` |
| Withdraw your request | `DELETE /games/{gameId}/alliances/my-request` | yes | → `AllianceOverview` |
| Leave your alliance | `POST /games/{gameId}/alliances/leave` | yes | free, at any time → `AllianceOverview` |
| World event types | `GET /world-events/types` | no | → `WorldEventCatalog`: `types` (each with `effect` BOOST/NERF/MIXED, `minor`, `timed`, `targetable`, `defaultDurationMinutes`, `banner` with `{nation}` for the nation hit, `forbiddenActions`), `durationMinutes`, `defaultDurationMinutes` (fetch once, cache) |
| World events | `GET /games/{gameId}/world-events` | yes | → `WorldEventOverview`: events in force, then recent past ones; poll it with the rest |
| Start world event | `POST /games/{gameId}/world-events` | yes | admin only: `{type, targetPlayerId?, durationMinutes?}` (duration only for timed events) → `WorldEvent` (201), applied and announced at once |
| End world event | `POST /games/{gameId}/world-events/{eventId}/end` | yes | admin only → `WorldEvent` |
| Watch a game | `POST /games/{gameId}/observers` | yes | no body → 204; anyone not playing in it, in the lobby or mid-game; doing it twice is fine. See §4 Observer |
| Stop watching | `DELETE /games/{gameId}/observers` | yes | → 204 |
| Observer view | `GET /games/{gameId}/observer-view` | yes | → `ObserverView` (public information only); **observers only** (403 otherwise) |
| Join announcement | `GET /games/{gameId}/players/{playerId}/join-announcement` | yes | → `audio/mpeg`, the stadium announcer's welcome for that player; **observers only**; optional `X-ElevenLabs-Key` header with the observer's own key; 204 when there is no voice. See §4 Observer |

### Response shapes

```jsonc
// GameResponse
{ "id": "uuid", "status": "LOBBY|RUNNING|PAUSED|ENDED",
  "currentTick": 12, "gameTime": "2026-01-01T00:01:00Z", "tickDurationMillis": 5000,
  "pausedMillis": 0 }   // real time spent paused so far (see "Pauses" in §10)

// PlayerResponse (also nested as PlayerStateResponse.player)
{ "id": "uuid", "gameId": "uuid", "accountId": "uuid", "nation": "USA",
  "cash": 1500000, "popularity": 50, "admin": false, "eliminated": false,
  "popularityBoostCount": 0, "frozenUntilTick": 0,
  "popularityCap": 100 }   // own state only: 120 with Imperial Cult

// PlayerStateResponse — the sub-objects are ABSENT (undefined) in the limited view
{ "player": { ... },
  "economy":       { "farms":0,"factories":0,"robotFactories":0,"banks":0,"monuments":0,"popularityRestPoint":50 },
  "military":      { "infantry":0,"tanks":0,"missileBatteries":0,"airDefenseBatteries":0,"stealthBombers":0,"specialOps":0 },
  "espionage":     { "spies":0,"counterIntel":0,"upkeepPerTick":0 },  // upkeep: own state only, $50 per spy and per police
  "specialWeapons":{ "nukes":0,"fusionNukes":0,"espionageSatellites":0,      // fission and fusion warheads
                     "fissionStrikeSelfCost":13,"fusionStrikeSelfCost":20 }, // own state only, see the notes below
  "protection":    { "doublegangers":0,"bunkers":0,"ninjaBodyguards":0 },
  "research": ["RESEARCH_ADVANCED_FARMING"],
  "relations": [ { "otherPlayerId":"uuid", "status":"WAR|PEACE" } ] }

// ActionDefinition
{ "actionType":"BUILD_FARM", "category":"ECONOMY", "costCash":10000,
  "durationMillis":0, "targeted":false, "publicVisibility":false,
  "description":"Build a farm...", "maxTotal":null, "requiredResearch":null }

// ActionResult
{ "actionType":"BUILD_FARM", "completedImmediately":true,
  "completesAt":"2026-01-01T00:00:05Z", "message":"Completed" }

// NewsEvent
{ "id":"uuid", "gameId":"uuid", "type":"ATTACK|ESPIONAGE|DIPLOMACY|UN|WORLD|GAME_STARTED",
  "visibility":"PUBLIC|INVOLVED_ONLY|ACTOR_ONLY", "actorPlayerId":"uuid",
  "targetPlayerId":"uuid", "headline":"...", "gameTime":"..." }
```

The news poll must use **your own** `playerId` with your token; requesting another player's feed returns 403.

The game admin (GM) is the exception for player state: `GET /players/{id}` gives the GM every nation in full, Mars program (`spaceProgram`) included, which the GM overview polls for each nation alongside `GET /games/{gameId}/news`.

**Spying on a Mars programme.** `spaceProgram` is never on a rival's state, not even through satellites. Rivals learn about it three ways:

- **The Space Race.** Four parts are too big to hide: the first stage, primary boosters, command module and landing module. Completing one records an anonymous `PUBLIC` DIPLOMACY news item, with no actor or target: `SPACE RACE: A nation has completed the first stage of its Mars ship. 3 of 10 parts built.` Every player's screen shows it on a blue full-screen card with a chime; the builder, who gets their own `ACTOR_ONLY` "Your engineers completed the first stage..." line in the same poll, sees MARS PROGRAM MILESTONE instead. The other parts stay secret.

- **From orbit.** A rival's state seen through satellite intel (Satellite Network research plus a satellite pointed at that rival, see below) carries `spaceSighting`: `NONE` (no launch tower), `LAUNCH_TOWER`, `EARLY` (2-4 of 10 parts), `HALFWAY` (5-7), `NEARLY_DONE` (8-9) or `READY` (complete, can launch at any moment).
- **From spies.** `INFILTRATE_SPACE_PROGRAM` is a targeted spy operation ($10k, 1 min). On success only the actor gets an `ACTOR_ONLY` ESPIONAGE news item:
  - Headline shape: `SPACE INTEL on DENMARK (72% confidence) — Mars programme: 6-8 of 10 parts built. Currently building: third stage (about 7 min left).`
  - The part range tightens with the odds of success. With the same chance the report also says what is being built (or `Current work: not uncovered.`).
  - A finished ship is always reported as `SHIP COMPLETE`. No programme reads `No sign of a Mars programme.`
  - A satellite adds 20 points of confidence.

  On failure, the target hears of "an infiltration of the space programme", like any other failed op. It counts as intel gathering: an Espionage Convention allows it, and an Email Outage world event blocks it.

**Spy satellites watch chosen rivals.** A satellite ($100k, at most 5) gives you full state only on the rivals you point it at, two per satellite. It needs the Satellite Network research.

- `POINT_SATELLITE` (targeted, free, 2 min to change orbit) takes up a free slot. It is refused when every slot is in use.
- `RELEASE_SATELLITE` (targeted, free, instant) frees a slot.
- Your own state carries `satelliteWatch` (the rival ids you watch, oldest first) and `satelliteSlots` (satellites × 2).
- A watched rival's `GET /players/{id}` is full, with `spaceSighting`. Anyone else's is limited.

**Anti-satellite missiles.** `LAUNCH_ASAT` ($75k, 2 min flight, needs `RESEARCH_ASAT_PROGRAM`, which needs Satellite Network) targets a nation with at least one satellite.

- **Launch:** It is public news, and the launcher loses 2 popularity. The target sees it in `incoming`.
- **Arrival:** It destroys one satellite with chance 90% x 0.9^n, where n is the target's ICBM/nuke defence batteries: each battery takes its own 10% shot at it, as at warheads.
- **After a hit:** A nation that loses a satellite drops its newest watches beyond the slots left, and is told which rivals it lost sight of.
- **Restrictions:** One missile per target at a time. Ceasefires, peacekeeping and the Christmas Truce count it as a strike. A Steel Shortage stops it like other special weapons.

---

## 3. The fetch helper

One function handles JSON, the token header, and errors (the server returns `{status, message}` on failures).

```js
async function api(method, path, body) {
  const headers = { "Content-Type": "application/json" };
  if (state.sessionToken) headers["X-Session-Token"] = state.sessionToken;
  const res = await fetch(state.baseUrl + path, {
    method, headers, body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) {
    if (res.status === 401) { logout(); }               // token expired → back to login
    throw new Error(data?.message || `HTTP ${res.status}`); // show data.message as a toast
  }
  return data;
}
```

---

## 4. Screen flow

```
AUTH  → register/login → save token+accountId
  ↓
LOBBY → create game (get id)  OR  paste a game id + Join
      → shows game status; admin sees a "Start" button
  ↓ (once status === RUNNING)
GAME  → poll loop renders your dashboard + actions + news
```

```js
function show(screen) {
  for (const id of ["auth","lobby","game"])
    document.getElementById(id).hidden = (id !== screen);
}
```

### Auth

```js
async function login(username, password) {
  const { accountId, sessionToken } = await api("POST","/account/login",{username,password});
  state.accountId = accountId; state.sessionToken = sessionToken;
  persist(); show("lobby");
}
// register is the same call to /account/register first, then login.
```

### Lobby

- **Open lobby**: poll `GET /games` on the menu and list the games; anyone can join any lobby (up to 13 nations + the admin).
- **Create** (admin): `POST /games`, then join it.
- **Join**: `POST /games/{gameId}/players`; store the returned `player.id` as `playerId` and `player.admin` as `isAdmin`. Rejoining a game you're already in returns 400; find yourself in the roster instead.
- Identity is **per game**: an account can be in several games, so every call resolves your player within a game (the path's game, the viewed player's game, or `gameId` in the action body).
- Poll `GET /games/{gameId}` to watch for `status === "RUNNING"`, then `show("game")`.
- Admin gets **Start** (`POST /games/{id}/start`). After that, Pause/Resume live on the game screen.
- **Start countdown**: the moment a screen sees the game go from the lobby to `RUNNING` (the admin's Start click, or
  a player's lobby poll), it turns black for 14 seconds of music: "Let's get ready to rumble" (YouTube `nendMLrpI-s`,
  0:03 to 0:17, fading out over the last 2 s), cued in a hidden player while the screen waits in the lobby. The steps
  follow the song's own clock: GET READY, then 5, 4, 3, 2, 1 every two seconds, a green GO! at 12 s (phones buzz if
  the player has touched the page), and a fade onto the game, which loads underneath meanwhile. `START_SONG` and
  `START_STEPS` in app.js hold the clip and the timings. If the music has not started within 2.5 s (the browser
  blocks sound on an untouched page, an advert, no YouTube), the countdown runs silently on its own clock. It is
  client-side only: players' polls are up to 2 s apart, so screens are not in exact step. Opening a game that is
  already running skips it. The observer screen counts down too (when its music is on, it also loads the song while
  watching the lobby); its jukebox fades out under the countdown and back up after it. YouTube refuses embeds on a
  bare IP address (error 150), so open the game by host name (`localhost`, not `127.0.0.1`) to hear the music.

### Observer

An observer follows a game on a big screen (a TV or a laptop on the wall) without playing in it. They pick **WATCH**
on a game in the Open games list (lobbies and games under way alike); a player cannot also watch their own game, and
an observer must stop watching before joining as a player. The bundled client keeps `observeGameId` in its saved
state, so a refresh comes straight back to the observer screen.

The observer screen is built for a wide window (about 1280px and up; narrower ones stack the columns):

- **Left**: world events and UN resolutions in force, UN votes under way, armies on the march and anti-satellite
  missiles with their countdowns, and the public news, fresh headlines highlighted.
- **Middle**: a stylised world map with every nation's marker (a dot coloured by popularity, and a flag with the ISO code, placed so labels never overlap; hover for rank, name and popularity), dashed red lines between
  nations at war, a dot travelling along the arc for every move in flight, and a flash where a strike lands (a
  white one for a warhead). PAUSED / GAME OVER / waiting banners sit on top.
- **Right**: the scoreboard, ranked by score (see [the score](#the-score)), then popularity; fallen nations last, with a ▲/▼ for nations
  that climbed or fell over the last five minutes. Below it, the alliances: each one's name and members, its leader starred.

Poll `GET /games/{gameId}/observer-view` every few seconds. It carries **only what every nation can see**:

| Field | What |
|---|---|
| `game` | `GameResponse` (status, ticks, pause and speed, for the countdowns) |
| `nations` | `ObservedNation[]` `{playerId, nation, username, avatarUrl?, popularity, eliminated, palaceValue, score, rank}`, ranked. Never cash, forces or buildings themselves; the score sums them up |
| `wars` | `ObservedWar[]` `{playerA, playerB}`, each pair once |
| `inFlight` | `ObservedMove[]` `{id, actionType, actorPlayerId, targetPlayerId, landsInMillis}`: announced moves only (`ATTACK`, `LAUNCH_ASAT`), soonest first. Nukes are not announced, so they show only when they land, in the news; spy operations never show |
| `news` | `ObservedNews[]` `{id, type, actorPlayerId?, targetPlayerId?, headline, gameTime}`: the last 40 PUBLIC headlines, newest first |
| `un`, `worldEvents` | `UnOverview` and `WorldEventOverview` as everyone sees them (no per-viewer cooldown) |
| `alliances` | `Alliance[]` as in §9a, oldest first, with leader and members; `requests` is always empty here |

`landsInMillis` stands still while the game is paused, like `incoming` on a nation's own state.

**The stadium announcer.** When a player joins while the game is still in the lobby, the observer screen fills with
the welcome and plays `GET /games/{gameId}/players/{playerId}/join-announcement`: one of 13 welcomes ("Give a hand to
player NAME, who just joined the game!!!", "Make some noise for NAME!!!", ...), picked at random by the server and never
the same twice running, its words in the `X-Announcement-Text` header (URL-encoded) for the card. An ElevenLabs voice
speaks it ("Clyde"; `game.announcer.join-lines` in
`application.yaml`, key from the `ELEVENLABS_API_KEY` environment variable). The server makes each clip once and keeps
it in memory. The screen deepens it (five semitones down, bass up), adds PA echoes and a stadium reverb, an electric teleport arrival and a cheering
crowd, and turns the jukebox down meanwhile. Players already there when the screen opens are not announced; several
joins queue up. Sound follows PLAY MUSIC ON THIS SCREEN; before anyone has tapped a screen that blocks sound, only the
card shows. Without a voice (no key, or ElevenLabs failed) the endpoint answers 204 and the screen skips the
announcement altogether. TEST ANNOUNCER (next to the music checkbox) welcomes the last nation again, and says so when
there is no voice.

**The observer's own voice key.** VOICE KEY (next to TEST ANNOUNCER) lets an observer paste their own ElevenLabs API
key. The screen keeps it in `localStorage` (`xmas.announcerKey`), never on the server, and sends it with each
announcement request as the `X-ElevenLabs-Key` header. The server uses it for that one ElevenLabs request in place of
its own key (never storing or logging it) and falls back to its own key when none is sent. Something that is not
16-200 letters, digits, `_` or `-` is refused by the screen and ignored by the server. A key ElevenLabs rejects gives
no voice (the server does not fall back to its own key then); TEST ANNOUNCER says so. The button shows
VOICE KEY ✓ while a key is saved, and the dialog can remove it.

### The score

Every leaderboard (the players' LEADERBOARD panel, the crown on each nation's row, the game master's NATIONS table
and the observer's scoreboard) ranks by `score` from the roster (`GamePlayerSummary.score`, `ObservedNation.score`),
fallen nations last. The server sums, at today's catalog prices: the palace value x `game.palace.score-weight` (2.5),
every completed research level, every unit (infantry, tanks, drones, air defense, bombers, special ops, nuclear subs,
fission and fusion warheads, satellites), buildings (farms, factories, robot factories, banks, monuments, radars, and
research labs beyond the first at their rising prices), land gained beyond the start (reclaimed or won) at the
reclaiming price, the Mars rocket parts built, and spies plus counter-intelligence. Cash never counts. Once a
nation wins by launching for Mars, it and every other nation in its alliance get $1M more
(`game.score.mars-alliance-bonus`). Every nation in an alliance of two or more gets $500k while it stays in
(`game.score.alliance-member-bonus`). Each nation a player brought down adds $1M (`game.score.defeat-bonus`): the
assassin's, or, when the people topple a leader, the last rival to deal a damaging blow within 10 minutes (the world
news then says who gets the credit). Hovering a score shows the palace's own worth (`palaceValue`).

---

## 5. The poll loop (game screen)

```js
let pollTimer = null;
function startPolling() {
  const tick = async () => {
    try {
      const [me, news] = await Promise.all([
        api("GET", `/players/${state.playerId}`),
        api("GET", `/players/${state.playerId}/news?limit=50`),
      ]);
      renderDashboard(me);
      renderNews(news);
    } catch (e) { toast(e.message); }
  };
  tick();
  pollTimer = setInterval(tick, 4000); // ~ the tick length; tune to tickDurationMillis
}
function stopPolling() { clearInterval(pollTimer); }
```

Fetch the action catalog **once** on entering the game screen (`state.actions = await api("GET","/actions")`), since it never changes during a game.

---

## 6. Rendering the dashboard

`me` is a `PlayerStateResponse`. Render the `player` block always; render each sub-section only if present (they're absent in the limited view of *other* players — but for your own player they're always there).

```js
function renderDashboard(me) {
  const p = me.player;
  el("nation").textContent   = p.nation ?? "(unassigned)";
  el("cash").textContent     = "$" + p.cash.toLocaleString();
  el("popularity").textContent = p.popularity + "%";
  el("eliminated").hidden    = !p.eliminated;   // show a "DEFEATED" banner
  // election freeze: compare p.frozenUntilTick against currentTick from GET /games/{gameId} (poll it alongside)
  section("economy", me.economy, ["farms","factories","robotFactories","banks"]);
  section("military", me.military, ["infantry","tanks","stealthBombers","specialOps","airDefenseBatteries","missileBatteries"]);
  section("espionage", me.espionage, ["spies","counterIntel"]);
  section("specialWeapons", me.specialWeapons, ["nukes","espionageSatellites"]);
  section("protection", me.protection, ["doublegangers","bunkers","ninjaBodyguards"]);
  el("research").textContent = (me.research || []).join(", ") || "none";
  el("relations").textContent = (me.relations || [])
    .map(r => `${r.status} with ${nameOf(r.otherPlayerId)}`).join(", "); // nameOf: look up nation/username in the cached roster
}
```

Popularity is the key stat to surface prominently (it drives income and vulnerability). A colored bar (green ≥ 50, amber 25–49, red < 25) reads well on a phone. Below 25% a leader can be assassinated; at 0% the government falls.

**Ceiling.** Gains stop at `player.popularityCap`: 100%, or more for a leader with `RESEARCH_IMPERIAL_CULT` (+20 by default). Finishing the research adds no popularity: it only raises how high parades, feasts and the rest can take you. Run your own bar from 0 to the cap. Other nations' popularity can also read above 100%, so cap their bars at full width.

**Rest point and monuments.** The people settle at `economy.popularityRestPoint`: 50, plus 5 per monument, at most 75.

- **Above the rest point**, unrest pulls popularity down by 1 every 5 minutes, and by 1 every 2.5 minutes above 75.
- **Below the rest point**, each monument pulls it back up by 1 every 20 minutes (every 4 minutes with five). Without monuments, nothing lifts it.

`BUILD_MONUMENT` costs $40k and takes 2 min. You can have at most 5, and they take no land.

- **Damage:** monuments fall in battles, cyber attacks and nukes with fragility 0.3.
- **Toppling:** `TOPPLE_MONUMENT` is a spy op ($9k, 45 s) that pulls one down. The target loses 3 popularity, and it only works on a nation with a monument.
- **Recon:** Gather Intelligence counts monuments.

Draw the rest point on the bar; the bundled client uses a dashed marker and a "RESTS AT" label.

---

## 7. Actions

Group `state.actions` by `category` into collapsible sections (ECONOMY, ARMY, SPECIAL_WEAPONS, ESPIONAGE, PERSONAL_PROTECTION, RESEARCH, DIPLOMACY). For each action render a button showing `description`, `costCash`, and a duration hint.

```js
async function submit(actionType, def) {
  const body = { actionType };
  if (def.targeted) body.targetPlayerId = await pickTarget();  // see §8
  if (needsQuantity(def)) body.quantity = askQuantity();       // e.g. build/recruit N, or $ for SEND_MONEY
  const result = await api("POST", "/actions", body);
  toast(result.completedImmediately
    ? `${actionType}: done`
    : `${actionType}: scheduled (resolves ~${new Date(result.completesAt).toLocaleTimeString()})`);
}
```

Notes that make the UI feel right:
- **Quantity** — most build/recruit actions accept `quantity` (default 1). `SEND_MONEY` uses `quantity` as the **dollar amount**. One gift is at most $150,000 (`game.popularity.send-money-max-amount`), and a nation may send money once every 10 minutes (`send-money-cooldown-ticks`, to anyone); both are refused with a 400 whose message says the cap or the time left.
- **DEFCON** — `SET_DEFCON` uses `quantity` as the level, 5 (peacetime) to 1 (war is imminent). It is instant, costs $1,000, has no cooldown and changes nothing but the nation's posture: a `PUBLIC` DIPLOMACY headline (`IRAN raises its alert to DEFCON 2: armed forces ready to deploy.`) and the `defcon` field on `PlayerResponse`, `GamePlayerSummary` (the roster) and `ObservedNation` (the observer board). The level you are already at is refused. A nuclear launch (fission or fusion) sends both the launcher and the target to DEFCON 1 the moment the warheads fly, free, with a public `… goes to DEFCON 1 as nuclear warheads fly` headline for each that was not there already.
- **Timed vs immediate** — if `completedImmediately` is false, the effect appears later (watch the news feed / your next poll). Optionally show a local "pending" chip until then.
- **Disable/annotate** actions the player can't do yet: `requiredResearch` set and not in `me.research` → show "needs {research}". `maxTotal` reached → disable. Insufficient `cash` → dim. (The server enforces all of this too and returns a `message`; the client hints are just UX.)
- **Don't let a leader nuke themselves out of office** — a strike costs its launcher up to `specialWeapons.fissionStrikeSelfCost` / `fusionStrikeSelfCost` popularity when it lands (once per strike, whatever the warhead count). The server works these out from its settings and the player's Propaganda Ministry, ignoring bunkers. Add the cost of your own strikes still in the air and block the launch unless at least 1% would be left. Read the values from the state; never hardcode them.
- **Don't hide assassination** on popularity — assassination is always accepted and simply fails if the target is too popular. Let players try.

---

## 8. Targeting other players

Targeted actions (`ATTACK`, `SEND_MONEY`, `DECLARE_WAR`, `ASSASSINATE_LEADER`, `GATHER_INTELLIGENCE`, …) require a `targetPlayerId`. Build the target picker from the **roster endpoint**:

```
GET /games/{gameId}/players   →  [ { id, username, nation, popularity, eliminated, admin } ]
```

```js
async function pickTarget() {
  const roster = await api("GET", `/games/${state.gameId}/players`);
  const targets = roster.filter(p => p.id !== state.playerId && !p.admin && !p.eliminated);
  // render targets (show nation + username + popularity) and resolve to the chosen p.id
}
```

It's the *limited public view* only (username, nation, popularity, eliminated, admin) — never force composition or arsenals; those come from recon/satellites. Cache it per game screen and refresh on your poll if you like (nations don't change, but popularity and eliminated do).

Games are found through `GET /games` (an open lobby); there are no join codes.

---

## 9. The United Nations (UN tab)

Any standing nation can put a resolution to a public vote. Poll `GET /games/{gameId}/un` with the rest of the game state.

**Rules (the server enforces them all):**
- **Filing:** costs `filingFee` ($10k). You may have one open proposal at a time, then wait a cooldown after it closes (`nextProposalTick` tells you when). At most 3 proposals can be open per game. You can't target yourself, and you can't file a resolution that is already open or in force.
- **Voting:** every standing nation votes `YES`, `NO` or `ABSTAIN` and may change its vote. The vote closes at `closesTick` (10 minutes of game time; a pause stops the clock) or as soon as every standing nation has voted. Filing a proposal does not cast a vote.
- **Passing:** at least `quorum` votes cast (abstaining counts), and more yes than no.
- **Voted down:** a proposal that reaches the quorum but gets no more yes than no costs the proposer 3 popularity (`game.un.rejected-proposal-penalty`); the news says so. One that fails for too few votes, is vetoed or is dropped costs nothing.
- **Veto:** only players in `vetoPlayerIds` (whoever holds USA, UK, France, China or Russia) may vote `VETO`. It ends the vote at once as `VETOED` and costs the vetoing nation 5 popularity.
- **Recess:** the UN only sits while the game is `RUNNING`. Proposals and votes are refused otherwise.
- **Effects:** a passed proposal is in force while `inForce` is true, until `effectiveUntilTick`. One-off resolutions (condemnation, aid, repeal) are never `inForce`.

| Type | Targets | Effect | Default length |
|---|---|---|---|
| `CONDEMNATION` | a nation | −15 popularity | instant |
| `ECONOMIC_SANCTIONS` | a nation | income ×0.8 | 20 min |
| `GLOBAL_CEASEFIRE` | everyone | no `ATTACK`, `SPECIAL_WEAPON_ATTACK`, `THERMONUCLEAR_STRIKE` or `LAUNCH_ASAT` | 10 min |
| `ARMS_EMBARGO` | a nation | no ARMY-category builds | 20 min |
| `NUCLEAR_NON_PROLIFERATION` | a nation | no `BUILD_NUKE`, `BUILD_FUSION_NUKE`, `RESEARCH_NUCLEAR_PROGRAM`, `RESEARCH_THERMONUCLEAR_PROGRAM`, `RESEARCH_MIRV` | 30 min |
| `AID_PACKAGE` | a nation | every other standing nation pays it 2% of its cash | instant |
| `PEACEKEEPING_MISSION` | a nation | no strikes on it, and it may strike no one | 10 min |
| `ASSET_FREEZE` | a nation | no `SEND_MONEY` to or from it; parades and praise for it are halved | 20 min |
| `ESPIONAGE_CONVENTION` | a nation | no covert ops (heist, sabotage, cyber attack, steal technology, assassination, vandalism, stoking an insurgency, toppling a monument); intel gathering is allowed | 15 min |
| `SPACE_MORATORIUM` | a nation | no SPACE-category actions (parts or launch) | 15 min |
| `REPEAL` | a resolution in force | lifts it early; send `repealProposalId` | instant |

All numbers live under `game.un` in `application.yaml`; the `fast` profile shortens the timers.

When a resolution forbids an action, `POST /actions` returns 400 with a message such as `Forbidden by the UN Arms Embargo against IRAN (3:20 left)`. The client may dim those actions ahead of time from the overview. UN events arrive in the news feed with `type: "UN"`.

```jsonc
// UnProposal
{ "id":"uuid", "type":"ECONOMIC_SANCTIONS", "proposerPlayerId":"uuid", "targetPlayerId":"uuid",
  "repealsProposalId":null, "status":"OPEN|PASSED|FAILED|VETOED",
  "openedTick":100, "closesTick":220, "closedTick":null, "effectiveUntilTick":null, "inForce":false,
  "vetoedByPlayerId":null, "yesVotes":2, "noVotes":1, "abstentions":0,
  "votes":[ { "playerId":"uuid", "vote":"YES" } ] }

// UnOverview
{ "currentTick":130, "proposals":[ /* UnProposal, open first */ ], "vetoPlayerIds":["uuid"],
  "filingFee":10000, "quorum":2, "nextProposalTick":160 }
```

---

## 9a. Alliances (World tab)

Nations band together in named alliances. Founding one and asking to join one are **actions** (DIPLOMACY category,
both instant); everything else is a plain call. Poll `GET /games/{gameId}/alliances` with the rest of the game state.

| Step | How |
|---|---|
| Found an alliance and lead it | `POST /actions {gameId, actionType: "CREATE_ALLIANCE", allianceName}` ($10k, public news) |
| Ask to join one | `POST /actions {gameId, actionType: "JOIN_ALLIANCE", allianceId}` (free; the leader hears of it in their news) |
| Answer a request (leader) | `POST /games/{gameId}/alliances/{allianceId}/requests/{playerId}/approve` or `…/reject` |
| Withdraw your request | `DELETE /games/{gameId}/alliances/my-request` |
| Leave | `POST /games/{gameId}/alliances/leave` |

**Rules (the server enforces them all):**
- **Names:** trimmed, inner whitespace collapsed, 1 to `maxNameLength` (30) characters, unique in the game ignoring
  case. A dissolved alliance frees its name.
- **One alliance, one request:** a nation is in at most one alliance and has at most one request waiting. A new
  request replaces the old one; asking the same alliance twice, or the one you are in, is refused.
- **Joining waits for the leader:** the requester stays where it is until the leader approves; then it leaves its old
  alliance (handing it over if it led it) and joins. A rejection only reaches the two nations involved.
- **Founding** an alliance leaves the one you are in and withdraws your waiting request.
- **Leaving** is free and possible at any time.
- **Succession:** when the leader leaves or falls, the longest-standing member (`members` lists them in that order)
  takes over, and the waiting requests go to the new leader. When the last member leaves, the alliance dissolves and
  its waiting requests lapse.
- **The fallen:** a fallen nation is struck from its alliance on the next tick and its request lapses. Fallen nations
  and the game master can't found, join, approve or leave. Alliances only change while the game is `RUNNING` or
  `PAUSED`.
- **Visibility:** alliances, leaders and members are public (also on the observer screen); `requests` is filled only
  for the alliance's leader (and the game master). Founding, joining, leaving, hand-overs and dissolutions make public
  DIPLOMACY news; requests and rejections are INVOLVED_ONLY.
- **Effect:** none yet beyond membership.

```jsonc
// AllianceOverview
{ "alliances": [
    { "id":"uuid", "name":"North Pole Pact", "leaderPlayerId":"uuid", "foundedTick":5,
      "members":[ { "playerId":"uuid", "joinedTick":5 }, { "playerId":"uuid", "joinedTick":17 } ],
      "requests":[ { "allianceId":"uuid", "playerId":"uuid", "requestedTick":23 } ] } ],
  "myAllianceId":"uuid",            // absent when you are in none
  "myRequest":{ "allianceId":"uuid", "playerId":"uuid", "requestedTick":24 },   // absent when none waits
  "maxNameLength":30 }
```

The bundled client shows an ALLIANCES window at the top of the World tab (your alliance with LEAVE, the leader's
APPROVE / REJECT per request, your waiting request with WITHDRAW, every other alliance with ASK TO JOIN, and a form to
found one), an alliance tag on each nation in the list, and a badge on the WORLD tab counting requests waiting for
you. The Act tab's two alliance actions lead to that window.

---

## 10. Errors, security, and edge cases

- **401** on any call → token missing/expired → clear state and return to the auth screen.
- **400** → the body's `message` is human-readable ("Insufficient funds…", "…requires researching…", "The admin does not control a nation…"). Show it as a toast; don't crash. Bean-validation failures (e.g. username < 3 chars, password < 4) come back in Spring's default shape *without* `message` — fall back to a generic text.
- **Admin has no nation** — if `player.nation` is null and `player.admin` is true, render an *admin console* (game status + Start/Pause/Resume) instead of a nation dashboard; the admin can't take nation actions.
- **Eliminated** — `player.eliminated === true` → show a defeated state; the server rejects further actions. A nation falls when its popularity hits 0% (on the next tick), or when its leader is killed by an assassination (possible only below 25% popularity).
- **Last stand** — a nation that falls with a nuclear submarine (`military.nuclearSubs`, built after `RESEARCH_NUCLEAR_SUBMARINES`) gets `lastStand {warheadsLeft, endsInMillis}` on its own state until the sub's food runs out (10 minutes of game time; `endsInMillis` stands still while paused). Meanwhile it may still submit `SPECIAL_WEAPON_ATTACK` / `THERMONUCLEAR_STRIKE` to `POST /actions` as usual, up to `warheadsLeft` warheads in all; everything else stays refused. The bundled client shows the launch panel on the defeat screen. Subs never fight and nothing destroys them.
- **Pauses** — while a game is `PAUSED` nothing advances: no ticks, no income, and builds, research and strikes under way stand still. On resume the server pushes every timer back by the length of the pause, so an `ActionResult.completesAt` you stored is late by however much `pausedMillis` has grown since you got it. Add that growth to keep countdowns honest; while paused, `pausedMillis` already includes the pause so far.
- **Election freeze** — while `frozenUntilTick > currentTick`, only military actions succeed; others return 400. You can pre-dim non-military actions when frozen.
- **Under attack** — your own state carries `incoming`: announced attacks (and anti-satellite missiles, `actionType` `LAUNCH_ASAT`) heading for you, soonest first, each with `landsInMillis` (frozen while paused). The bundled client shows a blinking countdown banner, pulses a red frame round the screen, sounds a siren and vibrates on each new one. When a battle you lost or held, or a nuke, lands on you, it shows a full-screen card with a sound and a screen shake. Players can mute the alarms on the banner.
- **403** on the news feed → you requested a feed that isn't yours; always poll with your own `playerId`.

---

## 11. Suggested files

The UI lives in `game-app/src/main/resources/static/` and is served by Spring on the same origin as the API (no CORS). Under the `develop` profile, static files are served straight from that source folder (run from the repo root), so edits show on refresh without a rebuild.

```
game-app/src/main/resources/static/
  index.html    // the three screens (#auth, #lobby, #game) + toast container
  styles.css    // phone-first: single column, big tap targets, sticky action bar
  app.js        // state, api(), screen flow, poll loop, render + submit
```

`index.html` skeleton:

```html
<!doctype html>
<html>
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <link rel="stylesheet" href="styles.css">
</head>
<body>
  <section id="auth">...login/register form...</section>
  <section id="lobby" hidden>...create / join...</section>
  <section id="game" hidden>
    <header id="dashboard">...nation, cash, popularity bar...</header>
    <main id="actions">...category sections...</main>
    <aside id="news">...feed...</aside>
    <div id="adminBar" hidden>...start/pause/resume...</div>
  </section>
  <div id="toasts"></div>
  <script src="app.js"></script>
</body>
</html>
```

### CSS tips for phone

- One column, `max-width: 520px; margin: 0 auto;` so it also looks fine on desktop.
- Big buttons (`min-height: 44px`), generous spacing, `position: sticky` action/nav bars.
- Use `@media (prefers-color-scheme: dark)` — leaders playing at night will thank you.
- A `<progress>` or a div-with-width for the popularity bar; color by threshold.

---

## 12. Build order (suggested)

1. `api()` helper + auth screen (register → login → token stored).
2. Lobby: create game (admin) / join by id; detect `RUNNING`.
3. Game screen: poll loop → render the `player` block only.
4. Action catalog fetch + render economy actions + submit (immediate ones first).
5. News feed rendering (it's your feedback channel for timed actions and combat).
6. Full dashboard sections + popularity bar.
7. Targeting (roster endpoint → target picker) → army/diplomacy/espionage actions.
8. Admin console (start/pause/resume) + eliminated/frozen states.

Keep it dumb and declarative: **poll → render everything from the response → post actions → repeat.** The server already does the hard part.
