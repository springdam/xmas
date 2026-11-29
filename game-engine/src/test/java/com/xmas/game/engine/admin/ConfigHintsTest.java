package com.xmas.game.engine.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class ConfigHintsTest {

    @Test
    void readsInlineAndPrecedingComments() {
        Map<String, String> hints = ConfigHints.parse("""
                game:
                  economy:
                    farm-yield: 60          # income per farm
                    # A beaten defender loses buildings.
                    battle-damage-scale: 0.3
                  actions:
                    definitions:
                      build-farm:
                        description: "Feeds 3 # factories"
                  un:
                    quorum: 0.5
                """);

        assertThat(hints).containsEntry("game.economy.farm-yield", "income per farm")
                .containsEntry("game.economy.battle-damage-scale", "A beaten defender loses buildings.")
                .doesNotContainKey("game.actions.definitions.build-farm.description")
                .doesNotContainKey("game.un.quorum");
    }
}
