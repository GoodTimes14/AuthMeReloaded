package fr.xephi.authme.proxy.database;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PremiumDatabaseConfigurationTest {

    @Test
    void shouldRejectUnsafeSqlIdentifiers() {
        assertThrows(IllegalArgumentException.class,
            () -> configuration("authme; DROP TABLE authme", "username", 2, 3_000L));
        assertThrows(IllegalArgumentException.class,
            () -> configuration("authme", "username OR 1=1", 2, 3_000L));
    }

    @Test
    void shouldBoundPoolAndLookupTimeout() {
        assertThrows(IllegalArgumentException.class,
            () -> configuration("authme", "username", 0, 3_000L));
        assertThrows(IllegalArgumentException.class,
            () -> configuration("authme", "username", 33, 3_000L));
        assertThrows(IllegalArgumentException.class,
            () -> configuration("authme", "username", 2, 249L));
    }

    @Test
    void shouldRedactPasswordFromConfigurationString() {
        PremiumDatabaseConfiguration configuration = configuration("authme", "username", 2, 3_000L);

        assertFalse(configuration.toString().contains("super-secret"));
    }

    private static PremiumDatabaseConfiguration configuration(String table, String usernameColumn,
                                                              int poolSize, long timeoutMillis) {
        return new PremiumDatabaseConfiguration(true, ProxyDatabaseType.MYSQL, "localhost", 3306,
            "authme", "authme_proxy", "super-secret", table, usernameColumn, "premiumUUID",
            poolSize, timeoutMillis, false, true, false);
    }
}
