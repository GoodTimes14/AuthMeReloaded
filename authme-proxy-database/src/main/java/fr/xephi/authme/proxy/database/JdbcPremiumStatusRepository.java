package fr.xephi.authme.proxy.database;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.UUID;


public class JdbcPremiumStatusRepository {

    private static final String PENDING_TABLE_SUFFIX = "_pending_premium";

    private final DataSource dataSource;
    private final String statusQuery;
    private final int queryTimeoutSeconds;


    public JdbcPremiumStatusRepository(DataSource dataSource, PremiumDatabaseConfiguration configuration) {
        this.dataSource = dataSource;
        String accountTable = configuration.table();
        String pendingTable = accountTable + PENDING_TABLE_SUFFIX;
        String accountName = configuration.usernameColumn();
        String premiumUuid = configuration.premiumUuidColumn();
        this.statusQuery = "SELECT 2 AS authme_status, " + premiumUuid + " AS authme_uuid FROM "
            + accountTable + " WHERE " + accountName + "=? AND " + premiumUuid + " IS NOT NULL UNION ALL "
            + "SELECT 1 AS authme_status, mojang_uuid AS authme_uuid FROM " + pendingTable
            + " WHERE username=? AND expires_at>=?";
        this.queryTimeoutSeconds = Math.max(1,
            (int) Math.ceil(configuration.connectionTimeoutMillis() / 1_000.0));
    }

    public PremiumStatus lookup(String username, long now) throws SQLException {
        String normalizedName = username.toLowerCase(Locale.ROOT);
        PremiumStatus status = PremiumStatus.CRACKED;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(statusQuery)) {
            statement.setQueryTimeout(queryTimeoutSeconds);
            statement.setString(1, normalizedName);
            statement.setString(2, normalizedName);
            statement.setLong(3, now);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    PremiumStatus candidate = readStatus(resultSet);
                    if (candidate.ordinal() > status.ordinal()) {
                        status = candidate;
                    }
                }
            }
        }
        return status;
    }

    private static PremiumStatus readStatus(ResultSet resultSet) throws SQLException {
        if (!isUuid(resultSet.getString("authme_uuid"))) {
            return PremiumStatus.CRACKED;
        }
        return resultSet.getInt("authme_status") == 2
            ? PremiumStatus.PREMIUM
            : PremiumStatus.PENDING_PREMIUM;
    }

    private static boolean isUuid(String value) {
        if (value == null) {
            return false;
        }
        String candidate = value.trim();
        if (candidate.length() == 32) {
            candidate = candidate.substring(0, 8) + '-' + candidate.substring(8, 12) + '-'
                + candidate.substring(12, 16) + '-' + candidate.substring(16, 20) + '-'
                + candidate.substring(20);
        }
        try {
            UUID.fromString(candidate);
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }
}
