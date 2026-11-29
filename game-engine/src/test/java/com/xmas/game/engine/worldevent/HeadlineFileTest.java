package com.xmas.game.engine.worldevent;

import static org.assertj.core.api.Assertions.assertThat;

import com.xmas.game.engine.domain.WorldEventType;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The real 2026 headlines that ship with the game: complete, small and varied. */
class HeadlineFileTest {

    private final List<Headline> headlines = new HeadlineCatalog().all();

    @Test
    void everyHeadlineIsCompleteAndHasAnEffect() {
        assertThat(headlines).isNotEmpty().allSatisfy(h -> {
            assertThat(h.key()).matches("[a-z0-9-]+");
            assertThat(h.title()).isNotBlank().hasSizeLessThanOrEqualTo(40);
            assertThat(h.headline()).isNotBlank();
            assertThat(h.theme()).isNotBlank();
            assertThat(h.summary(1.0)).as("effects of %s", h.key()).isNotBlank();
        });
    }

    @Test
    void effectsAreSmall() {
        assertThat(headlines).allSatisfy(h -> {
            for (double change : List.of(h.farms(), h.factories(), h.robotFactories(), h.banks(), h.buildTime(),
                    h.researchTime())) {
                assertThat(Math.abs(change)).as("%s", h.key()).isLessThanOrEqualTo(0.10 + 1e-9);
            }
            h.price().values().forEach(v -> assertThat(Math.abs(v)).as("%s price", h.key()).isLessThanOrEqualTo(0.10 + 1e-9));
            assertThat(Math.abs(h.popularity())).as("%s popularity", h.key()).isLessThanOrEqualTo(5);
            assertThat(Math.abs(h.cashAmount())).as("%s cash", h.key()).isLessThanOrEqualTo(25_000);
            assertThat(Math.abs(h.cashShare())).as("%s share", h.key()).isLessThanOrEqualTo(0.03 + 1e-9);
        });
    }

    @Test
    void thereAreBoostsNerfsAndMixedOnes() {
        Map<WorldEventType.Effect, Long> kinds = headlines.stream()
                .collect(Collectors.groupingBy(Headline::effect, Collectors.counting()));
        assertThat(kinds.keySet()).containsExactlyInAnyOrder(WorldEventType.Effect.values());
    }
}
