# xmas-game

Real-time multiplayer strategy game backend. Maven multi-module, Spring Boot 4, Java 24.

## Modules

| Module | Responsibility |
|--------|----------------|
| `game-common` | Shared domain enums (`Nation`), error hierarchy (`ApiException`) |
| `game-account` | Registration, login, session store (Redis prod / in-memory develop) |
| `game-app` | Spring Boot application; imports each module's `@Configuration`, serves all OpenAPI specs, owns Liquibase changelog |

Each business-area module owns its OpenAPI spec under `src/main/resources/openapi` and generates
`@Controller` interfaces at build time (`openapi-generator-maven-plugin`). The app module scans only
`com.xmas.game.app` and `@Import`s each module's `@Configuration`.

## Build & test

```bash
mvn clean test
```

## Run locally (develop profile: H2 + in-memory sessions, no Postgres/Redis needed)

Run from the repo root (the develop profile serves the UI straight from source):

```bash
mvn -pl game-app -am -DskipTests package
SPRING_PROFILES_ACTIVE=develop java -jar game-app/target/game-app-0.0.1-SNAPSHOT.jar
```

`develop` uses the real game timings, so it's what you play a game night on. For quick
testing add the `fast` profile (`SPRING_PROFILES_ACTIVE=develop,fast`): builds and research
become instant, strikes and spy ops take 5 seconds, and election/war-strain timers are short.
Data lives in memory either way and is lost when the server stops.

## Observers

Anyone logged in can **WATCH** a game from the Open games list, in the lobby or while it runs, instead of playing
in it. The observer gets a wide, big-screen view: what is going on (world events, UN votes, armies on the march,
the news) on the left, a world map with every nation, its wars and the moves in flight in the middle, and the
scoreboard (the score, below) on the right. Observers see only public information: no cash, no secret news, no nukes
until they land. API and details: [frontend guide §4 Observer](docs/frontend-implementation-guide.md#observer).

## The score

The leaderboard (players, game master and observers alike) ranks nations by their **score**: what they have built
up, at today's catalog prices. The palace counts 2.5x its value (`game.palace.score-weight`); everything else
counts once: completed research (every level reached), the army (every unit type, nuclear subs, warheads and
satellites included), buildings (research labs beyond the first at their rising prices), land gained beyond the start
(reclaimed or won, at the reclaiming price), the Mars rocket parts built and spies plus counter-intelligence. Cash
never counts. When a nation launches for Mars and wins, it and every nation in its alliance get a further $1M
(`game.score.mars-alliance-bonus`); alliances are frozen once the game ends. Every nation in an alliance of two or
more gets $500k (`game.score.alliance-member-bonus`) while it stays in; a founder alone gets nothing. Every nation a
player brings down is worth $1M more (`game.score.defeat-bonus`): an assassin gets the credit outright, and when the
people topple a leader it goes to the rival that dealt the last damaging blow (a won battle, a warhead that landed, a
heist, sabotage, a cyber attack, vandalism, a toppled monument or an insurgency) within the previous 10 minutes
(`game.score.defeat-credit-ticks`). If nobody struck in that time, the leader fell on their own and nobody gets it. `GET /games/{gameId}/players` returns
the score as `score` next to `palaceValue`.

## The UN

Nations can file resolutions (sanctions, embargoes, ceasefires, aid, repeals and more) and vote on them
for 10 minutes; whoever holds the USA, UK, France, China or Russia can veto. Rules, API and every
resolution's effect: [frontend guide §9](docs/frontend-implementation-guide.md#9-the-united-nations-un-tab).
Tuning lives under `game.un` in `application.yaml`.

## Alliances

A nation can found an alliance and lead it (`CREATE_ALLIANCE`, $10k, gives it a name of up to 30 characters, unique
in the game ignoring case), and any nation can ask to join one (`JOIN_ALLIANCE`, free). A request waits until the
leader approves or rejects it in the World tab. A nation is in at most one alliance and has at most one request
waiting: joining (on approval) or founding another alliance leaves the old one, and a new request replaces the old.
Members may leave at any time, for free. When the leader leaves or falls, the longest-standing member takes over (and
inherits the waiting requests); when the last member leaves, the alliance dissolves and its requests lapse. Fallen
nations are struck from their alliance on the next tick. Alliances, leaders and members are public (World tab,
observer screen, public news); a request to join is seen only by the nation that asked, the leader and the game
master. Alliances have no other effect yet. Rules and API:
[frontend guide §9a](docs/frontend-implementation-guide.md#9a-alliances-world-tab).

## The UN jukebox

While one song plays on the observer screen (a hidden YouTube player), the nations vote in the UN tab on which of
four songs, each from a different category, plays next. The vote closes 15 seconds before the song ends; most votes
wins, ties are drawn by lot, and with no votes one of the four is picked at random. Recently played songs are not
offered again; a march is on offer at least every fourth vote. The songs live in `game-engine/src/main/resources/jukebox-songs.json` (YouTube video ids). To run
the TV without anyone clicking, see [the kiosk guide](docs/jukebox-kiosk.md).

## World events

The game admin (who has no nation) can start world events from the console while the game runs.
Timed events last 5, 10 or 15 minutes (the admin picks; 10 by default) and can be ended early:

| Event | Effect |
|---|---|
| Christmas Truce | No strikes; parades and praise count double |
| Market Crash | Everyone loses 10% cash at once; income -25% |
| Pandemic | Every leader -5 popularity; no parades |
| Economic Boom | Income +50% for everyone |
| Gold Rush | One nation (named or random) earns double |
| Great Blizzard | No space building or launches |
| Internet Blackout | No covert operations (intel gathering still works) |
| Steel Shortage | No army, battery, bomber, nuke or satellite building |
| Nuclear Summit | No nukes built or fired |
| Bank Holiday | No money transfers or heists |

One-off events hit at once: Santa's Gift ($100k to a named or the poorest nation), Earthquake (a
named or random nation loses 25% of each building type), Royal Scandal (a named or the most popular
leader -15 popularity), Christmas Miracle (every leader +10), Mutiny (a named nation or the biggest
army loses 25% of its troops), Robin Hood (20% of the richest nation's cash goes to the poorest) and
Spy Scandal (everyone loses half their spies).

Small events are gentle nudges, 15 minutes by default, inspired by the year's headlines: Bumper
Harvest / Heatwave (farms ±5%), Trade Deal / Power Cuts (factories ±5%), AI Boom / Chip Export Curbs
(robot factories ±5%), Rate Cut / Tech Selloff (banks ±5%), Tycoon's Spy Affair (one nation: leader -3
popularity, robot factories -5%), AI Hotline (no declarations of war), Email Outage (no intelligence
gathering), Rebate Checks ($10k for everyone), Viral Moment (+3 popularity) and Gaffe (-3 popularity).

The admin's console groups events into collapsible sections: Boosts, Nerfs, Shake-ups, Small boosts
and Small nerfs. Events are announced in everyone's news as `WORLD`, show as banners, and what they forbid is greyed
out. API: `GET /world-events/types`, `GET|POST /games/{gameId}/world-events`,
`POST /games/{gameId}/world-events/{eventId}/end`. Tuning lives under `game.world-events` in `application.yaml`.

Then:

```bash
curl -X POST http://localhost:8080/account/register -H 'Content-Type: application/json' -d '{"username":"alice","password":"secret1"}'
curl -X POST http://localhost:8080/account/login    -H 'Content-Type: application/json' -d '{"username":"alice","password":"secret1"}'
```

## Headlines 2026

Real 2026 news the game master can start as world events (`game-engine/src/main/resources/world-headlines.json`,
type `HEADLINE` with a `headlineKey`). Each hits every nation with small effects: building yields (±5–10%),
prices of a category of actions, build or research time while it lasts, and one-off popularity or cash. Boosts,
nerfs and mixed ones (e.g. farms +10%, factories −5%). `game.world-events.headline-strength` scales them all.
The GM draws a random one, searches them or browses them by theme (CONTROL → WORLD EVENTS → HEADLINES 2026).

## War spoils and popularity

- **War spoils** (`game.war`): a won battle plunders `plunder-share` of the loser's cash times the share of their
  forces destroyed, capped at `plunder-max-income-ticks` of their income. A convincing win (30%+ of the loser's forces
  destroyed, `land-capture-loss-fraction`) also takes one plot of land, as long as the loser has any left; a plot
  with a building on it takes the building too.
- **Unrest** (`game.popularity.unrest-*`): above 50% popularity drifts down one point every 5 minutes, above 75%
  every 2.5 minutes. Below 50% it doesn't fall by itself.
- **Public feast** (`HOLD_FEAST`): costs the action's price ($20k) plus 5% of the treasury, +6 popularity,
  once every 10 minutes.
- **Palace**: an upgrade lifts popularity at once by `game.palace.popularity-per-tier` (+1 wood … +4 gold).
- **Imperial Cult** (`RESEARCH_IMPERIAL_CULT`, `game.research.imperial-cult-popularity-cap`): raises the leader's
  popularity ceiling from 100 to 120. It adds no popularity itself; gains simply stop higher. Losses still only stop
  at 0, and unrest keeps pulling a leader above 75% down.

- **Nuclear submarines** (`RESEARCH_NUCLEAR_SUBMARINES` $350k, needs the fission program; `BUILD_NUCLEAR_SUB` $500k,
  one per nation, `game.upkeep.nuclear-sub` $400/tick): a sub never fights, doesn't defend, and battles, nukes and
  desertion never touch it. Its one use is the **last stand**: when a nation with a sub falls, for
  `game.special-weapons.last-stand-millis` (10 minutes, in game ticks, so pauses stop it) its leader can still launch up
  to `last-stand-warheads` (2) of their fission or fusion warheads at any standing nation from the defeat screen, as
  regular strikes at the usual price. `DEMOLISH_NUCLEAR_SUB` (DECOMMISSION under Demolition) scraps the sub for free,
  at once and with no refund: the upkeep stops, and so does the last stand.

- **ICBM/nuke defence batteries** (`BUILD_AIR_DEFENSE_BATTERY`): each stands on a plot of land, like a building, and
  takes a 10% shot at every incoming warhead. They are hardened (`game.economy.air-defense-fragility` 0.2): a lost
  battle or a landed warhead knocks each one out with chance strength x 0.2 (a fission warhead 7%, a fusion one 17%, a
  crushing defeat 6%). Sabotage, cyber attacks and earthquakes never reach them. A seized plot takes a battery only if
  the loser has no farm, factory, robot factory or bank left to lose. `DEMOLISH_AIR_DEFENSE_BATTERY` (under Demolition)
  tears batteries down for free, at once and with no refund, freeing their land.

- **Defensive drone units** (`BUILD_MISSILE_BATTERY`, missile batteries in the code): each adds
  `game.combat.missile-battery-defense` (10) defensive power when the nation is attacked, never marches and costs no
  upkeep. They fall like the rest of the army, so no wall of them makes a nation untouchable: a battle destroys the
  same share of the defender's drones as of its troops (won or lost), and a warhead that lands kills them at the
  troops' rate. Battle news and strike reports count the drones lost.

- **Spy upkeep** (`game.upkeep.spy`, `game.upkeep.counter-intel`): each spy and each secret police officer costs $50
  every tick, paid with the army's upkeep. A nation that can't pay loses 10% of its spies and of its police (rounded
  up) with the deserting troops.

- **Research labs** (`BUILD_RESEARCH_LAB`, `game.research.research-lab-*`): a nation starts with one lab and may
  build up to five. Each lab runs one more research project at a time and makes research 7.5% faster (five labs:
  -30%). Each takes a plot of land and costs double the last: $75k, $150k, $300k, $600k.

All of these are on the site admin's balance sheet.

## Conventions

- API-first: OpenAPI spec per business area → generated controller interfaces → hand-written `@RestController` → `@Service` → repository.
- Data carriers (generated DTO, JPA entity) hold no logic; mapping in static `*Mapper` classes.
- `@Service` uses constructor injection via `@RequiredArgsConstructor`; `@Slf4j` for logging.
- 3rd-party integrations: interface + production impl + `@Profile("develop")` mock.
- UUID identifiers, `Instant` for time, no enum ordinals, no records.
