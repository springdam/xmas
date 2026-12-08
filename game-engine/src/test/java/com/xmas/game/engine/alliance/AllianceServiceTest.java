package com.xmas.game.engine.alliance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.xmas.game.common.domain.Nation;
import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.common.error.ForbiddenException;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.entity.AllianceEntity;
import com.xmas.game.engine.entity.AllianceMemberEntity;
import com.xmas.game.engine.entity.AllianceRequestEntity;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.repository.AllianceMemberRepository;
import com.xmas.game.engine.repository.AllianceRepository;
import com.xmas.game.engine.repository.AllianceRequestRepository;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AllianceServiceTest {

    private final UUID gameId = UUID.randomUUID();
    private final Map<UUID, PlayerEntity> players = new LinkedHashMap<>();
    private final Map<UUID, AllianceEntity> alliances = new LinkedHashMap<>();
    private final Map<UUID, AllianceMemberEntity> members = new LinkedHashMap<>();
    private final Map<UUID, AllianceRequestEntity> requests = new LinkedHashMap<>();
    private final NewsService newsService = mock(NewsService.class);
    private Instant now = Instant.parse("2026-12-24T18:00:00Z");

    private GameEntity game;
    private PlayerEntity usa;
    private PlayerEntity denmark;
    private PlayerEntity japan;
    private PlayerEntity brazil;
    private PlayerEntity admin;
    private AllianceService service;

    @BeforeEach
    void setUp() {
        game = GameEntity.builder().id(gameId).status(GameStatus.RUNNING).currentTick(100)
                .gameTime(Instant.parse("2026-01-01T00:00:00Z")).tickDurationMillis(5000).build();
        usa = nation(Nation.USA);
        denmark = nation(Nation.DENMARK);
        japan = nation(Nation.INDIA);
        brazil = nation(Nation.IRAN);
        admin = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).admin(true).build();
        players.put(admin.getId(), admin);

        GameRepository gameRepository = mock(GameRepository.class);
        when(gameRepository.findById(gameId)).thenAnswer(i -> Optional.of(game));
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        when(playerRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(players.get(i.<UUID>getArgument(0))));
        when(playerRepository.findByGameId(gameId)).thenAnswer(i -> new ArrayList<>(players.values()));

        AllianceRepository allianceRepository = mock(AllianceRepository.class);
        when(allianceRepository.save(any())).thenAnswer(i -> put(alliances, i.<AllianceEntity>getArgument(0), AllianceEntity::getId));
        when(allianceRepository.findById(any())).thenAnswer(i -> Optional.ofNullable(alliances.get(i.<UUID>getArgument(0))));
        when(allianceRepository.findByGameIdOrderByFoundedAt(gameId)).thenAnswer(i -> alliances.values().stream()
                .sorted(Comparator.comparing(AllianceEntity::getFoundedAt)).toList());
        doAnswer(i -> alliances.remove(i.<AllianceEntity>getArgument(0).getId())).when(allianceRepository).delete(any());

        AllianceMemberRepository memberRepository = mock(AllianceMemberRepository.class);
        when(memberRepository.save(any())).thenAnswer(i -> put(members, i.<AllianceMemberEntity>getArgument(0), AllianceMemberEntity::getId));
        when(memberRepository.findByGameId(gameId)).thenAnswer(i -> new ArrayList<>(members.values()));
        when(memberRepository.findByAllianceId(any())).thenAnswer(i -> members.values().stream()
                .filter(m -> m.getAllianceId().equals(i.getArgument(0))).toList());
        when(memberRepository.findByPlayerId(any())).thenAnswer(i -> members.values().stream()
                .filter(m -> m.getPlayerId().equals(i.getArgument(0))).findFirst());
        doAnswer(i -> members.remove(i.<AllianceMemberEntity>getArgument(0).getId())).when(memberRepository).delete(any());

        AllianceRequestRepository requestRepository = mock(AllianceRequestRepository.class);
        when(requestRepository.save(any())).thenAnswer(i -> put(requests, i.<AllianceRequestEntity>getArgument(0), AllianceRequestEntity::getId));
        when(requestRepository.findByGameId(gameId)).thenAnswer(i -> new ArrayList<>(requests.values()));
        when(requestRepository.findByAllianceId(any())).thenAnswer(i -> requests.values().stream()
                .filter(r -> r.getAllianceId().equals(i.getArgument(0))).toList());
        when(requestRepository.findByPlayerId(any())).thenAnswer(i -> requests.values().stream()
                .filter(r -> r.getPlayerId().equals(i.getArgument(0))).findFirst());
        doAnswer(i -> requests.remove(i.<AllianceRequestEntity>getArgument(0).getId())).when(requestRepository).delete(any());

        Clock clock = mock(Clock.class);
        when(clock.instant()).thenAnswer(i -> now = now.plusSeconds(1));   // every step a moment later

        service = new AllianceService(allianceRepository, memberRepository, requestRepository, playerRepository,
                gameRepository, newsService, clock);
    }

    private static <T> T put(Map<UUID, T> store, T entity, java.util.function.Function<T, UUID> id) {
        store.put(id.apply(entity), entity);
        return entity;
    }

    private PlayerEntity nation(Nation nation) {
        PlayerEntity p = PlayerEntity.builder().id(UUID.randomUUID()).gameId(gameId).nation(nation).popularity(60).build();
        players.put(p.getId(), p);
        return p;
    }

    private UUID found(PlayerEntity founder, String name) {
        service.createAlliance(founder.getId(), service.assertCanCreate(founder.getId(), name));
        return alliances.values().stream().filter(a -> a.getName().equals(AllianceService.normalize(name))).findFirst().orElseThrow().getId();
    }

    private void join(PlayerEntity joiner, UUID allianceId) {
        service.assertCanRequestJoin(joiner.getId(), allianceId);
        service.requestJoin(joiner.getId(), allianceId);
        service.approve(gameId, alliances.get(allianceId).getLeaderPlayerId(), allianceId, joiner.getId());
    }

    private UUID allianceOf(PlayerEntity p) {
        return service.overview(gameId, p.getId()).myAllianceId();
    }

    private List<UUID> memberIds(UUID allianceId) {
        return service.overview(gameId, null).alliances().stream()
                .filter(v -> v.alliance().getId().equals(allianceId))
                .flatMap(v -> v.members().stream().map(AllianceMemberEntity::getPlayerId))
                .toList();
    }

    // ---------------------------------------------------------------- founding

    @Test
    void founding_makesTheFounderLeaderAndOnlyMember_andIsPublicNews() {
        UUID north = found(usa, "  North   Pole  ");

        AllianceEntity alliance = alliances.get(north);
        assertThat(alliance.getName()).isEqualTo("North Pole");
        assertThat(alliance.getLeaderPlayerId()).isEqualTo(usa.getId());
        assertThat(alliance.getFoundedTick()).isEqualTo(100);
        assertThat(memberIds(north)).containsExactly(usa.getId());
        verify(newsService).record(eq(gameId), eq(NewsType.DIPLOMACY), eq(NewsVisibility.PUBLIC), eq(usa.getId()),
                isNull(), eq("USA founded the North Pole alliance."), any());
    }

    @Test
    void names_mustBeNonEmpty_shortEnough_andUniqueIgnoringCase() {
        found(usa, "North Pole");

        assertThatThrownBy(() -> service.assertCanCreate(denmark.getId(), "   "))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("1 to 30");
        assertThatThrownBy(() -> service.assertCanCreate(denmark.getId(), null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("1 to 30");
        assertThatThrownBy(() -> service.assertCanCreate(denmark.getId(), "x".repeat(31)))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("1 to 30");
        assertThatThrownBy(() -> service.assertCanCreate(denmark.getId(), "north  POLE"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already an alliance");
        assertThat(service.assertCanCreate(denmark.getId(), "x".repeat(30))).hasSize(30);
    }

    @Test
    void foundingASecondAlliance_leavesTheFirst_andWithdrawsAWaitingRequest() {
        UUID north = found(usa, "North Pole");
        join(denmark, north);
        UUID south = found(japan, "South Pole");
        service.requestJoin(denmark.getId(), south);

        UUID vikings = found(denmark, "Vikings");

        assertThat(allianceOf(denmark)).isEqualTo(vikings);
        assertThat(memberIds(north)).containsExactly(usa.getId());
        assertThat(requests).isEmpty();
    }

    // ---------------------------------------------------------------- joining

    @Test
    void aRequestWaitsForTheLeader_whoSeesIt_andTheRequesterSeesItWaiting() {
        UUID north = found(usa, "North Pole");

        service.requestJoin(denmark.getId(), north);

        assertThat(allianceOf(denmark)).isNull();
        assertThat(service.overview(gameId, denmark.getId()).myRequest().getAllianceId()).isEqualTo(north);
        assertThat(service.overview(gameId, usa.getId()).alliances().get(0).requests())
                .extracting(AllianceRequestEntity::getPlayerId).containsExactly(denmark.getId());
        // Only the leader and the game master see requests; others and the observer screen do not.
        assertThat(service.overview(gameId, admin.getId()).alliances().get(0).requests()).hasSize(1);
        assertThat(service.overview(gameId, japan.getId()).alliances().get(0).requests()).isEmpty();
        assertThat(service.overview(gameId, null).alliances().get(0).requests()).isEmpty();
        verify(newsService).record(eq(gameId), eq(NewsType.DIPLOMACY), eq(NewsVisibility.INVOLVED_ONLY),
                eq(denmark.getId()), eq(usa.getId()), eq("DENMARK asked to join the North Pole alliance."), any());
    }

    @Test
    void approval_makesTheRequesterAMember() {
        UUID north = found(usa, "North Pole");
        service.requestJoin(denmark.getId(), north);

        service.approve(gameId, usa.getId(), north, denmark.getId());

        assertThat(allianceOf(denmark)).isEqualTo(north);
        assertThat(memberIds(north)).containsExactly(usa.getId(), denmark.getId());
        assertThat(requests).isEmpty();
        verify(newsService).record(eq(gameId), eq(NewsType.DIPLOMACY), eq(NewsVisibility.PUBLIC),
                eq(denmark.getId()), eq(usa.getId()), eq("DENMARK joined the North Pole alliance."), any());
    }

    @Test
    void rejection_dropsTheRequest_andOnlyTheTwoHearOfIt() {
        UUID north = found(usa, "North Pole");
        service.requestJoin(denmark.getId(), north);

        service.reject(gameId, usa.getId(), north, denmark.getId());

        assertThat(allianceOf(denmark)).isNull();
        assertThat(requests).isEmpty();
        verify(newsService).record(eq(gameId), eq(NewsType.DIPLOMACY), eq(NewsVisibility.INVOLVED_ONLY),
                eq(usa.getId()), eq(denmark.getId()),
                eq("The North Pole alliance turned down DENMARK's request to join."), any());
    }

    @Test
    void onlyTheLeaderAnswersRequests() {
        UUID north = found(usa, "North Pole");
        join(japan, north);
        service.requestJoin(denmark.getId(), north);

        assertThatThrownBy(() -> service.approve(gameId, japan.getId(), north, denmark.getId()))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.reject(gameId, denmark.getId(), north, denmark.getId()))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.approve(gameId, usa.getId(), north, brazil.getId()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("no request");
    }

    @Test
    void oneRequestAtATime_aNewOneReplacesTheOld_andAskingTwiceIsRefused() {
        UUID north = found(usa, "North Pole");
        UUID south = found(japan, "South Pole");
        service.requestJoin(denmark.getId(), north);

        assertThatThrownBy(() -> service.assertCanRequestJoin(denmark.getId(), north))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already waiting");
        service.requestJoin(denmark.getId(), south);

        assertThat(requests.values()).extracting(AllianceRequestEntity::getAllianceId).containsExactly(south);
        assertThatThrownBy(() -> service.assertCanRequestJoin(usa.getId(), north))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("already in");
    }

    @Test
    void aRequesterMayWithdrawItsRequest() {
        UUID north = found(usa, "North Pole");
        service.requestJoin(denmark.getId(), north);

        service.cancelRequest(gameId, denmark.getId());

        assertThat(requests).isEmpty();
        assertThatThrownBy(() -> service.cancelRequest(gameId, denmark.getId()))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void joiningAnotherAlliance_leavesTheFirstOnlyOnApproval() {
        UUID north = found(usa, "North Pole");
        UUID south = found(japan, "South Pole");
        join(brazil, north);

        service.requestJoin(brazil.getId(), south);
        assertThat(allianceOf(brazil)).isEqualTo(north);   // still in, while the request waits

        service.approve(gameId, japan.getId(), south, brazil.getId());

        assertThat(allianceOf(brazil)).isEqualTo(south);
        assertThat(memberIds(north)).containsExactly(usa.getId());
        assertThat(memberIds(south)).containsExactly(japan.getId(), brazil.getId());
        verify(newsService).record(eq(gameId), eq(NewsType.DIPLOMACY), eq(NewsVisibility.PUBLIC),
                eq(brazil.getId()), isNull(), eq("IRAN left the North Pole alliance."), any());
    }

    // ---------------------------------------------------------------- leaving

    @Test
    void aLeaderWhoLeaves_handsOverToTheLongestStandingMember_whoInheritsTheRequests() {
        UUID north = found(usa, "North Pole");
        join(japan, north);
        join(denmark, north);
        service.requestJoin(brazil.getId(), north);

        service.leave(gameId, usa.getId());

        assertThat(alliances.get(north).getLeaderPlayerId()).isEqualTo(japan.getId());
        assertThat(memberIds(north)).containsExactly(japan.getId(), denmark.getId());
        assertThat(service.overview(gameId, japan.getId()).alliances().get(0).requests())
                .extracting(AllianceRequestEntity::getPlayerId).containsExactly(brazil.getId());
        verify(newsService).record(eq(gameId), eq(NewsType.DIPLOMACY), eq(NewsVisibility.PUBLIC), eq(usa.getId()),
                eq(japan.getId()), eq("USA left the North Pole alliance; INDIA now leads it."), any());
    }

    @Test
    void theLastMemberLeaving_dissolvesTheAlliance_andItsRequestsLapse() {
        UUID north = found(usa, "North Pole");
        service.requestJoin(denmark.getId(), north);

        service.leave(gameId, usa.getId());

        assertThat(alliances).isEmpty();
        assertThat(requests).isEmpty();
        assertThat(service.overview(gameId, denmark.getId()).myRequest()).isNull();
        verify(newsService).record(eq(gameId), eq(NewsType.DIPLOMACY), eq(NewsVisibility.PUBLIC), eq(usa.getId()),
                isNull(), eq("USA left the North Pole alliance, which dissolved."), any());
        // The name is free again.
        assertThat(service.assertCanCreate(denmark.getId(), "North Pole")).isEqualTo("North Pole");
    }

    @Test
    void leavingWithoutAnAllianceIsRefused() {
        assertThatThrownBy(() -> service.leave(gameId, usa.getId()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("not in an alliance");
    }

    // ---------------------------------------------------------------- the fallen and the game master

    @Test
    void aFallenLeaderIsStruckOffOnTheNextTick_andAFallenRequestLapses() {
        UUID north = found(usa, "North Pole");
        join(denmark, north);
        service.requestJoin(brazil.getId(), north);
        usa.setEliminated(true);
        brazil.setEliminated(true);

        service.onTick(game);

        assertThat(alliances.get(north).getLeaderPlayerId()).isEqualTo(denmark.getId());
        assertThat(memberIds(north)).containsExactly(denmark.getId());
        assertThat(requests).isEmpty();
        verify(newsService).record(eq(gameId), eq(NewsType.DIPLOMACY), eq(NewsVisibility.PUBLIC), eq(usa.getId()),
                eq(denmark.getId()), eq("USA fell and was struck from the North Pole alliance; DENMARK now leads it."), any());
    }

    @Test
    void theFallenAndTheGameMasterCannotTakePart() {
        UUID north = found(usa, "North Pole");
        japan.setEliminated(true);

        assertThatThrownBy(() -> service.assertCanRequestJoin(japan.getId(), north))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("fallen");
        assertThatThrownBy(() -> service.assertCanCreate(admin.getId(), "Referees"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Only a nation");
    }

    @Test
    void approvingAFallenNationIsRefused() {
        UUID north = found(usa, "North Pole");
        service.requestJoin(denmark.getId(), north);
        denmark.setEliminated(true);

        assertThatThrownBy(() -> service.approve(gameId, usa.getId(), north, denmark.getId()))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("fallen");
        assertThat(memberIds(north)).containsExactly(usa.getId());
    }

    @Test
    void alliancesOnlyChangeWhileTheGameIsUnderWay() {
        game.setStatus(GameStatus.ENDED);

        assertThatThrownBy(() -> service.assertCanCreate(usa.getId(), "Late"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("under way");
    }

    @Test
    void anAllianceIdFromAnotherGameIsNotFound() {
        UUID north = found(usa, "North Pole");
        alliances.get(north).setGameId(UUID.randomUUID());

        assertThatThrownBy(() -> service.assertCanRequestJoin(denmark.getId(), north))
                .hasMessageContaining("No such alliance");
        verify(newsService, org.mockito.Mockito.never()).record(any(), any(), any(), eq(denmark.getId()), any(),
                anyString(), any());
    }
}
