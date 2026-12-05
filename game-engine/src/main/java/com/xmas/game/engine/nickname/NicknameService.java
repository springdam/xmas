package com.xmas.game.engine.nickname;

import com.xmas.game.common.error.BadRequestException;
import com.xmas.game.engine.domain.GameStatus;
import com.xmas.game.engine.domain.Popularity;
import com.xmas.game.engine.entity.GameEntity;
import com.xmas.game.engine.entity.PlayerEntity;
import com.xmas.game.engine.jukebox.JukeboxService;
import com.xmas.game.engine.repository.GameRepository;
import com.xmas.game.engine.repository.PlayerRepository;
import com.xmas.game.engine.research.ResearchModifierService;
import com.xmas.game.newsfeed.domain.NewsType;
import com.xmas.game.newsfeed.domain.NewsVisibility;
import com.xmas.game.newsfeed.service.NewsService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Change Nation name: a nation may go by a name of its own. A new name unsettles the people: it costs
 * {@link #POPULARITY_COST} popularity, and for {@link #STRAIN} afterwards every popularity loss from others hurts 15%
 * more (see {@link PlayerEntity#popularityLoss}). Everyone sees the new name, and the world news reports it.
 */
@Slf4j
@Service
public class NicknameService {

    public static final int POPULARITY_COST = 10;
    public static final Duration STRAIN = Duration.ofMinutes(15);
    public static final int MAX_LENGTH = 30;

    private final PlayerRepository playerRepository;
    private final GameRepository gameRepository;
    private final ResearchModifierService researchModifiers;
    private final NewsService newsService;
    private final JukeboxService jukeboxService;
    private final Clock clock;

    @Autowired
    public NicknameService(PlayerRepository playerRepository, GameRepository gameRepository,
                           ResearchModifierService researchModifiers, NewsService newsService,
                           JukeboxService jukeboxService) {
        this(playerRepository, gameRepository, researchModifiers, newsService, jukeboxService, Clock.systemUTC());
    }

    NicknameService(PlayerRepository playerRepository, GameRepository gameRepository,
                    ResearchModifierService researchModifiers, NewsService newsService,
                    JukeboxService jukeboxService, Clock clock) {
        this.playerRepository = playerRepository;
        this.gameRepository = gameRepository;
        this.researchModifiers = researchModifiers;
        this.newsService = newsService;
        this.jukeboxService = jukeboxService;
        this.clock = clock;
    }

    /** Renames the player's nation. {@code username} is the player's account name (for SteffansGermanPerk). */
    @Transactional
    public PlayerEntity rename(UUID playerId, String username, String requested) {
        PlayerEntity player = playerRepository.findById(playerId)
                .orElseThrow(() -> new BadRequestException("No such player"));
        GameEntity game = gameRepository.findById(player.getGameId())
                .orElseThrow(() -> new BadRequestException("No such game"));
        if (player.isAdmin() || player.getNation() == null) {
            throw new BadRequestException("Only a nation can change its name");
        }
        if (player.isEliminated()) {
            throw new BadRequestException("A fallen nation cannot change its name");
        }
        if (game.getStatus() != GameStatus.RUNNING && game.getStatus() != GameStatus.PAUSED) {
            throw new BadRequestException("Names can only be changed while the game is under way");
        }
        String nickname = requested == null ? "" : requested.strip().replaceAll("\\s+", " ");
        if (nickname.isEmpty() || nickname.length() > MAX_LENGTH) {
            throw new BadRequestException("A nation name must be 1 to %d characters".formatted(MAX_LENGTH));
        }
        if (nickname.equals(player.getNickname())) {
            throw new BadRequestException("Your nation already has that name");
        }

        String oldName = displayName(player);
        Instant now = clock.instant();
        player.setNickname(nickname);
        boolean perk = SteffansGermanPerk.applies(username, nickname);
        if (perk) {
            player.setGermanPerk(true);
            player.setNicknameStrainUntil(null);
            player.setPopularity(Popularity.change(player.getPopularity(), SteffansGermanPerk.POPULARITY_GAIN,
                    researchModifiers.popularityCapBonus(playerId)));
        } else {
            player.setNicknameStrainUntil(now.plus(STRAIN));
            player.setPopularity(Popularity.lose(player.getPopularity(), POPULARITY_COST));
        }
        playerRepository.save(player);
        newsService.record(game.getId(), NewsType.WORLD, NewsVisibility.PUBLIC, playerId, null,
                "%s now calls itself %s.".formatted(oldName, nickname), game.getGameTime());
        if (perk) {
            log.info("Steffan's German perk is on in game {}", game.getId());
            jukeboxService.playNow(game.getId(), SteffansGermanPerk.ANTHEM_SONG_ID);
        }
        return player;
    }

    /** The name the world knows the nation by: its nickname, else its real name. */
    public static String displayName(PlayerEntity player) {
        if (player.getNickname() != null) {
            return player.getNickname();
        }
        return player.getNation() == null ? "A nation" : player.getNation().name().replace('_', ' ');
    }
}
