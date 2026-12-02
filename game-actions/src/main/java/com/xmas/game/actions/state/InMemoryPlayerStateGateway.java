package com.xmas.game.actions.state;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.common.error.BadRequestException;
import java.util.Collection;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory state store used by unit tests. The application wires the
 * JPA-backed implementation from the engine module.
 */
public class InMemoryPlayerStateGateway implements PlayerStateGateway {

    private static final long STARTING_CASH = 1_000_000L;

    private final Map<UUID, Long> cash = new ConcurrentHashMap<>();
    private final Map<UUID, Map<ActionType, Integer>> assets = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> lastStand = new ConcurrentHashMap<>();
    private final Set<UUID> fallen = ConcurrentHashMap.newKeySet();

    /** Test helper: the nation falls; with {@code lastStandWarheads} > 0 its submarine may still fire that many. */
    public void fall(UUID playerId, int lastStandWarheads) {
        fallen.add(playerId);
        lastStand.put(playerId, lastStandWarheads);
    }

    @Override
    public void assertCanAct(UUID playerId) {
        if (fallen.contains(playerId)) {
            throw new BadRequestException("This nation's government has collapsed and can no longer act");
        }
    }

    @Override
    public int lastStandWarheadsLeft(UUID playerId) {
        return lastStand.getOrDefault(playerId, 0);
    }

    @Override
    public void useLastStandWarheads(UUID playerId, int warheads) {
        lastStand.merge(playerId, -warheads, Integer::sum);
    }

    @Override
    public void assertNotFrozen(UUID playerId, boolean militaryAction) {
        // In-memory test gateway: no freeze.
    }

    @Override
    public long getCash(UUID playerId) {
        return cash.computeIfAbsent(playerId, id -> STARTING_CASH);
    }

    @Override
    public void charge(UUID playerId, long amount) {
        cash.merge(playerId, -amount, Long::sum);
    }

    @Override
    public void addAsset(UUID playerId, ActionType assetType, int quantity) {
        assets.computeIfAbsent(playerId, id -> new EnumMap<>(ActionType.class))
                .merge(assetType, quantity, Integer::sum);
    }

    @Override
    public int getAssetCount(UUID playerId, ActionType assetType) {
        return assets.getOrDefault(playerId, Map.of()).getOrDefault(assetType, 0);
    }

    @Override
    public int getFreeLand(UUID playerId) {
        return Integer.MAX_VALUE;   // in-memory test gateway: unlimited land
    }

    @Override
    public void assertValidTarget(UUID actorId, UUID targetId) {
        // in-memory test gateway: every target is valid
    }

    @Override
    public Optional<ActionType> pendingIn(UUID playerId, ActionCategory category) {
        return Optional.empty();   // in-memory test gateway: no queue of its own
    }

    @Override
    public boolean hasPendingAgainst(UUID playerId, Collection<ActionType> types, UUID targetPlayerId) {
        return false;   // in-memory test gateway: no queue of its own
    }
}
