package com.xmas.game.engine.config;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Site admins: the accounts that may open the balance sheet. Not the game master, who is a role in one game. */
@Getter
@Setter
@ConfigurationProperties(prefix = "game.admin")
public class AdminProperties {

    /** Usernames (exact spelling) of the site admins; set per stage, e.g. GAME_ADMIN_USERNAMES=xell. */
    private List<String> usernames = new ArrayList<>();
}
