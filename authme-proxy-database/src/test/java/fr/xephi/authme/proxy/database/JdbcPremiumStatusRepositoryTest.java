package fr.xephi.authme.proxy.database;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JdbcPremiumStatusRepositoryTest {

    private JdbcDataSource dataSource;
    private JdbcPremiumStatusRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:premium-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        PremiumDatabaseConfiguration configuration = configuration("authme");
        repository = new JdbcPremiumStatusRepository(dataSource, configuration);
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate("CREATE TABLE authme (username VARCHAR(255) PRIMARY KEY, premiumUUID VARCHAR(36))");
            statement.executeUpdate("CREATE TABLE authme_pending_premium (username VARCHAR(255) PRIMARY KEY, "
                + "mojang_uuid VARCHAR(36), expires_at BIGINT)");
            statement.executeUpdate("INSERT INTO authme VALUES ('alice', '8667ba71-b85a-4004-af54-457a9734eed7')");
            statement.executeUpdate("INSERT INTO authme VALUES ('bob', NULL)");
            statement.executeUpdate("INSERT INTO authme VALUES ('charlie', NULL)");
            statement.executeUpdate("INSERT INTO authme VALUES ('invalid', 'not-a-uuid')");
            statement.executeUpdate("INSERT INTO authme_pending_premium VALUES "
                + "('bob', 'f84c6a79-80a4-4f1f-8e4f-4ab779a9f768', 2000)");
            statement.executeUpdate("INSERT INTO authme_pending_premium VALUES "
                + "('alice', '7ce23939-2583-481f-9a81-d150237e9915', 2000)");
            statement.executeUpdate("INSERT INTO authme_pending_premium VALUES "
                + "('charlie', '1d77e667-9d4f-4f21-b21c-2d87c4f62192', 999)");
        }
    }

    @Test
    void shouldResolveConfirmedPendingAndCrackedStatuses() throws Exception {
        assertEquals(PremiumStatus.PREMIUM, repository.lookup("Alice", 1000));
        assertEquals(PremiumStatus.PENDING_PREMIUM, repository.lookup("BOB", 1000));
        assertEquals(PremiumStatus.CRACKED, repository.lookup("charlie", 1000));
        assertEquals(PremiumStatus.CRACKED, repository.lookup("invalid", 1000));
        assertEquals(PremiumStatus.CRACKED, repository.lookup("unknown", 1000));
    }

    @Test
    void shouldPropagateLookupFailure() throws Exception {
        JdbcPremiumStatusRepository missingTableRepository =
            new JdbcPremiumStatusRepository(dataSource, configuration("missing"));

        assertThrows(Exception.class, () -> missingTableRepository.lookup("alice", 1000));
    }

    private static PremiumDatabaseConfiguration configuration(String table) {
        return new PremiumDatabaseConfiguration(true, ProxyDatabaseType.MYSQL, "localhost", 3306,
            "authme", "authme", "secret", table, "username", "premiumUUID",
            2, 3000, false, true, false);
    }
}
