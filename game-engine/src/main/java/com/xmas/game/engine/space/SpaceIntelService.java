package com.xmas.game.engine.space;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.combat.random.RandomSource;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.domain.SpaceSighting;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PendingActionEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.SatelliteWatchEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerResearchRepository;
import com.xmas.game.engine.repository.PlayerSpacePartRepository;
import com.xmas.game.engine.repository.PlayerSpecialWeaponsRepository;
import com.xmas.game.engine.repository.SatelliteWatchRepository;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What rivals may learn about a Mars programme. Satellites see the hardware on the pad from orbit
 * (a coarse {@link SpaceSighting}); infiltrating spies bring back the part count, as a range that
 * tightens with their odds, and with luck what is being built now.
 */
@Service
@RequiredArgsConstructor
public class SpaceIntelService {

    /** Every part of the ship (the launch itself is not a part). */
    public static final List<ActionType> PARTS = Arrays.stream(ActionType.values())
            .filter(type -> type.getCategory() == ActionCategory.SPACE && type != ActionType.SPACE_LAUNCH)
            .toList();

    private final PlayerSpacePartRepository spacePartRepository;
    private final PendingActionRepository pendingActionRepository;
    private final GameRepository gameRepository;
    private final PlayerResearchRepository researchRepository;
    private final PlayerSpecialWeaponsRepository specialWeaponsRepository;
    private final SatelliteWatchRepository watchRepository;

    /**
     * Satellite intel on one rival: the Satellite Network research, a satellite in orbit, and one
     * of its slots pointed at that rival.
     */
    @Transactional(readOnly = true)
    public boolean hasSatelliteIntel(UUID viewerId, UUID targetId) {
        return researchRepository.findByPlayerIdAndResearchType(viewerId, ActionType.RESEARCH_SATELLITE_NETWORK).isPresent()
                && specialWeaponsRepository.findById(viewerId)
                        .map(s -> s.getEspionageSatellites() > 0)
                        .orElse(false)
                && watchRepository.existsByPlayerIdAndTargetPlayerId(viewerId, targetId);
    }

    /** The rivals the player's satellites watch, oldest first. */
    @Transactional(readOnly = true)
    public List<UUID> watched(UUID playerId) {
        return watchRepository.findByPlayerIdOrderByStartedAt(playerId).stream()
                .map(SatelliteWatchEntity::getTargetPlayerId)
                .toList();
    }

    /** How far along the player's programme looks from orbit. */
    @Transactional(readOnly = true)
    public SpaceSighting sighting(UUID playerId) {
        return SpaceSighting.of(built(playerId), PARTS.size());
    }

    /**
     * The infiltrators' report. {@code clarity} (0..1) sets how tight the part range is and the
     * chance they also find out what is under construction right now.
     */
    @Transactional(readOnly = true)
    public String report(PlayerEntity target, double clarity, double uncertainty, RandomSource random) {
        double clear = Math.max(0.0, Math.min(1.0, clarity));
        int total = PARTS.size();
        int built = built(target.getId());
        Optional<PendingActionEntity> underWay = pendingActionRepository.findFirstByActorPlayerIdAndActionTypeInAndStatus(
                target.getId(), PARTS, PendingActionStatus.PENDING);
        String head = "SPACE INTEL on %s (%.0f%% confidence) — ".formatted(target.getNation(), clear * 100);

        if (built == 0 && underWay.isEmpty()) {
            return head + "No sign of a Mars programme.";
        }
        if (built >= total) {
            return head + "Mars programme: %d of %d parts built. SHIP COMPLETE: it can launch for Mars at any moment!"
                    .formatted(total, total);
        }
        int halfWidth = (int) Math.round(total * uncertainty * (1 - clear));
        int low = Math.max(0, built - halfWidth);
        int high = Math.min(total - 1, built + halfWidth);
        String count = low == high ? String.valueOf(built) : low + "-" + high;
        String work;
        if (random.nextDouble() >= clear) {
            work = "Current work: not uncovered.";
        } else if (underWay.isEmpty()) {
            work = "Current work: nothing under construction.";
        } else {
            PendingActionEntity part = underWay.get();
            work = "Currently building: %s (%s left).".formatted(partName(part.getActionType()),
                    timeLeft(target, part.getCompletesAt()));
        }
        return head + "Mars programme: %s of %d parts built. %s".formatted(count, total, work);
    }

    private int built(UUID playerId) {
        return (int) spacePartRepository.findByPlayerId(playerId).stream()
                .map(p -> p.getPart())
                .filter(PARTS::contains)
                .distinct()
                .count();
    }

    /** "about 7 min", or "under a minute"; a paused game's clock stands still. */
    private String timeLeft(PlayerEntity target, Instant completesAt) {
        Instant now = gameRepository.findById(target.getGameId())
                .map(GameEntity::getPausedAt)
                .orElse(null);
        long millis = Math.max(0, completesAt.toEpochMilli() - (now != null ? now : Instant.now()).toEpochMilli());
        long minutes = Math.round(millis / 60_000.0);
        return minutes < 1 ? "under a minute" : "about %d min".formatted(minutes);
    }

    static String partName(ActionType part) {
        return part.name().replace("SPACE_", "").replace('_', ' ').toLowerCase();
    }
}
