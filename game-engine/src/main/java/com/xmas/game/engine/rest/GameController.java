package com.xmas.game.engine.rest;

import com.xmas.game.common.account.AccountDirectory;
import com.xmas.game.common.error.ForbiddenException;
import com.xmas.game.common.security.SessionIdentity;
import com.xmas.game.engine.api.GameApi;
import com.xmas.game.engine.api.model.GameListing;
import com.xmas.game.engine.api.model.ChangeNationNameRequest;
import com.xmas.game.engine.api.model.ChoosePalaceStyleRequest;
import com.xmas.game.engine.api.model.GameResponse;
import com.xmas.game.engine.api.model.IncomingAttack;
import com.xmas.game.engine.api.model.PalaceResponse;
import com.xmas.game.engine.api.model.UpgradePalaceRequest;
import com.xmas.game.engine.api.model.PlayerResponse;
import com.xmas.game.engine.api.model.PlayerStateResponse;
import com.xmas.game.engine.config.EconomyProperties;
import com.xmas.game.engine.diplomacy.PopularityBoostService;
import com.xmas.game.engine.economy.LandService;
import com.xmas.game.engine.entity.PlayerEconomyEntity;
import com.xmas.game.engine.entity.PlayerMilitaryEntity;
import com.xmas.game.engine.entity.PlayerPalaceEntity;
import com.xmas.game.engine.military.UpkeepService;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.domain.PalacePart;
import com.xmas.game.engine.domain.PalaceStyle;
import com.xmas.game.engine.mapper.GameMapper;
import com.xmas.game.engine.palace.PalaceService;
import com.xmas.game.engine.score.ScoreService;
import com.xmas.game.engine.space.JpaSpaceGateway;
import com.xmas.game.engine.space.SpaceIntelService;
import com.xmas.game.engine.service.GameService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class GameController implements GameApi {

    private final GameService gameService;
    private final SessionIdentity sessionIdentity;
    private final AccountDirectory accountDirectory;
    private final LandService landService;
    private final EconomyProperties economyProperties;
    private final UpkeepService upkeepService;
    private final PopularityBoostService popularityBoostService;
    private final PalaceService palaceService;
    private final ScoreService scoreService;
    private final com.xmas.game.engine.config.PopularityProperties popularityProperties;
    private final JpaSpaceGateway spaceGateway;
    private final SpaceIntelService spaceIntelService;
    private final com.xmas.game.engine.config.SpecialWeaponProperties specialWeaponProperties;
    private final com.xmas.game.engine.config.GameClockProperties clockProperties;
    private final com.xmas.game.engine.research.JpaResearchGateway researchGateway;
    private final com.xmas.game.actions.state.PlayerStateGateway playerStateGateway;
    private final com.xmas.game.engine.specialweapon.JpaSpecialWeaponResolver specialWeaponResolver;
    private final com.xmas.game.engine.research.ResearchModifierService researchModifierService;
    private final com.xmas.game.engine.specialweapon.LastStandService lastStandService;
    private final com.xmas.game.engine.nickname.NicknameService nicknameService;
    private final com.xmas.game.engine.un.UnService unService;
    private final com.xmas.game.engine.stats.ClickStatsService clickStatsService;

    @Override
    public ResponseEntity<GameResponse> createGame() {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(response(gameService.createGame()));
    }

    @Override
    public ResponseEntity<List<GameListing>> listGames(String xSessionToken) {
        UUID accountId = sessionIdentity.requireAccountId(xSessionToken);
        List<GameService.Listing> listings = gameService.listGames(accountId);
        Map<UUID, String> usernames = accountDirectory.usernames(listings.stream()
                .flatMap(listing -> listing.players().stream())
                .filter(PlayerEntity::isAdmin)
                .map(PlayerEntity::getAccountId)
                .toList());
        return ResponseEntity.ok(listings.stream()
                .map(listing -> GameMapper.toGameListing(listing, listing.players().stream()
                        .filter(PlayerEntity::isAdmin)
                        .findFirst()
                        .map(admin -> usernames.get(admin.getAccountId()))
                        .orElse(null)))
                .toList());
    }

    /** The game, with the normal tick length so clients can scale the catalog's durations to its speed. */
    private GameResponse response(com.xmas.game.engine.entity.GameEntity game) {
        return GameMapper.toGameResponse(game).normalTickMillis(clockProperties.getNormalTickMillis());
    }

    @Override
    public ResponseEntity<GameResponse> getGame(UUID gameId, String xSessionToken) {
        sessionIdentity.requireAccountId(xSessionToken);
        return ResponseEntity.ok(response(gameService.getGame(gameId)));
    }

    @Override
    public ResponseEntity<java.util.List<com.xmas.game.engine.api.model.GamePlayerSummary>> getGamePlayers(
            UUID gameId, String xSessionToken) {
        sessionIdentity.requireAccountId(xSessionToken);
        List<PlayerEntity> players = gameService.getPlayers(gameId);
        List<UUID> accountIds = players.stream().map(PlayerEntity::getAccountId).toList();
        Map<UUID, String> usernames = accountDirectory.usernames(accountIds);
        Map<UUID, java.time.Instant> avatars = accountDirectory.avatarVersions(accountIds);
        return ResponseEntity.ok(players.stream()
                .map(player -> GameMapper.toGamePlayerSummary(player, usernames.get(player.getAccountId()))
                        .palaceValue(palaceService.value(player.getId()))
                        .score(scoreService.score(player.getId()))
                        .avatarUrl(avatars.containsKey(player.getAccountId())
                                ? "/account/%s/avatar?v=%d".formatted(player.getAccountId(),
                                        avatars.get(player.getAccountId()).toEpochMilli())
                                : null))
                .toList());
    }

    @Override
    public ResponseEntity<PlayerResponse> joinGame(UUID gameId, String xSessionToken) {
        UUID accountId = sessionIdentity.requireAccountId(xSessionToken);
        PlayerEntity player = gameService.joinGame(gameId, accountId);
        return ResponseEntity.status(HttpStatus.CREATED).body(GameMapper.toPlayerResponse(player));
    }

    @Override
    public ResponseEntity<GameResponse> startGame(UUID gameId, String xSessionToken) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        return ResponseEntity.ok(response(gameService.startGame(gameId, playerId)));
    }

    @Override
    public ResponseEntity<GameResponse> pauseGame(UUID gameId, String xSessionToken) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        return ResponseEntity.ok(response(gameService.pauseGame(gameId, playerId)));
    }

    @Override
    public ResponseEntity<GameResponse> resumeGame(UUID gameId, String xSessionToken) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        return ResponseEntity.ok(response(gameService.resumeGame(gameId, playerId)));
    }

    @Override
    public ResponseEntity<com.xmas.game.engine.api.model.GameActivity> getGameActivity(
            UUID gameId, String xSessionToken, Integer limit) {
        UUID playerId = sessionIdentity.requirePlayer(xSessionToken, gameId);
        return ResponseEntity.ok(GameMapper.toGameActivity(gameService.getGame(gameId),
                gameService.activity(gameId, playerId, limit == null ? 500 : limit)));
    }

    @Override
    public ResponseEntity<PlayerStateResponse> getPlayerState(UUID playerId, String xSessionToken) {
        PlayerEntity player = gameService.getPlayer(playerId);
        UUID viewerId = sessionIdentity.requirePlayer(xSessionToken, player.getGameId());
        // The game master (admin, no nation) sees every nation in full, like its own leader does.
        boolean gameMaster = !viewerId.equals(playerId) && gameService.getPlayer(viewerId).isAdmin();
        boolean fullView = viewerId.equals(playerId) || gameMaster || spaceIntelService.hasSatelliteIntel(viewerId, playerId);
        // Palaces are public: everyone sees everyone's, but only you see your unspent tokens.
        PlayerPalaceEntity palaceEntity = palaceService.palace(playerId);
        PalaceResponse palace = GameMapper.toPalaceResponse(palaceEntity, palaceService.value(palaceEntity),
                viewerId.equals(playerId), palaceService.tierCosts());
        if (!fullView) {
            return ResponseEntity.ok(GameMapper.toLimitedPlayerState(player, gameService.getRelations(playerId))
                    .palace(palace));
        }
        PlayerEconomyEntity economy = gameService.getEconomy(playerId);
        PlayerMilitaryEntity military = gameService.getMilitary(playerId);
        PlayerStateResponse state = GameMapper.toPlayerState(
                player,
                economy,
                landService.capacity(playerId),
                landService.inUse(playerId),
                economyProperties.industryCapacity(economy.getFarms()),
                military,
                upkeepService.perTick(military),
                gameService.getEspionage(playerId),
                gameService.getSpecialWeapons(playerId),
                gameService.getProtection(playerId),
                gameService.getResearch(playerId),
                gameService.getRelations(playerId));
        state.palace(palace);
        state.getEconomy()
                .researchLabs(economy.getResearchLabs())
                .popularityRestPoint(popularityProperties.restPoint(economy.getMonuments()))
                .researchTimeFactor(researchGateway.researchTimeFactor(playerId))
                .nextResearchLabCost(researchGateway.canBuildResearchLab(playerId)
                        ? researchGateway.nextResearchLabCost(playerId) : null);
        if (viewerId.equals(playerId) || gameMaster) {
            // The Mars mission is secret: only on your own state (and the game master's), never through satellites.
            state.spaceProgram(spaceGateway.parts(playerId).stream().map(Enum::name).toList());
        } else {
            // A rival seen through a satellite: only the hardware on the pad, never the parts list.
            state.spaceSighting(PlayerStateResponse.SpaceSightingEnum.fromValue(
                    spaceIntelService.sighting(playerId).name()));
        }
        if (viewerId.equals(playerId)) {
            // Your own parade outlook; rivals (even with satellites) don't see it.
            state.getPlayer()
                    .nextParadeGain(popularityBoostService.nextParadeGain(player))
                    .paradeReadyAtTick(popularityBoostService.paradeReadyAtTick(player))
                    .paradesLeft(popularityBoostService.paradesLeft(player))
                    .popularityCap(com.xmas.game.engine.domain.Popularity.cap(
                            researchModifierService.popularityCapBonus(playerId)))
                    .canVeto(unService.canVeto(player));
            // Your satellites: which rivals they watch, out of how many slots.
            state.satelliteWatch(spaceIntelService.watched(playerId))
                    .satelliteSlots(gameService.getSpecialWeapons(playerId).getEspionageSatellites()
                            * specialWeaponProperties.getSatelliteSlots());
            // What your own strikes would cost you, so the client can refuse one that would topple you.
            state.getSpecialWeapons()
                    .fissionStrikeSelfCost(specialWeaponResolver.launcherWorstCase(playerId, false))
                    .fusionStrikeSelfCost(specialWeaponResolver.launcherWorstCase(playerId, true));
            state.getEspionage().spiesOnOperations(playerStateGateway.spiesOnOperations(playerId))
                    .upkeepPerTick(upkeepService.perTick(gameService.getEspionage(playerId)));
            state.getMilitary().armyShareOnAttacks(playerStateGateway.armyShareOnAttacks(playerId));
            state.getProtection().doublegangersHired(
                    playerStateGateway.takenThisGame(playerId, com.xmas.game.actions.domain.ActionType.HIRE_DOUBLEGANGER));
            state.incoming(gameService.incomingAttacks(playerId).stream()
                    .map(i -> new IncomingAttack(i.id(), i.actorPlayerId(), i.actionType().name(), i.landsInMillis())
                            .quantity(i.quantity()))
                    .toList());
            // A fallen nation's submarine, while it is still at sea.
            com.xmas.game.engine.entity.GameEntity game = gameService.getGame(player.getGameId());
            if (lastStandService.atSea(game, player)) {
                state.lastStand(new com.xmas.game.engine.api.model.LastStand(
                        lastStandService.remaining(player), lastStandService.millisLeft(game, player)));
            }
        }
        return ResponseEntity.ok(state);
    }

    @Override
    public ResponseEntity<PalaceResponse> upgradePalace(UUID playerId, String xSessionToken,
                                                        UpgradePalaceRequest request) {
        PlayerEntity player = gameService.getPlayer(playerId);
        if (!sessionIdentity.requirePlayer(xSessionToken, player.getGameId()).equals(playerId)) {
            throw new ForbiddenException("You may only improve your own palace");
        }
        boolean cash = request.getPayWith() == UpgradePalaceRequest.PayWithEnum.CASH;
        PlayerPalaceEntity palace = palaceService.upgrade(playerId, PalacePart.valueOf(request.getPart().name()), cash);
        return ResponseEntity.ok(GameMapper.toPalaceResponse(palace, palaceService.value(palace), true,
                palaceService.tierCosts()));
    }

    @Override
    public ResponseEntity<PlayerResponse> changeNationName(UUID playerId, String xSessionToken,
                                                           ChangeNationNameRequest request) {
        PlayerEntity player = gameService.getPlayer(playerId);
        if (!sessionIdentity.requirePlayer(xSessionToken, player.getGameId()).equals(playerId)) {
            throw new ForbiddenException("You may only rename your own nation");
        }
        String username = accountDirectory.usernames(java.util.List.of(player.getAccountId()))
                .get(player.getAccountId());
        PlayerEntity renamed = nicknameService.rename(playerId, username, request.getNickname());
        return ResponseEntity.ok(GameMapper.toPlayerResponse(renamed));
    }

    @Override
    public ResponseEntity<Void> reportActivity(UUID playerId, String xSessionToken,
                                               com.xmas.game.engine.api.model.ActivityReport report) {
        PlayerEntity player = gameService.getPlayer(playerId);
        if (!sessionIdentity.requirePlayer(xSessionToken, player.getGameId()).equals(playerId)) {
            throw new ForbiddenException("You may only report your own clicks");
        }
        clickStatsService.report(playerId, report.getClicks(), report.getActions());
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<PalaceResponse> choosePalaceStyle(UUID playerId, String xSessionToken,
                                                            ChoosePalaceStyleRequest request) {
        PlayerEntity player = gameService.getPlayer(playerId);
        if (!sessionIdentity.requirePlayer(xSessionToken, player.getGameId()).equals(playerId)) {
            throw new ForbiddenException("You may only choose your own palace");
        }
        PlayerPalaceEntity palace = palaceService.chooseStyle(playerId, PalaceStyle.valueOf(request.getStyle().name()));
        return ResponseEntity.ok(GameMapper.toPalaceResponse(palace, palaceService.value(palace), true,
                palaceService.tierCosts()));
    }
}
