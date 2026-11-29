package com.xmas.game.engine.admin;

import com.xmas.game.common.account.AccountDirectory;
import com.xmas.game.common.error.ForbiddenException;
import com.xmas.game.common.security.SessionIdentity;
import com.xmas.game.engine.config.AdminProperties;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Who is a site admin: a logged-in account whose username is listed in game.admin.usernames. */
@Component
@RequiredArgsConstructor
public class AdminAccess {

    private final SessionIdentity sessionIdentity;
    private final AccountDirectory accountDirectory;
    private final AdminProperties properties;

    /** The caller's username if they are a site admin. */
    public Optional<String> admin(String sessionToken) {
        UUID accountId = sessionIdentity.requireAccountId(sessionToken);
        String username = accountDirectory.usernames(List.of(accountId)).get(accountId);
        return Optional.ofNullable(username).filter(properties.getUsernames()::contains);
    }

    /** The caller's username, or 403 if they are not a site admin. */
    public String requireAdmin(String sessionToken) {
        return admin(sessionToken).orElseThrow(() -> new ForbiddenException("Only site admins can change the game's balance"));
    }

    public String username(String sessionToken) {
        UUID accountId = sessionIdentity.requireAccountId(sessionToken);
        return accountDirectory.usernames(List.of(accountId)).get(accountId);
    }
}
