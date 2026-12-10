package com.xmas.game.engine.diplomacy;

import com.xmas.game.actions.diplomacy.DiplomacyResolver;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.research.ResearchGateway;
import com.xmas.game.actions.service.ActionDefinitionCatalog;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.engine.config.PopularityProperties;
import com.xmas.game.engine.domain.Popularity;
import com.xmas.game.engine.domain.RelationStatus;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerRelationEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRelationRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import com.xmas.game.engine.palace.PalaceService;

@Slf4j
@Component
@RequiredArgsConstructor
public class JpaDiplomacyResolver implements DiplomacyResolver {

    private final PlayerRepository playerRepository;
    private final PlayerRelationRepository relationRepository;
    private final GameRepository gameRepository;
    private final PopularityProperties properties;
    private final NewsService newsService;
    private final PopularityBoostService boosts;
    private final PalaceService palaceService;
    private final ResearchGateway researchGateway;
    private final ActionDefinitionCatalog catalog;
    private final com.xmas.game.engine.research.ResearchModifierService researchModifiers;

    @Override
    @Transactional(readOnly = true)
    public boolean atWar(UUID a, UUID b) {
        return relationRepository.findByPlayerLowAndPlayerHigh(low(a, b), high(a, b))
                .map(r -> r.getStatus() == RelationStatus.WAR)
                .orElse(false);
    }

    @Override
    @Transactional
    public void declareWar(UUID actorId, UUID targetId) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        setRelation(actorId, targetId, RelationStatus.WAR);
        actor.setPopularity(Popularity.lose(actor.getPopularity(), properties.getDeclareWarPenalty()));
        playerRepository.save(actor);
        record(actor, target, NewsVisibility.PUBLIC,
                "%s declared war on %s.".formatted(actor.getNation(), target.getNation()));
    }

    @Override
    @Transactional
    public void declarePeace(UUID actorId, UUID targetId) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        // Only a war that was fought earns the peacemaker anything: declaring war on a friend and making peace at once
        // (or after waiting out the clock) would otherwise pump popularity and farm palace improvements.
        Optional<PlayerRelationEntity> foughtWar = relationRepository
                .findByPlayerLowAndPlayerHigh(low(actorId, targetId), high(actorId, targetId))
                .filter(r -> r.getStatus() == RelationStatus.WAR && r.isBattleFought());
        boolean endedLongWar = foughtWar.filter(r -> palaceService.longWar(r.getUpdatedAt(), actor.getGameId())).isPresent();
        setRelation(actorId, targetId, RelationStatus.PEACE);
        if (endedLongWar) {
            palaceService.award(actorId, "ending the war with %s".formatted(target.getNation()));
        }
        if (foughtWar.isPresent()) {
            actor.setPopularity(Popularity.change(actor.getPopularity(), properties.getDeclarePeaceBonus(),
                    researchModifiers.popularityCapBonus(actorId)));
            playerRepository.save(actor);
        }
        record(actor, target, NewsVisibility.PUBLIC,
                "%s made peace with %s.".formatted(actor.getNation(), target.getNation()));
    }

    @Override
    @Transactional
    public void sendMoney(UUID actorId, UUID targetId, long amount) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        target.setCash(target.getCash() + amount);
        actor.setLastSendMoneyTick(currentTick(actor));
        // Only a real gift wins favour at home, and it wears off like parades do.
        if (amount >= properties.getSendMoneyBonusMinAmount()) {
            int gain = boosts.gain(properties.getSendMoneyBonus(), actor.getPopularityBoostCount(), actorId);
            actor.setPopularity(Popularity.change(actor.getPopularity(), gain, researchModifiers.popularityCapBonus(actorId)));
            actor.setPopularityBoostCount(actor.getPopularityBoostCount() + 1);
        }
        playerRepository.save(target);
        playerRepository.save(actor);
        record(actor, target, NewsVisibility.INVOLVED_ONLY,
                "%s sent $%d in aid to %s.".formatted(actor.getNation(), amount, target.getNation()));
    }

    /** What each DEFCON level means, for the world's news: index 1 to 5. */
    private static final String[] DEFCON_MEANING = {null,
            "nuclear war is imminent", "armed forces ready to deploy", "air force ready to mobilise",
            "intelligence watch stepped up", "peacetime readiness"};

    @Override
    @Transactional(readOnly = true)
    public int defcon(UUID playerId) {
        return player(playerId).getDefcon();
    }

    @Override
    @Transactional
    public void setDefcon(UUID actorId, int level) {
        PlayerEntity actor = player(actorId);
        int before = actor.getDefcon();
        actor.setDefcon(level);
        playerRepository.save(actor);
        String move = level < before ? "raises its alert to" : "stands down to";
        newsService.record(actor.getGameId(), NewsType.DIPLOMACY, NewsVisibility.PUBLIC, actorId, null,
                "%s %s DEFCON %d: %s.".formatted(actor.getNation(), move, level, DEFCON_MEANING[level]),
                gameTime(actor));
    }

    @Override
    @Transactional(readOnly = true)
    public void assertCanSendMoney(UUID actorId, long amount) {
        if (amount > properties.getSendMoneyMaxAmount()) {
            throw new BadRequestException(String.format(Locale.ROOT, "You can send at most $%,d at a time",
                    properties.getSendMoneyMaxAmount()));
        }
        PlayerEntity actor = player(actorId);
        if (actor.getLastSendMoneyTick() == null) {
            return;
        }
        GameEntity game = gameRepository.findById(actor.getGameId())
                .orElseThrow(() -> new NotFoundException("Game not found: " + actor.getGameId()));
        long ticksLeft = actor.getLastSendMoneyTick() + properties.getSendMoneyCooldownTicks() - game.getCurrentTick();
        if (ticksLeft > 0) {
            long seconds = ticksLeft * game.getTickDurationMillis() / 1000;
            throw new BadRequestException("You can send money again in %dm %02ds".formatted(seconds / 60, seconds % 60));
        }
    }

    @Override
    @Transactional
    public void transferTechnology(UUID actorId, UUID targetId, ActionType tech, boolean publicNews) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        int targetLevel = researchGateway.level(targetId, tech);
        int maxLevel = Math.max(1, catalog.getDefinition(tech).getMaxLevel());
        // The target may have caught up (researched, stolen or been given it) while the scientists travelled.
        if (targetLevel >= researchGateway.level(actorId, tech) || targetLevel >= maxLevel) {
            record(actor, target, NewsVisibility.INVOLVED_ONLY,
                    "%s's scientists arrived in %s with %s, but %s already knew it.".formatted(
                            actor.getNation(), target.getNation(), tech, target.getNation()));
            return;
        }
        researchGateway.advanceResearch(targetId, tech);
        record(actor, target, publicNews ? NewsVisibility.PUBLIC : NewsVisibility.INVOLVED_ONLY,
                "%s shared %s (level %d) with %s.".formatted(
                        actor.getNation(), tech, researchGateway.level(targetId, tech), target.getNation()));
    }

    @Override
    @Transactional
    public void holdParade(UUID actorId) {
        PlayerEntity actor = player(actorId);
        int gain = boosts.nextParadeGain(actor);
        actor.setPopularity(Popularity.change(actor.getPopularity(), gain, researchModifiers.popularityCapBonus(actorId)));
        actor.setPopularityBoostCount(actor.getPopularityBoostCount() + 1);
        actor.setLastParadeTick(currentTick(actor));
        actor.setParadesSinceElection(actor.getParadesSinceElection() + 1);
        playerRepository.save(actor);
        newsService.record(actor.getGameId(), NewsType.DIPLOMACY, NewsVisibility.PUBLIC, actorId, null,
                "%s held a grand military parade, rallying popular support (+%d).".formatted(actor.getNation(), gain),
                gameTime(actor));
    }

    @Override
    @Transactional
    public void praiseLeader(UUID actorId, UUID targetId) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        int gain = boosts.gainFor(target, properties.getPraiseBonus(), actorId);
        target.setPopularity(Popularity.change(target.getPopularity(), gain, researchModifiers.popularityCapBonus(targetId)));
        target.setPopularityBoostCount(target.getPopularityBoostCount() + 1);
        playerRepository.save(target);
        actor.setLastPraiseTick(currentTick(actor));
        playerRepository.save(actor);
        record(actor, target, NewsVisibility.PUBLIC,
                "%s publicly praised %s's leadership (+%d).".formatted(actor.getNation(), target.getNation(), gain));
    }

    @Override
    @Transactional(readOnly = true)
    public void assertCanPraise(UUID actorId) {
        PlayerEntity actor = player(actorId);
        if (actor.getLastPraiseTick() == null) {
            return;
        }
        GameEntity game = gameRepository.findById(actor.getGameId())
                .orElseThrow(() -> new NotFoundException("Game not found: " + actor.getGameId()));
        long ticksLeft = actor.getLastPraiseTick() + properties.getPraiseCooldownTicks() - game.getCurrentTick();
        if (ticksLeft > 0) {
            long seconds = ticksLeft * game.getTickDurationMillis() / 1000;
            throw new BadRequestException("You can praise a leader again in %dm %02ds".formatted(seconds / 60, seconds % 60));
        }
    }

    @Override
    @Transactional
    public void holdElection(UUID actorId) {
        PlayerEntity actor = player(actorId);
        actor.setPopularityBoostCount(0);
        actor.setParadesSinceElection(0);
        actor.setFrozenUntilTick(currentTick(actor) + properties.getElectionFreezeTicks());
        playerRepository.save(actor);
        newsService.record(actor.getGameId(), NewsType.DIPLOMACY, NewsVisibility.PUBLIC, actorId, null,
                "%s held a national election, renewing the leader's mandate.".formatted(actor.getNation()),
                gameTime(actor));
    }

    @Override
    @Transactional(readOnly = true)
    public long feastCost(UUID actorId, long minimumCost) {
        return minimumCost + Math.round(player(actorId).getCash() * properties.getFeastTreasuryShare());
    }

    @Override
    @Transactional(readOnly = true)
    public void assertCanHoldFeast(UUID actorId) {
        PlayerEntity actor = player(actorId);
        if (actor.getLastFeastTick() == null) {
            return;
        }
        GameEntity game = gameRepository.findById(actor.getGameId())
                .orElseThrow(() -> new NotFoundException("Game not found: " + actor.getGameId()));
        long ticksLeft = actor.getLastFeastTick() + properties.getFeastCooldownTicks() - game.getCurrentTick();
        if (ticksLeft > 0) {
            long seconds = ticksLeft * game.getTickDurationMillis() / 1000;
            throw new BadRequestException("The next feast is possible in %dm %02ds".formatted(seconds / 60, seconds % 60));
        }
    }

    @Override
    @Transactional
    public void holdFeast(UUID actorId) {
        PlayerEntity actor = player(actorId);
        int before = actor.getPopularity();
        actor.setPopularity(Popularity.change(before, properties.getFeastBonus(), researchModifiers.popularityCapBonus(actorId)));
        actor.setLastFeastTick(currentTick(actor));
        playerRepository.save(actor);
        newsService.record(actor.getGameId(), NewsType.DIPLOMACY, NewsVisibility.PUBLIC, actorId, null,
                "%s threw a great public feast: bread and Christmas cheer for all (+%d).".formatted(
                        actor.getNation(), actor.getPopularity() - before),
                gameTime(actor));
    }

    @Override
    @Transactional(readOnly = true)
    public void assertCanHoldParade(UUID actorId) {
        PlayerEntity actor = player(actorId);
        GameEntity game = gameRepository.findById(actor.getGameId())
                .orElseThrow(() -> new NotFoundException("Game not found: " + actor.getGameId()));
        if (boosts.paradesLeft(actor) <= 0) {
            throw new BadRequestException("You have held %d parades since your last election: hold an election first"
                    .formatted(actor.getParadesSinceElection()));
        }
        long ticksLeft = boosts.paradeReadyAtTick(actor) - game.getCurrentTick();
        if (ticksLeft > 0) {
            long seconds = ticksLeft * game.getTickDurationMillis() / 1000;
            throw new BadRequestException(
                    "The next parade is possible in %dm %02ds".formatted(seconds / 60, seconds % 60));
        }
        if (boosts.nextParadeGain(actor) <= 0) {
            throw new BadRequestException(
                    "The crowds are tired of parades: wait for them to recover, or hold an election");
        }
    }

    private long currentTick(PlayerEntity player) {
        return gameRepository.findById(player.getGameId())
                .map(GameEntity::getCurrentTick)
                .orElse(0L);
    }

    private void setRelation(UUID a, UUID b, RelationStatus status) {
        UUID low = low(a, b);
        UUID high = high(a, b);
        PlayerRelationEntity relation = relationRepository.findByPlayerLowAndPlayerHigh(low, high)
                .orElseGet(() -> PlayerRelationEntity.builder()
                        .id(UUID.randomUUID())
                        .playerLow(low)
                        .playerHigh(high)
                        .build());
        relation.setStatus(status);
        relation.setUpdatedAt(Instant.now());
        relation.setBattleFought(false);   // a new war (or peace) starts unfought
        relationRepository.save(relation);
    }

    private static UUID low(UUID a, UUID b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private static UUID high(UUID a, UUID b) {
        return a.compareTo(b) <= 0 ? b : a;
    }

    private void record(PlayerEntity actor, PlayerEntity target, NewsVisibility visibility, String headline) {
        newsService.record(actor.getGameId(), NewsType.DIPLOMACY, visibility,
                actor.getId(), target.getId(), headline, gameTime(actor));
        log.info("Diplomacy {} -> {}: {}", actor.getId(), target.getId(), headline);
    }

    private Instant gameTime(PlayerEntity player) {
        return gameRepository.findById(player.getGameId())
                .map(GameEntity::getGameTime)
                .orElse(Instant.now());
    }

    private PlayerEntity player(UUID playerId) {
        return playerRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player not found: " + playerId));
    }
}
