package com.xmas.game.engine.state;

import com.xmas.game.actions.domain.ActionCategory;
import com.xmas.game.actions.domain.ActionType;
import com.xmas.game.actions.state.PlayerStateGateway;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.domain.PendingActionStatus;
import com.xmas.game.engine.economy.LandService;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PendingActionEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.entity.PlayerEspionageEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.entity.PlayerProtectionEntity;
import com.xmas.game.engine.entity.PlayerSpecialWeaponsEntity;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PendingActionRepository;
import com.xmas.game.engine.repository.PlayerEconomyRepository;
import com.xmas.game.engine.repository.PlayerEspionageRepository;
import com.xmas.game.engine.repository.PlayerMilitaryRepository;
import com.xmas.game.engine.repository.PlayerProtectionRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.repository.PlayerSpecialWeaponsRepository;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.common.error.NotFoundException;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class JpaPlayerStateGateway implements PlayerStateGateway {

    private final PlayerRepository playerRepository;
    private final PlayerEconomyRepository economyRepository;
    private final PlayerMilitaryRepository militaryRepository;
    private final PlayerEspionageRepository espionageRepository;
    private final PlayerSpecialWeaponsRepository specialWeaponsRepository;
    private final PlayerProtectionRepository protectionRepository;
    private final GameRepository gameRepository;
    private final LandService landService;
    private final PendingActionRepository pendingActionRepository;
    private final com.xmas.game.engine.config.SpecialWeaponProperties specialWeaponProperties;
    private final com.xmas.game.engine.specialweapon.LastStandService lastStandService;

    @Override
    @Transactional(readOnly = true)
    public int lastStandWarheadsLeft(UUID playerId) {
        return lastStandService.warheadsLeft(player(playerId));
    }

    @Override
    @Transactional
    public void useLastStandWarheads(UUID playerId, int warheads) {
        lastStandService.use(player(playerId), warheads);
    }

    @Override
    @Transactional(readOnly = true)
    public void assertCanAct(UUID playerId) {
        PlayerEntity player = player(playerId);
        if (player.isAdmin()) {
            throw new BadRequestException("The admin does not control a nation and cannot perform actions");
        }
        if (player.isEliminated()) {
            throw new BadRequestException("This nation's government has collapsed and can no longer act");
        }
        gameRepository.findById(player.getGameId())
                .filter(game -> game.getStatus() == GameStatus.ENDED)
                .ifPresent(game -> {
                    throw new BadRequestException("The game is over");
                });
    }

    @Override
    @Transactional(readOnly = true)
    public void assertValidTarget(UUID actorId, UUID targetId) {
        PlayerEntity target = player(targetId);
        if (!target.getGameId().equals(player(actorId).getGameId())) {
            throw new BadRequestException("That nation is not in your game");
        }
        if (target.isAdmin()) {
            throw new BadRequestException("The admin does not control a nation and cannot be targeted");
        }
        if (target.isEliminated()) {
            throw new BadRequestException("That nation has fallen and can no longer be targeted");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void assertNotFrozen(UUID playerId, boolean militaryAction) {
        if (militaryAction) {
            return;
        }
        PlayerEntity player = player(playerId);
        if (player.getFrozenUntilTick() <= 0) {
            return;
        }
        long currentTick = gameRepository.findById(player.getGameId())
                .map(GameEntity::getCurrentTick)
                .orElse(Long.MAX_VALUE);
        if (currentTick < player.getFrozenUntilTick()) {
            throw new BadRequestException(
                    "Your government is holding an election; only military actions are allowed until tick "
                            + player.getFrozenUntilTick());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public long getCash(UUID playerId) {
        return player(playerId).getCash();
    }

    @Override
    @Transactional
    public void charge(UUID playerId, long amount) {
        PlayerEntity player = player(playerId);
        player.setCash(player.getCash() - amount);
        playerRepository.save(player);
    }

    @Override
    @Transactional
    public void addAsset(UUID playerId, ActionType assetType, int quantity) {
        switch (assetType) {
            case BUILD_FARM, BUILD_FACTORY, BUILD_ROBOT_FACTORY, BUILD_BANK, RECLAIM_LAND, BUILD_MONUMENT,
                 BUILD_EARLY_WARNING_RADAR -> {
                PlayerEconomyEntity economy = economy(playerId);
                switch (assetType) {
                    case RECLAIM_LAND -> economy.setLandReclaimed(economy.getLandReclaimed() + quantity);
                    case BUILD_MONUMENT -> economy.setMonuments(economy.getMonuments() + quantity);
                    case BUILD_EARLY_WARNING_RADAR ->
                            economy.setEarlyWarningRadars(economy.getEarlyWarningRadars() + quantity);
                    case BUILD_FARM -> economy.setFarms(economy.getFarms() + quantity);
                    case BUILD_FACTORY -> economy.setFactories(economy.getFactories() + quantity);
                    case BUILD_ROBOT_FACTORY -> economy.setRobotFactories(economy.getRobotFactories() + quantity);
                    case BUILD_BANK -> economy.setBanks(economy.getBanks() + quantity);
                    default -> throw new BadRequestException(assetType + " is not a storable asset");
                }
                economyRepository.save(economy);
            }
            case RECRUIT_INFANTRY, RECRUIT_TANK, BUILD_MISSILE_BATTERY, BUILD_AIR_DEFENSE_BATTERY,
                    BUILD_STEALTH_BOMBER, RECRUIT_SPECIAL_OPS, BUILD_NUCLEAR_SUB -> {
                PlayerMilitaryEntity military = military(playerId);
                switch (assetType) {
                    case RECRUIT_INFANTRY -> military.setInfantry(military.getInfantry() + quantity);
                    case RECRUIT_TANK -> military.setTanks(military.getTanks() + quantity);
                    case BUILD_MISSILE_BATTERY -> military.setMissileBatteries(military.getMissileBatteries() + quantity);
                    case BUILD_AIR_DEFENSE_BATTERY ->
                            military.setAirDefenseBatteries(military.getAirDefenseBatteries() + quantity);
                    case BUILD_STEALTH_BOMBER -> military.setStealthBombers(military.getStealthBombers() + quantity);
                    case RECRUIT_SPECIAL_OPS -> military.setSpecialOps(military.getSpecialOps() + quantity);
                    case BUILD_NUCLEAR_SUB -> military.setNuclearSubs(military.getNuclearSubs() + quantity);
                    default -> throw new BadRequestException(assetType + " is not a storable asset");
                }
                militaryRepository.save(military);
            }
            case HIRE_SPIES, HIRE_COUNTER_INTEL -> {
                PlayerEspionageEntity espionage = espionage(playerId);
                switch (assetType) {
                    case HIRE_SPIES -> espionage.setSpies(espionage.getSpies() + quantity);
                    case HIRE_COUNTER_INTEL -> espionage.setCounterIntel(espionage.getCounterIntel() + quantity);
                    default -> throw new BadRequestException(assetType + " is not a storable asset");
                }
                espionageRepository.save(espionage);
            }
            case BUILD_NUKE, BUILD_FUSION_NUKE, BUILD_ESPIONAGE_SATELLITE -> {
                PlayerSpecialWeaponsEntity special = special(playerId);
                switch (assetType) {
                    case BUILD_NUKE -> special.setNukes(special.getNukes() + quantity);
                    case BUILD_FUSION_NUKE -> special.setFusionNukes(special.getFusionNukes() + quantity);
                    case BUILD_ESPIONAGE_SATELLITE ->
                            special.setEspionageSatellites(special.getEspionageSatellites() + quantity);
                    default -> throw new BadRequestException(assetType + " is not a storable asset");
                }
                specialWeaponsRepository.save(special);
            }
            case HIRE_DOUBLEGANGER, BUILD_SECRET_BUNKER, HIRE_NINJA_BODYGUARDS -> {
                PlayerProtectionEntity protection = protection(playerId);
                switch (assetType) {
                    case HIRE_DOUBLEGANGER -> protection.setDoublegangers(protection.getDoublegangers() + quantity);
                    case BUILD_SECRET_BUNKER -> protection.setBunkers(protection.getBunkers() + quantity);
                    case HIRE_NINJA_BODYGUARDS ->
                            protection.setNinjaBodyguards(protection.getNinjaBodyguards() + quantity);
                    default -> throw new BadRequestException(assetType + " is not a storable asset");
                }
                protectionRepository.save(protection);
            }
            default -> throw new BadRequestException(assetType + " is not a storable asset");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public int getFreeLand(UUID playerId) {
        return landService.free(playerId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ActionType> pendingIn(UUID playerId, ActionCategory category) {
        List<ActionType> types = Arrays.stream(ActionType.values()).filter(t -> t.getCategory() == category).toList();
        return pendingActionRepository.findFirstByActorPlayerIdAndActionTypeInAndStatus(
                        playerId, types, PendingActionStatus.PENDING)
                .map(PendingActionEntity::getActionType);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ActionType> pendingResearchProjects(UUID playerId) {
        List<ActionType> types = Arrays.stream(ActionType.values())
                .filter(t -> t.getCategory() == ActionCategory.RESEARCH).toList();
        return pendingActionRepository.findByActorPlayerIdAndActionTypeInAndStatus(playerId, types, PendingActionStatus.PENDING)
                .stream().map(PendingActionEntity::getActionType).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasPendingAgainst(UUID playerId, Collection<ActionType> types, UUID targetPlayerId) {
        return pendingActionRepository.existsByActorPlayerIdAndActionTypeInAndTargetPlayerIdAndStatus(
                playerId, types, targetPlayerId, PendingActionStatus.PENDING);
    }

    @Override
    @Transactional(readOnly = true)
    public int armyShareOnAttacks(UUID playerId) {
        // An attack's quantity is the percentage of the army it sent.
        return (int) pendingActionRepository.sumPendingQuantity(playerId, PendingActionStatus.PENDING,
                java.util.Set.of(ActionType.ATTACK));
    }

    @Override
    @Transactional(readOnly = true)
    public int spiesOnOperations(UUID playerId) {
        // A spy operation's quantity is the number of spies it sent.
        return (int) pendingActionRepository.sumPendingQuantity(playerId, PendingActionStatus.PENDING,
                com.xmas.game.actions.handler.AbstractCovertActionHandler.SPY_OPERATIONS);
    }

    @Override
    @Transactional(readOnly = true)
    public long earlyWarningMillis(UUID targetPlayerId, boolean nuclear) {
        int radars = economyRepository.findById(targetPlayerId).map(PlayerEconomyEntity::getEarlyWarningRadars).orElse(0);
        return radars * (nuclear ? specialWeaponProperties.getEarlyWarningNukeDelayMillis()
                : specialWeaponProperties.getEarlyWarningAttackDelayMillis());
    }

    @Override
    @Transactional(readOnly = true)
    public int takenThisGame(UUID playerId, ActionType type) {
        // Every action, instant ones too, is logged in pending_action for the whole game.
        return (int) pendingActionRepository.sumQuantity(playerId, type,
                java.util.EnumSet.of(PendingActionStatus.PENDING, PendingActionStatus.COMPLETED));
    }

    @Override
    @Transactional(readOnly = true)
    public int getAssetCount(UUID playerId, ActionType assetType) {
        return switch (assetType) {
            case BUILD_FARM -> economy(playerId).getFarms();
            case BUILD_FACTORY -> economy(playerId).getFactories();
            case BUILD_ROBOT_FACTORY -> economy(playerId).getRobotFactories();
            case BUILD_BANK -> economy(playerId).getBanks();
            case BUILD_RESEARCH_LAB -> economy(playerId).getResearchLabs();
            case RECLAIM_LAND -> economy(playerId).getLandReclaimed();
            case BUILD_MONUMENT -> economy(playerId).getMonuments();
            case BUILD_EARLY_WARNING_RADAR -> economy(playerId).getEarlyWarningRadars();
            case RECRUIT_INFANTRY -> military(playerId).getInfantry();
            case RECRUIT_TANK -> military(playerId).getTanks();
            case BUILD_MISSILE_BATTERY -> military(playerId).getMissileBatteries();
            case BUILD_AIR_DEFENSE_BATTERY -> military(playerId).getAirDefenseBatteries();
            case BUILD_STEALTH_BOMBER -> military(playerId).getStealthBombers();
            case RECRUIT_SPECIAL_OPS -> military(playerId).getSpecialOps();
            case BUILD_NUCLEAR_SUB -> military(playerId).getNuclearSubs();
            case HIRE_SPIES -> espionage(playerId).getSpies();
            case HIRE_COUNTER_INTEL -> espionage(playerId).getCounterIntel();
            case BUILD_NUKE -> special(playerId).getNukes();
            case BUILD_FUSION_NUKE -> special(playerId).getFusionNukes();
            case BUILD_ESPIONAGE_SATELLITE -> special(playerId).getEspionageSatellites();
            case HIRE_DOUBLEGANGER -> protection(playerId).getDoublegangers();
            case BUILD_SECRET_BUNKER -> protection(playerId).getBunkers();
            case HIRE_NINJA_BODYGUARDS -> protection(playerId).getNinjaBodyguards();
            default -> throw new BadRequestException(assetType + " is not a storable asset");
        };
    }

    private PlayerEntity player(UUID playerId) {
        return playerRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player not found: " + playerId));
    }

    private PlayerEconomyEntity economy(UUID playerId) {
        return economyRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player economy not found: " + playerId));
    }

    private PlayerMilitaryEntity military(UUID playerId) {
        return militaryRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player military not found: " + playerId));
    }

    private PlayerEspionageEntity espionage(UUID playerId) {
        return espionageRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player espionage not found: " + playerId));
    }

    private PlayerSpecialWeaponsEntity special(UUID playerId) {
        return specialWeaponsRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player special weapons not found: " + playerId));
    }

    private PlayerProtectionEntity protection(UUID playerId) {
        return protectionRepository.findById(playerId)
                .orElseThrow(() -> new NotFoundException("Player protection not found: " + playerId));
    }
}
