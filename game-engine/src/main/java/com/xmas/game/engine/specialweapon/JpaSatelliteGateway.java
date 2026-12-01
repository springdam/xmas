package com.xmas.game.engine.specialweapon;

import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.specialweapon.SatelliteGateway;
import com.xmas.game.combat.random.RandomSource;
import com.xmas.game.common.error.NotFoundException;
import com.xmas.game.engine.config.SpecialWeaponProperties;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.domain.Popularity;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerSpecialWeaponsEntity;
import com.xmas.game.engine.entity.SatelliteWatchEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.PlayerSpecialWeaponsRepository;
import com.xmas.game.engine.repository.SatelliteWatchRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spy satellites in orbit: which rivals each player watches (a fixed number of slots per
 * satellite) and anti-satellite missiles. When a nation loses satellites it loses sight of the
 * rivals it started watching last.
 */
@Component
@RequiredArgsConstructor
public class JpaSatelliteGateway implements SatelliteGateway {

    private final SatelliteWatchRepository watchRepository;
    private final PlayerSpecialWeaponsRepository specialWeaponsRepository;
    private final PlayerMilitaryRepository militaryRepository;
    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final PendingActionRepository pendingActionRepository;
    private final NewsService newsService;
    private final RandomSource random;
    private final SpecialWeaponProperties properties;

    @Override
    @Transactional(readOnly = true)
    public boolean watches(UUID viewerId, UUID targetId) {
        return watchRepository.existsByPlayerIdAndTargetPlayerId(viewerId, targetId);
    }

    @Override
    @Transactional(readOnly = true)
    public int freeSlots(UUID playerId) {
        long onTheirWay = pendingActionRepository.sumPendingQuantity(
                playerId, PendingActionStatus.PENDING, Set.of(ActionType.POINT_SATELLITE));
        return (int) Math.max(0, capacity(playerId) - watchRepository.countByPlayerId(playerId) - onTheirWay);
    }

    @Override
    @Transactional
    public void watch(UUID playerId, UUID targetId) {
        if (watchRepository.existsByPlayerIdAndTargetPlayerId(playerId, targetId)) {
            return;
        }
        PlayerEntity player = player(playerId);
        PlayerEntity target = player(targetId);
        if (watchRepository.countByPlayerId(playerId) >= capacity(playerId)) {
            // A satellite was lost while this one was changing orbit.
            tell(player, targetId, "Your satellite could not take up position over %s: no satellite slot is left."
                    .formatted(target.getNation()));
            return;
        }
        watchRepository.save(SatelliteWatchEntity.builder().id(UUID.randomUUID())
                .playerId(playerId).targetPlayerId(targetId).startedAt(Instant.now()).build());
        tell(player, targetId, "Your spy satellite is now watching %s.".formatted(target.getNation()));
    }

    @Override
    @Transactional
    public void release(UUID playerId, UUID targetId) {
        watchRepository.deleteByPlayerIdAndTargetPlayerId(playerId, targetId);
    }

    @Override
    @Transactional
    public void announceAsat(UUID actorId, UUID targetId) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        actor.setPopularity(Popularity.clamp(actor.getPopularity() - properties.getAsatPopularityCost()));
        playerRepository.save(actor);
        newsService.record(actor.getGameId(), NewsType.ATTACK, NewsVisibility.PUBLIC, actorId, targetId,
                "%s launched an anti-satellite missile at %s's satellites (-%d popularity for %s)."
                        .formatted(actor.getNation(), target.getNation(), properties.getAsatPopularityCost(),
                                actor.getNation()),
                gameTime(actor));
    }

    @Override
    @Transactional
    public void resolveAsat(UUID actorId, UUID targetId) {
        PlayerEntity actor = player(actorId);
        PlayerEntity target = player(targetId);
        PlayerSpecialWeaponsEntity arsenal = special(targetId);
        if (arsenal.getEspionageSatellites() < 1) {
            record(actor, target, "%s's anti-satellite missile found none of %s's satellites left to hit."
                    .formatted(actor.getNation(), target.getNation()));
            return;
        }
        int batteries = militaryRepository.findById(targetId).map(m -> m.getAirDefenseBatteries()).orElse(0);
        if (random.nextDouble() >= hitChance(batteries)) {
            record(actor, target, batteries > 0
                    ? "%s's ICBM/nuke defences shot down %s's anti-satellite missile.".formatted(target.getNation(), actor.getNation())
                    : "%s's anti-satellite missile missed %s's satellites.".formatted(actor.getNation(), target.getNation()));
            return;
        }
        arsenal.setEspionageSatellites(arsenal.getEspionageSatellites() - 1);
        specialWeaponsRepository.save(arsenal);
        record(actor, target, "%s's anti-satellite missile destroyed one of %s's spy satellites (%d left in orbit)."
                .formatted(actor.getNation(), target.getNation(), arsenal.getEspionageSatellites()));
        loseSightBeyondCapacity(target);
    }

    /** The missile's chance to hit: the base chance less what the defences intercept, as for warheads. */
    double hitChance(int defenceBatteries) {
        double interception = Math.min(properties.getMaxInterceptionProbability(),
                defenceBatteries * properties.getInterceptionPerBattery());
        return Math.max(0.0, properties.getAsatHitChance() - interception);
    }

    /** Drops the newest watches the remaining satellites can no longer hold. */
    private void loseSightBeyondCapacity(PlayerEntity owner) {
        List<SatelliteWatchEntity> watches = watchRepository.findByPlayerIdOrderByStartedAt(owner.getId());
        long capacity = capacity(owner.getId());
        for (int i = watches.size() - 1; i >= capacity; i--) {
            SatelliteWatchEntity lost = watches.get(i);
            watchRepository.delete(lost);
            playerRepository.findById(lost.getTargetPlayerId()).ifPresent(rival ->
                    tell(owner, rival.getId(), "Your satellites lost sight of %s.".formatted(rival.getNation())));
        }
    }

    private long capacity(UUID playerId) {
        return (long) special(playerId).getEspionageSatellites() * properties.getSatelliteSlots();
    }

    private void record(PlayerEntity actor, PlayerEntity target, String headline) {
        newsService.record(actor.getGameId(), NewsType.ATTACK, NewsVisibility.PUBLIC, actor.getId(), target.getId(),
                headline, gameTime(actor));
    }

    private void tell(PlayerEntity player, UUID aboutId, String headline) {
        newsService.record(player.getGameId(), NewsType.ESPIONAGE, NewsVisibility.ACTOR_ONLY, player.getId(), aboutId,
                headline, gameTime(player));
    }

    private Instant gameTime(PlayerEntity player) {
        return gameRepository.findById(player.getGameId()).map(GameEntity::getGameTime).orElse(Instant.now());
    }

    private PlayerEntity player(UUID playerId) {
        return playerRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player not found: " + playerId));
    }

    private PlayerSpecialWeaponsEntity special(UUID playerId) {
        return specialWeaponsRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player special weapons not found: " + playerId));
    }
}
