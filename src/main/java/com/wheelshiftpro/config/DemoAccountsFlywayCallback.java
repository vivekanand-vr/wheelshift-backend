package com.wheelshiftpro.config;

import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;

/**
 * Disables the demo login accounts outside development.
 *
 * <p>The versioned migrations V2, V7 and V8 create six demo employees (one of them a SUPER_ADMIN), all with
 * the published password {@code admin123}. Those migrations have already run on existing databases and must
 * not be edited (Flyway checksums), so they still insert the accounts on every new database. This callback
 * runs after every {@code migrate}, before the web server starts, and, unless
 * {@code wheelshift.demo-accounts.enabled=true} (the {@code dev} profile), sets each demo account that still
 * has the demo password to {@code INACTIVE}, replaces the hash with a value no password can match, and
 * revokes its tokens.
 *
 * <p>Accounts whose password has been changed are real accounts that happen to use a demo address; they
 * are left alone. To create the first administrator on a new installation, see
 * {@link BootstrapAdminInitializer}.
 */
@Component
@Slf4j
public class DemoAccountsFlywayCallback implements Callback {

    /** BCrypt hash of {@code admin123}, used by V2, V7 and V8. */
    static final String DEMO_PASSWORD_HASH = "$2a$10$UEVvqDoY24DCOvv0bJCeLO5kdSYtgZSGQzbW9A9xBJ2GbN746I.4y";

    /** Not a BCrypt hash, so {@code BCryptPasswordEncoder.matches} is always false for it. */
    static final String DISABLED_PASSWORD_HASH = "!demo-account-disabled";

    static final List<String> DEMO_EMAILS = List.of(
            "superadmin@wheelshift.com",
            "admin@wheelshift.com",
            "sales.manager@wheelshift.com",
            "inspector@wheelshift.com",
            "finance@wheelshift.com",
            "store@wheelshift.com");

    static final String DISABLE_SQL = "UPDATE employees SET status = 'INACTIVE', password_hash = ?, "
            + "token_version = token_version + 1 WHERE password_hash = ? AND email IN ("
            + String.join(", ", DEMO_EMAILS.stream().map(e -> "?").toList()) + ")";

    private final boolean demoAccountsEnabled;

    public DemoAccountsFlywayCallback(@Value("${wheelshift.demo-accounts.enabled:false}") boolean demoAccountsEnabled) {
        this.demoAccountsEnabled = demoAccountsEnabled;
    }

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.AFTER_MIGRATE && !demoAccountsEnabled;
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return true;
    }

    @Override
    public void handle(Event event, Context context) {
        try {
            int disabled = disableDemoAccounts(context.getConnection());
            if (disabled > 0) {
                log.warn("Disabled {} demo account(s) that still used the published demo password. "
                        + "Set BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD to create the first administrator, "
                        + "or enable demo accounts for development with wheelshift.demo-accounts.enabled=true.",
                        disabled);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not disable the demo accounts", e);
        }
    }

    /** @return the number of accounts disabled */
    static int disableDemoAccounts(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(DISABLE_SQL)) {
            statement.setString(1, DISABLED_PASSWORD_HASH);
            statement.setString(2, DEMO_PASSWORD_HASH);
            for (int i = 0; i < DEMO_EMAILS.size(); i++) {
                statement.setString(i + 3, DEMO_EMAILS.get(i));
            }
            return statement.executeUpdate();
        }
    }

    @Override
    public String getCallbackName() {
        return "disableDemoAccounts";
    }
}
