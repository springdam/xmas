package com.xmas.game.engine.worldevent;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.combat.random.RandomSource;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.engine.config.WorldEventProperties;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.domain.Popularity;
import com.xmas.game.engine.domain.WorldEventType;
import com.xmas.game.engine.economy.BuildingDamageService;
import com.xmas.game.engine.economy.YieldFactors;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerEspionageEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.entity.WorldEventEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerEspionageRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.WorldEventRepository;
import com.xmas.game.engine.un.UnService;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * World events: the game master's levers on a running game. An event either has a one-off effect
 * when it starts (cash, popularity, buildings, troops) or stays in force for the 5, 10 or 15 minutes
 * the game master picks (a truce, a slump, a ban). Every event is announced to everyone.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorldEventService {

    private static final Set<ActionType> NUKES = Set.of(ActionType.BUILD_NUKE, ActionType.BUILD_FUSION_NUKE,
            ActionType.SPECIAL_WEAPON_ATTACK, ActionType.THERMONUCLEAR_STRIKE);

    private final WorldEventRepository eventRepository;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final PlayerEconomyRepository economyRepository;
    private final PlayerMilitaryRepository militaryRepository;
    private final PlayerEspionageRepository espionageRepository;
    private final RandomSource random;
    private final WorldEventProperties properties;
    private final NewsService newsService;
    private final HeadlineCatalog headlines;
    private final com.xmas.game.engine.research.ResearchModifierService researchModifiers;

    /**
     * An event the game master can start: {@code forbids} lists what it stops while in force, and
     * {@code banner} is the line players see then ("{nation}" stands for the nation it hit).
     */
    public record TypeInfo(WorldEventType type, String description, String banner, int defaultMinutes,
                           List<ActionType> forbids) {
    }

    public record Overview(long currentTick, List<WorldEventEntity> events) {
    }

    public List<TypeInfo> types() {
        return Arrays.stream(WorldEventType.values())
                .filter(type -> type != WorldEventType.HEADLINE)   // headlines have their own catalog
                .map(type -> new TypeInfo(type, describe(type), type.isTimed() ? banner(type) : null,
                        type.isTimed() ? defaultMinutes(type) : 0,
                        Arrays.stream(ActionType.values()).filter(action -> forbids(type, action)).toList()))
                .toList();
    }

    public List<Integer> durationMinutes() {
        return properties.getDurationMinutes();
    }

    public int defaultDurationMinutes() {
        return properties.getDefaultDurationMinutes();
    }

    /**
     * Starts an event. {@code durationMinutes} is only for a timed event and must be one of the
     * allowed choices; null means the default.
     */
    @Transactional
    public WorldEventEntity start(UUID gameId, UUID requesterId, WorldEventType type, UUID targetId,
                                  Integer durationMinutes) {
        if (type == WorldEventType.HEADLINE) {
            throw new BadRequestException("Start a headline with its headlineKey");
        }
        GameEntity game = running(gameId);
        requireAdmin(game, requesterId);
        List<PlayerEntity> standing = standing(gameId);
        if (targetId != null) {
            if (!type.isTargetable()) {
                throw new BadRequestException(type.getLabel() + " cannot name a nation");
            }
            standing.stream().filter(p -> p.getId().equals(targetId)).findFirst()
                    .orElseThrow(() -> new BadRequestException("The target must be a standing nation in this game"));
        }
        if (standing.isEmpty()) {
            throw new BadRequestException("No standing nation for the event to hit");
        }
        long ticks = durationTicks(type, durationMinutes);
        if (type.isTimed() && inForce(game).anyMatch(e -> e.getType() == type)) {
            throw new BadRequestException("A %s is already under way".formatted(type.getLabel()));
        }
        long tick = game.getCurrentTick();
        WorldEventEntity event = WorldEventEntity.builder()
                .id(UUID.randomUUID())
                .gameId(gameId)
                .type(type)
                .targetPlayerId(targetId)
                .startedTick(tick)
                .effectiveUntilTick(tick + ticks)
                .build();
        String headline = apply(game, event, standing, UnService.duration(game, ticks));
        eventRepository.save(event);
        newsService.record(gameId, NewsType.WORLD, NewsVisibility.PUBLIC, null, event.getTargetPlayerId(),
                headline, game.getGameTime());
        log.info("World event {} ({}) started in game {}", event.getId(), type, gameId);
        return event;
    }

    /** Ends an event in force before its time. */
    @Transactional
    public WorldEventEntity end(UUID gameId, UUID eventId, UUID requesterId) {
        GameEntity game = running(gameId);
        requireAdmin(game, requesterId);
        WorldEventEntity event = eventRepository.findById(eventId)
                .filter(e -> e.getGameId().equals(gameId))
                .orElseThrow(() -> new NotFoundException("World event not found: " + eventId));
        if (!event.inForce(game.getCurrentTick())) {
            throw new BadRequestException("That event is already over");
        }
        event.setEffectiveUntilTick(game.getCurrentTick());
        eventRepository.save(event);
        newsService.record(gameId, NewsType.WORLD, NewsVisibility.PUBLIC, null, null,
                "The %s is over.".formatted(label(event)), game.getGameTime());
        return event;
    }

    /** Events in force first, then the most recent past ones. */
    @Transactional(readOnly = true)
    public Overview overview(UUID gameId) {
        GameEntity game = game(gameId);
        long tick = game.getCurrentTick();
        List<WorldEventEntity> all = eventRepository.findByGameIdOrderByStartedTickDesc(gameId);
        List<WorldEventEntity> shown = new ArrayList<>(all.stream().filter(e -> e.inForce(tick)).toList());
        all.stream().filter(e -> !e.inForce(tick)).limit(properties.getHistoryShown()).forEach(shown::add);
        return new Overview(tick, shown);
    }

    /** Income multiplier for this nation from the events in force (1.0 if none). */
    @Transactional(readOnly = true)
    public double incomeFactor(GameEntity game, UUID playerId) {
        double factor = 1.0;
        for (WorldEventEntity event : inForce(game).toList()) {
            factor *= switch (event.getType()) {
                case MARKET_CRASH -> properties.getCrashIncomeFactor();
                case ECONOMIC_BOOM -> properties.getBoomIncomeFactor();
                case GOLD_RUSH -> playerId.equals(event.getTargetPlayerId()) ? properties.getGoldRushIncomeFactor() : 1.0;
                default -> 1.0;
            };
        }
        return factor;
    }

    /** How much each kind of this nation's buildings yields under the events in force. */
    @Transactional(readOnly = true)
    public YieldFactors yieldFactors(GameEntity game, UUID playerId) {
        double up = 1 + properties.getMinorYieldChange();
        double down = 1 - properties.getMinorYieldChange();
        YieldFactors factors = YieldFactors.NONE;
        for (WorldEventEntity event : inForce(game).toList()) {
            factors = factors.times(switch (event.getType()) {
                case BUMPER_HARVEST -> new YieldFactors(up, 1, 1, 1);
                case HEATWAVE -> new YieldFactors(down, 1, 1, 1);
                case TRADE_DEAL -> new YieldFactors(1, up, 1, 1);
                case POWER_CUTS -> new YieldFactors(1, down, 1, 1);
                case AI_BOOM -> new YieldFactors(1, 1, up, 1);
                case CHIP_CURBS -> new YieldFactors(1, 1, down, 1);
                case TYCOON_SPY_AFFAIR -> playerId.equals(event.getTargetPlayerId())
                        ? new YieldFactors(1, 1, down, 1) : YieldFactors.NONE;
                case RATE_CUT -> new YieldFactors(1, 1, 1, up);
                case TECH_SELLOFF -> new YieldFactors(1, 1, 1, down);
                case HEADLINE -> headlines.find(event.getHeadlineKey())
                        .map(h -> new YieldFactors(1 + h.farms() * strength(), 1 + h.factories() * strength(),
                                1 + h.robotFactories() * strength(), 1 + h.banks() * strength()))
                        .orElse(YieldFactors.NONE);
                default -> YieldFactors.NONE;
            });
        }
        return factors;
    }

    /** Multiplier for parades and praise lifting this nation (raised during a Christmas Truce). */
    @Transactional(readOnly = true)
    public double boostFactor(PlayerEntity player) {
        return gameRepository.findById(player.getGameId())
                .filter(game -> inForce(game).anyMatch(e -> e.getType() == WorldEventType.CHRISTMAS_TRUCE))
                .map(game -> properties.getTruceBoostFactor())
                .orElse(1.0);
    }

    /** Why an event in force forbids this action, if one does. */
    @Transactional(readOnly = true)
    public Optional<String> forbids(GameEntity game, ActionType type) {
        return inForce(game)
                .filter(e -> forbids(e.getType(), type))
                .findFirst()
                .map(e -> "Not during the %s (%s left)".formatted(label(e),
                        UnService.duration(game, e.getEffectiveUntilTick() - game.getCurrentTick())));
    }

    private static boolean forbids(WorldEventType event, ActionType type) {
        return switch (event) {
            case CHRISTMAS_TRUCE -> UnService.STRIKES.contains(type);
            case PANDEMIC -> type == ActionType.HOLD_PARADE;
            case GREAT_BLIZZARD -> type.getCategory() == ActionCategory.SPACE;
            case INTERNET_BLACKOUT -> UnService.COVERT_OPS.contains(type);
            case STEEL_SHORTAGE -> type.getCategory() == ActionCategory.ARMY
                    || type.getCategory() == ActionCategory.SPECIAL_WEAPONS;
            case NUCLEAR_SUMMIT -> NUKES.contains(type);
            case BANK_HOLIDAY -> type == ActionType.SEND_MONEY || type == ActionType.PERFORM_HEIST;
            case AI_HOTLINE -> type == ActionType.DECLARE_WAR;
            case EMAIL_OUTAGE -> type == ActionType.GATHER_INTELLIGENCE || type == ActionType.INFILTRATE_SPACE_PROGRAM;
            default -> false;
        };
    }

    /** The real 2026 headlines the game master can start. */
    public List<Headline> headlines() {
        return headlines.all();
    }

    public double headlineStrength() {
        return strength();
    }

    /**
     * Starts a real 2026 headline: its one-off popularity and cash at once, its yields, prices and times
     * for the chosen minutes (a headline with only one-off effects has no duration).
     */
    @Transactional
    public WorldEventEntity startHeadline(UUID gameId, UUID requesterId, String key, Integer durationMinutes) {
        Headline headline = headlines.find(key)
                .orElseThrow(() -> new BadRequestException("No headline " + key));
        GameEntity game = running(gameId);
        requireAdmin(game, requesterId);
        List<PlayerEntity> standing = standing(gameId);
        if (standing.isEmpty()) {
            throw new BadRequestException("No standing nation for the headline to hit");
        }
        long ticks = 0;
        if (headline.timed()) {
            int chosen = durationMinutes == null ? properties.getDefaultDurationMinutes() : durationMinutes;
            if (!properties.getDurationMinutes().contains(chosen)) {
                throw new BadRequestException("A headline lasts one of %s minutes".formatted(properties.getDurationMinutes()));
            }
            ticks = chosen * properties.getTicksPerMinute();
            if (inForce(game).anyMatch(e -> key.equals(e.getHeadlineKey()))) {
                throw new BadRequestException("\"%s\" is already in the news".formatted(headline.title()));
            }
        } else if (durationMinutes != null) {
            throw new BadRequestException("\"%s\" happens at once and has no duration".formatted(headline.title()));
        }
        long tick = game.getCurrentTick();
        WorldEventEntity event = WorldEventEntity.builder()
                .id(UUID.randomUUID()).gameId(gameId).type(WorldEventType.HEADLINE).headlineKey(key)
                .startedTick(tick).effectiveUntilTick(tick + ticks).build();
        int popularity = (int) Math.round(headline.popularity() * strength());
        long cash = Math.round(headline.cashAmount() * strength());
        double share = headline.cashShare() * strength();
        for (PlayerEntity player : standing) {
            if (popularity != 0) {
                addPopularity(player, popularity);
            }
            if (cash != 0 || share != 0) {
                long change = cash + Math.round(player.getCash() * share);
                player.setCash(Math.max(0, player.getCash() + change));
            }
            playerRepository.save(player);
        }
        eventRepository.save(event);
        String text = "BREAKING: " + headline.headline()
                + (ticks > 0 ? " (for %s)".formatted(UnService.duration(game, ticks)) : "");
        newsService.record(gameId, NewsType.WORLD, NewsVisibility.PUBLIC, null, null, text, game.getGameTime());
        log.info("Headline {} started in game {}", key, gameId);
        return event;
    }

    /** What actions of this category cost under the headlines in force (1.0 = list price). */
    @Transactional(readOnly = true)
    public double priceFactor(GameEntity game, ActionCategory category) {
        return headlinesInForce(game)
                .mapToDouble(h -> 1 + h.price().getOrDefault(category, 0.0) * strength())
                .reduce(1.0, (a, b) -> a * b);
    }

    /** How long this kind of action takes under the headlines in force (1.0 = as configured). */
    @Transactional(readOnly = true)
    public double timeFactor(GameEntity game, boolean research) {
        return headlinesInForce(game)
                .mapToDouble(h -> 1 + (research ? h.researchTime() : h.buildTime()) * strength())
                .reduce(1.0, (a, b) -> a * b);
    }

    /** An event's name for news and messages: a headline's title, else its type's label. */
    public String label(WorldEventEntity event) {
        return event.getType() == WorldEventType.HEADLINE
                ? headlines.find(event.getHeadlineKey()).map(Headline::title).orElse("headline")
                : event.getType().getLabel();
    }

    private Stream<Headline> headlinesInForce(GameEntity game) {
        return inForce(game).filter(e -> e.getType() == WorldEventType.HEADLINE)
                .map(e -> headlines.find(e.getHeadlineKey())).flatMap(Optional::stream);
    }

    private double strength() {
        return properties.getHeadlineStrength();
    }

    /** Carries out the event's one-off effect and returns its headline ({@code lasts} is its duration). */
    private String apply(GameEntity game, WorldEventEntity event, List<PlayerEntity> standing, String lasts) {
        return switch (event.getType()) {
            case CHRISTMAS_TRUCE -> "WORLD EVENT: A Christmas Truce! No nation may attack or strike for %s, and parades and praise lift spirits twice as high."
                    .formatted(lasts);
            case MARKET_CRASH -> {
                long lost = 0;
                for (PlayerEntity player : standing) {
                    lost += takeCash(player, properties.getCrashCashLoss());
                }
                yield "WORLD EVENT: Markets crash! Nations lose %d%% of their treasuries (%s in all), and income falls %d%% for %s."
                        .formatted(percent(properties.getCrashCashLoss()), money(lost),
                                percent(1 - properties.getCrashIncomeFactor()), lasts);
            }
            case SANTAS_GIFT -> {
                PlayerEntity lucky = target(event, standing, Comparator.comparingLong(PlayerEntity::getCash));
                lucky.setCash(lucky.getCash() + properties.getGiftAmount());
                playerRepository.save(lucky);
                yield "WORLD EVENT: Santa's sleigh lands in %s with %s in gifts!"
                        .formatted(lucky.getNation(), money(properties.getGiftAmount()));
            }
            case PANDEMIC -> {
                standing.forEach(p -> addPopularity(p, -properties.getPandemicPopularityLoss()));
                yield "WORLD EVENT: A pandemic sweeps the globe. Every leader loses %d popularity, and parades are banned for %s."
                        .formatted(properties.getPandemicPopularityLoss(), lasts);
            }
            case ECONOMIC_BOOM -> "WORLD EVENT: An economic boom! Every nation earns %d%% more for %s."
                    .formatted(percent(properties.getBoomIncomeFactor() - 1), lasts);
            case GOLD_RUSH -> {
                PlayerEntity lucky = target(event, standing, null);
                yield "WORLD EVENT: Gold is struck in %s! Its income is %sx for %s."
                        .formatted(lucky.getNation(), trim(properties.getGoldRushIncomeFactor()), lasts);
            }
            case GREAT_BLIZZARD -> "WORLD EVENT: A great blizzard! Every launch pad is snowed in: no space building or launches for %s."
                    .formatted(lasts);
            case INTERNET_BLACKOUT -> "WORLD EVENT: The internet goes dark! No sabotage, hacking, heists, theft or assassinations for %s."
                    .formatted(lasts);
            case STEEL_SHORTAGE -> "WORLD EVENT: A steel shortage! No nation can recruit troops or build weapons for %s."
                    .formatted(lasts);
            case NUCLEAR_SUMMIT -> "WORLD EVENT: A nuclear summit! No nukes may be built or fired for %s."
                    .formatted(lasts);
            case BANK_HOLIDAY -> "WORLD EVENT: A bank holiday! No money can be sent and no bank can be robbed for %s."
                    .formatted(lasts);
            case EARTHQUAKE -> {
                PlayerEntity struck = target(event, standing, null);
                yield "WORLD EVENT: An earthquake hits %s and destroys %s."
                        .formatted(struck.getNation(), BuildingDamageService.describe(quake(struck)));
            }
            case ROYAL_SCANDAL -> {
                PlayerEntity shamed = target(event, standing,
                        Comparator.comparingInt(PlayerEntity::getPopularity).reversed());
                addPopularity(shamed, -properties.getScandalPopularityLoss());
                yield "WORLD EVENT: A royal scandal rocks %s! Its leader loses %d popularity."
                        .formatted(shamed.getNation(), properties.getScandalPopularityLoss());
            }
            case CHRISTMAS_MIRACLE -> {
                standing.forEach(p -> addPopularity(p, properties.getMiraclePopularityGain()));
                yield "WORLD EVENT: A Christmas miracle! Every leader gains %d popularity."
                        .formatted(properties.getMiraclePopularityGain());
            }
            case MUTINY -> {
                PlayerEntity struck = target(event, standing,
                        Comparator.comparingInt(this::troops).reversed());
                yield "WORLD EVENT: Mutiny in %s! %s"
                        .formatted(struck.getNation(), mutiny(struck));
            }
            case ROBIN_HOOD -> {
                PlayerEntity rich = standing.stream().max(Comparator.comparingLong(PlayerEntity::getCash)).orElseThrow();
                PlayerEntity poor = standing.stream().min(Comparator.comparingLong(PlayerEntity::getCash)).orElseThrow();
                if (rich == poor) {
                    yield "WORLD EVENT: Robin Hood rides out, but finds no one to rob.";
                }
                long loot = takeCash(rich, properties.getRobinHoodShare());
                poor.setCash(poor.getCash() + loot);
                playerRepository.save(poor);
                event.setTargetPlayerId(poor.getId());
                yield "WORLD EVENT: Robin Hood robs %s of %s and gives it all to %s!"
                        .formatted(rich.getNation(), money(loot), poor.getNation());
            }
            case BUMPER_HARVEST -> "WORLD EVENT: A bumper harvest! Farms yield %d%% more for %s.".formatted(minorPercent(), lasts);
            case HEATWAVE -> "WORLD EVENT: A heatwave! Rivers run low and crops wilt: farms yield %d%% less for %s.".formatted(minorPercent(), lasts);
            case TRADE_DEAL -> "WORLD EVENT: The great powers sign a trade truce. Factories yield %d%% more for %s.".formatted(minorPercent(), lasts);
            case POWER_CUTS -> "WORLD EVENT: Winter power cuts! Factories yield %d%% less for %s.".formatted(minorPercent(), lasts);
            case AI_BOOM -> "WORLD EVENT: AI mania grips the markets. Robot factories yield %d%% more for %s.".formatted(minorPercent(), lasts);
            case CHIP_CURBS -> "WORLD EVENT: New chip export curbs! Robot factories yield %d%% less for %s.".formatted(minorPercent(), lasts);
            case RATE_CUT -> "WORLD EVENT: Central banks cut rates. Banks yield %d%% more for %s.".formatted(minorPercent(), lasts);
            case TECH_SELLOFF -> "WORLD EVENT: Tech stocks slide for the third day running. Banks yield %d%% less for %s.".formatted(minorPercent(), lasts);
            case AI_HOTLINE -> "WORLD EVENT: The powers open an AI incident hotline. No nation may declare war for %s.".formatted(lasts);
            case EMAIL_OUTAGE -> "WORLD EVENT: A global email outage! No intelligence can be gathered for %s.".formatted(lasts);
            case REBATE_CHECKS -> {
                standing.forEach(p -> {
                    p.setCash(p.getCash() + properties.getRebateAmount());
                    playerRepository.save(p);
                });
                yield "WORLD EVENT: Rebate checks are in the mail! Every nation gets %s."
                        .formatted(money(properties.getRebateAmount()));
            }
            case VIRAL_MOMENT -> {
                PlayerEntity star = target(event, standing, null);
                addPopularity(star, properties.getMinorPopularityChange());
                yield "WORLD EVENT: %s's leader goes viral for all the right reasons: +%d popularity."
                        .formatted(star.getNation(), properties.getMinorPopularityChange());
            }
            case GAFFE -> {
                PlayerEntity fool = target(event, standing, null);
                addPopularity(fool, -properties.getMinorPopularityChange());
                yield "WORLD EVENT: %s's leader is caught on a hot mic: -%d popularity."
                        .formatted(fool.getNation(), properties.getMinorPopularityChange());
            }
            case TYCOON_SPY_AFFAIR -> {
                PlayerEntity shamed = target(event, standing, null);
                addPopularity(shamed, -properties.getMinorPopularityChange());
                yield "WORLD EVENT: %s's top chip tycoon quits over an affair with an alleged foreign spy. Its leader loses %d popularity, and its robot factories yield %d%% less for %s."
                        .formatted(shamed.getNation(), properties.getMinorPopularityChange(), minorPercent(), lasts);
            }
            case SPY_SCANDAL -> {
                int lost = 0;
                for (PlayerEntity player : standing) {
                    lost += spyScandal(player);
                }
                yield "WORLD EVENT: A spy scandal! Agents are unmasked everywhere: %d spies lose their cover."
                        .formatted(lost);
            }
            case HEADLINE -> throw new IllegalStateException("Headlines start through startHeadline");
        };
    }

    /**
     * The nation the event hits: the one named, or else the first by {@code pick}, or a random one
     * when {@code pick} is null. Records it on the event.
     */
    private PlayerEntity target(WorldEventEntity event, List<PlayerEntity> standing, Comparator<PlayerEntity> pick) {
        PlayerEntity chosen;
        if (event.getTargetPlayerId() != null) {
            chosen = standing.stream().filter(p -> p.getId().equals(event.getTargetPlayerId())).findFirst().orElseThrow();
        } else if (pick != null) {
            chosen = standing.stream().min(pick).orElseThrow();
        } else {
            chosen = standing.get(Math.min(standing.size() - 1, (int) (random.nextDouble() * standing.size())));
        }
        event.setTargetPlayerId(chosen.getId());
        return chosen;
    }

    private long takeCash(PlayerEntity player, double share) {
        long loss = (long) Math.floor(player.getCash() * share);
        player.setCash(player.getCash() - loss);
        playerRepository.save(player);
        return loss;
    }

    private void addPopularity(PlayerEntity player, int change) {
        player.setPopularity(Popularity.change(player.getPopularity(), change, researchModifiers.popularityCapBonus(player.getId())));
        playerRepository.save(player);
    }

    private BuildingDamageService.Losses quake(PlayerEntity player) {
        PlayerEconomyEntity economy = economyRepository.findById(player.getId()).orElse(null);
        if (economy == null) {
            return new BuildingDamageService.Losses(0, 0, 0, 0);
        }
        double share = properties.getEarthquakeBuildingLoss();
        BuildingDamageService.Losses losses = new BuildingDamageService.Losses(
                cut(economy.getFarms(), share), cut(economy.getFactories(), share),
                cut(economy.getRobotFactories(), share), cut(economy.getBanks(), share));
        economy.setFarms(economy.getFarms() - losses.getFarms());
        economy.setFactories(economy.getFactories() - losses.getFactories());
        economy.setRobotFactories(economy.getRobotFactories() - losses.getRobotFactories());
        economy.setBanks(economy.getBanks() - losses.getBanks());
        economyRepository.save(economy);
        return losses;
    }

    private int troops(PlayerEntity player) {
        return militaryRepository.findById(player.getId())
                .map(m -> m.getInfantry() + m.getTanks() + m.getStealthBombers() + m.getSpecialOps())
                .orElse(0);
    }

    private String mutiny(PlayerEntity player) {
        PlayerMilitaryEntity military = militaryRepository.findById(player.getId()).orElse(null);
        if (military == null || troops(player) == 0) {
            return "But there was no army to rise up.";
        }
        double share = properties.getMutinyTroopLoss();
        int infantry = cut(military.getInfantry(), share);
        int tanks = cut(military.getTanks(), share);
        int bombers = cut(military.getStealthBombers(), share);
        int specialOps = cut(military.getSpecialOps(), share);
        military.setInfantry(military.getInfantry() - infantry);
        military.setTanks(military.getTanks() - tanks);
        military.setStealthBombers(military.getStealthBombers() - bombers);
        military.setSpecialOps(military.getSpecialOps() - specialOps);
        militaryRepository.save(military);
        return "%d infantry, %d tanks, %d bombers and %d special ops desert."
                .formatted(infantry, tanks, bombers, specialOps);
    }

    private int spyScandal(PlayerEntity player) {
        PlayerEspionageEntity espionage = espionageRepository.findById(player.getId()).orElse(null);
        if (espionage == null) {
            return 0;
        }
        int lost = cut(espionage.getSpies(), properties.getSpyScandalLoss());
        espionage.setSpies(espionage.getSpies() - lost);
        espionageRepository.save(espionage);
        return lost;
    }

    /** The share of {@code count} lost, rounded down. */
    private static int cut(int count, double share) {
        return (int) Math.floor(count * share);
    }

    /** Ticks the event stays in force: 0 for a one-off, else the chosen (or default) minutes. */
    private long durationTicks(WorldEventType type, Integer minutes) {
        if (!type.isTimed()) {
            if (minutes != null) {
                throw new BadRequestException(type.getLabel() + " happens at once and has no duration");
            }
            return 0;
        }
        int chosen = minutes == null ? defaultMinutes(type) : minutes;
        if (!properties.getDurationMinutes().contains(chosen)) {
            List<String> choices = properties.getDurationMinutes().stream().map(String::valueOf).toList();
            throw new BadRequestException("An event lasts %s or %s minutes".formatted(
                    String.join(", ", choices.subList(0, choices.size() - 1)), choices.get(choices.size() - 1)));
        }
        return chosen * properties.getTicksPerMinute();
    }

    private int defaultMinutes(WorldEventType type) {
        return type.isMinor() ? properties.getMinorDefaultDurationMinutes() : properties.getDefaultDurationMinutes();
    }

    private long minorPercent() {
        return percent(properties.getMinorYieldChange());
    }

    /** The banner line while a timed event is in force; "{nation}" stands for the nation it hit. */
    private String banner(WorldEventType type) {
        long pct = minorPercent();
        return switch (type) {
            case CHRISTMAS_TRUCE -> "NO STRIKES, PARADES AND PRAISE COUNT DOUBLE";
            case MARKET_CRASH -> "INCOME DOWN %d%%".formatted(percent(1 - properties.getCrashIncomeFactor()));
            case PANDEMIC -> "NO PARADES";
            case ECONOMIC_BOOM -> "INCOME UP %d%%".formatted(percent(properties.getBoomIncomeFactor() - 1));
            case GOLD_RUSH -> "{nation} EARNS %sX".formatted(trim(properties.getGoldRushIncomeFactor()));
            case GREAT_BLIZZARD -> "ALL SPACE PROGRAMS GROUNDED";
            case INTERNET_BLACKOUT -> "NO COVERT OPERATIONS";
            case STEEL_SHORTAGE -> "NO NEW ARMY OR SPECIAL WEAPONS";
            case NUCLEAR_SUMMIT -> "NO NUKES BUILT OR FIRED";
            case BANK_HOLIDAY -> "NO MONEY TRANSFERS OR HEISTS";
            case BUMPER_HARVEST -> "FARMS +%d%%".formatted(pct);
            case HEATWAVE -> "FARMS -%d%%".formatted(pct);
            case TRADE_DEAL -> "FACTORIES +%d%%".formatted(pct);
            case POWER_CUTS -> "FACTORIES -%d%%".formatted(pct);
            case AI_BOOM -> "ROBOT FACTORIES +%d%%".formatted(pct);
            case CHIP_CURBS -> "ROBOT FACTORIES -%d%%".formatted(pct);
            case TYCOON_SPY_AFFAIR -> "{nation}'S ROBOT FACTORIES -%d%%".formatted(pct);
            case RATE_CUT -> "BANKS +%d%%".formatted(pct);
            case TECH_SELLOFF -> "BANKS -%d%%".formatted(pct);
            case AI_HOTLINE -> "NO DECLARATIONS OF WAR";
            case EMAIL_OUTAGE -> "NO INTELLIGENCE GATHERING";
            default -> null;
        };
    }

    private String describe(WorldEventType type) {
        return switch (type) {
            case CHRISTMAS_TRUCE -> "No nation may attack or strike, and parades and praise lift popularity %sx as much."
                    .formatted(trim(properties.getTruceBoostFactor()));
            case MARKET_CRASH -> "Every nation loses %d%% of its cash at once, and income falls %d%% while it lasts."
                    .formatted(percent(properties.getCrashCashLoss()), percent(1 - properties.getCrashIncomeFactor()));
            case SANTAS_GIFT -> "%s for a nation you name, or the poorest if you name none."
                    .formatted(money(properties.getGiftAmount()));
            case PANDEMIC -> "Every leader loses %d popularity at once, and no one may hold a parade while it lasts."
                    .formatted(properties.getPandemicPopularityLoss());
            case ECONOMIC_BOOM -> "Every nation earns %d%% more while it lasts."
                    .formatted(percent(properties.getBoomIncomeFactor() - 1));
            case GOLD_RUSH -> "One nation earns %sx while it lasts: the one you name, or a random one."
                    .formatted(trim(properties.getGoldRushIncomeFactor()));
            case GREAT_BLIZZARD -> "No space building and no launches for Mars while it lasts.";
            case INTERNET_BLACKOUT -> "No cyber attacks, sabotage, heists, tech theft, assassinations or palace vandalism while it lasts. Gathering intelligence still works.";
            case STEEL_SHORTAGE -> "No nation may recruit troops, build batteries or bombers, or build nukes and satellites while it lasts.";
            case NUCLEAR_SUMMIT -> "No nukes may be built, and no nuclear or thermonuclear strikes, while it lasts.";
            case BANK_HOLIDAY -> "No nation may send money or pull off a heist while it lasts.";
            case EARTHQUAKE -> "The nation you name, or a random one, loses %d%% of its farms, factories, robot factories and banks."
                    .formatted(percent(properties.getEarthquakeBuildingLoss()));
            case ROYAL_SCANDAL -> "The leader you name, or the most popular one, loses %d popularity."
                    .formatted(properties.getScandalPopularityLoss());
            case CHRISTMAS_MIRACLE -> "Every leader gains %d popularity."
                    .formatted(properties.getMiraclePopularityGain());
            case MUTINY -> "The nation you name, or the one with the biggest army, loses %d%% of its troops."
                    .formatted(percent(properties.getMutinyTroopLoss()));
            case ROBIN_HOOD -> "%d%% of the richest nation's cash goes to the poorest."
                    .formatted(percent(properties.getRobinHoodShare()));
            case SPY_SCANDAL -> "Every nation loses %d%% of its spies."
                    .formatted(percent(properties.getSpyScandalLoss()));
            case BUMPER_HARVEST -> "Farms yield %d%% more while it lasts.".formatted(minorPercent());
            case HEATWAVE -> "Rivers run low and crops wilt: farms yield %d%% less while it lasts.".formatted(minorPercent());
            case TRADE_DEAL -> "A trade truce between the great powers: factories yield %d%% more while it lasts.".formatted(minorPercent());
            case POWER_CUTS -> "Winter strikes on the grid: factories yield %d%% less while it lasts.".formatted(minorPercent());
            case AI_BOOM -> "AI mania: robot factories yield %d%% more while it lasts.".formatted(minorPercent());
            case CHIP_CURBS -> "New export curbs on AI chips: robot factories yield %d%% less while it lasts.".formatted(minorPercent());
            case RATE_CUT -> "Central banks cut rates: banks yield %d%% more while it lasts.".formatted(minorPercent());
            case TECH_SELLOFF -> "Tech stocks slide: banks yield %d%% less while it lasts.".formatted(minorPercent());
            case AI_HOTLINE -> "The powers open an AI incident hotline: no nation may declare war while it lasts.";
            case EMAIL_OUTAGE -> "A global email outage: no nation may gather intelligence or infiltrate a space programme while it lasts.";
            case REBATE_CHECKS -> "Every nation gets %s.".formatted(money(properties.getRebateAmount()));
            case VIRAL_MOMENT -> "The leader you name, or a random one, gains %d popularity."
                    .formatted(properties.getMinorPopularityChange());
            case GAFFE -> "The leader you name, or a random one, loses %d popularity."
                    .formatted(properties.getMinorPopularityChange());
            case HEADLINE -> "A real 2026 headline: see the headline catalog.";
            case TYCOON_SPY_AFFAIR -> "A nation's chip tycoon is caught with an alleged spy: the leader you name, or a random one, loses %d popularity, and that nation's robot factories yield %d%% less while it lasts."
                    .formatted(properties.getMinorPopularityChange(), minorPercent());
        };
    }

    private static long percent(double share) {
        return Math.round(share * 100);
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
    }

    /** "$100,000". */
    private static String money(long amount) {
        return "$%,d".formatted(amount).replace(' ', ',');
    }

    private Stream<WorldEventEntity> inForce(GameEntity game) {
        return eventRepository.findByGameIdOrderByStartedTickDesc(game.getId()).stream()
                .filter(e -> e.inForce(game.getCurrentTick()));
    }

    private List<PlayerEntity> standing(UUID gameId) {
        return playerRepository.findByGameId(gameId).stream()
                .filter(p -> !p.isAdmin() && !p.isEliminated())
                .toList();
    }

    private void requireAdmin(GameEntity game, UUID requesterId) {
        playerRepository.findById(requesterId)
                .filter(p -> p.getGameId().equals(game.getId()) && p.isAdmin())
                .orElseThrow(() -> new BadRequestException("Only the game admin can start or end world events"));
    }

    /** The game, which must be running: no events in the lobby, while paused or once it ends. */
    private GameEntity running(UUID gameId) {
        GameEntity game = game(gameId);
        if (game.getStatus() != GameStatus.RUNNING) {
            throw new BadRequestException("World events only happen while the game is running");
        }
        return game;
    }

    private GameEntity game(UUID gameId) {
        return gameRepository.findById(gameId)
                .orElseThrow(() -> new NotFoundException("Game not found: " + gameId));
    }
}
