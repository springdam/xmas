package com.xmas.game.engine.rest;

import com.xmas.game.engine.admin.AdminAccess;
import com.xmas.game.engine.admin.BalanceService;
import com.xmas.game.engine.api.AdminApi;
import com.xmas.game.engine.api.model.AdminStatus;
import com.xmas.game.engine.api.model.BalanceChange;
import com.xmas.game.engine.api.model.BalanceGroup;
import com.xmas.game.engine.api.model.BalanceSetting;
import com.xmas.game.engine.api.model.BalanceSheet;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** The site admin's balance sheet: every price and stat, changed live. */
@RestController
@RequiredArgsConstructor
public class AdminController implements AdminApi {

    private final AdminAccess adminAccess;
    private final BalanceService balanceService;

    @Override
    public ResponseEntity<AdminStatus> getAdminStatus(String xSessionToken) {
        return ResponseEntity.ok(new AdminStatus()
                .admin(adminAccess.admin(xSessionToken).isPresent())
                .username(adminAccess.username(xSessionToken)));
    }

    @Override
    public ResponseEntity<BalanceSheet> getBalanceSheet(String xSessionToken) {
        adminAccess.requireAdmin(xSessionToken);
        return ResponseEntity.ok(new BalanceSheet().groups(balanceService.sheet().stream()
                .map(g -> new BalanceGroup().key(g.key()).title(g.title()).description(g.description())
                        .settings(g.settings().stream().map(AdminController::toSetting).toList()))
                .toList()));
    }

    @Override
    public ResponseEntity<BalanceSetting> changeBalanceSetting(String xSessionToken, BalanceChange change) {
        String admin = adminAccess.requireAdmin(xSessionToken);
        return ResponseEntity.ok(toSetting(balanceService.change(change.getKey(), change.getValue(), admin)));
    }

    @Override
    public ResponseEntity<BalanceSetting> resetBalanceSetting(String xSessionToken, String key) {
        String admin = adminAccess.requireAdmin(xSessionToken);
        return ResponseEntity.ok(toSetting(balanceService.reset(key, admin)));
    }

    private static BalanceSetting toSetting(BalanceService.Setting s) {
        return new BalanceSetting()
                .key(s.key()).section(s.section()).label(s.label()).hint(s.hint())
                .type(BalanceSetting.TypeEnum.fromValue(s.type().name())).unit(s.unit())
                .value(s.value()).defaultValue(s.defaultValue()).overridden(s.overridden())
                .updatedBy(s.updatedBy())
                .updatedAt(s.updatedAt() == null ? null : s.updatedAt().atOffset(ZoneOffset.UTC));
    }
}
