package fr.xephi.authme.datasource;

import fr.xephi.authme.util.UuidUtils;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * SQL operations for pending premium enrollments.
 *
 * <p>The operations live here so all SQL data sources use the same table layout and the same
 * compare-and-delete semantics when consuming an enrollment.</p>
 */
final class PendingPremiumTable {

    private static final String TABLE_SUFFIX = "_pending_premium";
    private static final String NAME_COLUMN = "username";
    private static final String UUID_COLUMN = "mojang_uuid";
    private static final String EXPIRES_COLUMN = "expires_at";

    private PendingPremiumTable() {
    }

    static void create(Statement statement, String accountTable) throws SQLException {
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + tableName(accountTable) + " ("
            + NAME_COLUMN + " VARCHAR(255) NOT NULL PRIMARY KEY, "
            + UUID_COLUMN + " VARCHAR(36) NOT NULL, "
            + EXPIRES_COLUMN + " BIGINT NOT NULL"
            + ");");
    }

    static boolean save(Connection connection, String accountTable, String name, UUID mojangUuid,
                        long expiresAt) throws SQLException {
        String normalizedName = normalize(name);
        if (update(connection, accountTable, normalizedName, mojangUuid, expiresAt) > 0
                || matches(connection, accountTable, normalizedName, mojangUuid, expiresAt)) {
            return true;
        }

        String sql = "INSERT INTO " + tableName(accountTable) + " ("
            + NAME_COLUMN + ", " + UUID_COLUMN + ", " + EXPIRES_COLUMN + ") VALUES (?, ?, ?);";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, normalizedName);
            statement.setString(2, mojangUuid.toString());
            statement.setLong(3, expiresAt);
            return statement.executeUpdate() > 0;
        } catch (SQLException insertException) {
            // Another backend may have inserted the same player between the initial lookup and INSERT.
            if (update(connection, accountTable, normalizedName, mojangUuid, expiresAt) > 0
                    || matches(connection, accountTable, normalizedName, mojangUuid, expiresAt)) {
                return true;
            }
            throw insertException;
        }
    }

    static UUID get(Connection connection, String accountTable, String name, long now) throws SQLException {
        PendingRow row = find(connection, accountTable, normalize(name));
        if (row == null) {
            return null;
        }

        UUID mojangUuid = UuidUtils.parseUuidSafely(row.mojangUuid());
        if (now > row.expiresAt() || mojangUuid == null) {
            deleteIfUnchanged(connection, accountTable, row);
            return null;
        }
        return mojangUuid;
    }

    static UUID remove(Connection connection, String accountTable, String name, long now) throws SQLException {
        PendingRow row = find(connection, accountTable, normalize(name));
        if (row == null || !deleteIfUnchanged(connection, accountTable, row)) {
            return null;
        }

        UUID mojangUuid = UuidUtils.parseUuidSafely(row.mojangUuid());
        return now > row.expiresAt() ? null : mojangUuid;
    }

    static Collection<String> removeExpired(Connection connection, String accountTable, long now)
            throws SQLException {
        String sql = "SELECT " + NAME_COLUMN + ", " + UUID_COLUMN + ", " + EXPIRES_COLUMN
            + " FROM " + tableName(accountTable) + " WHERE " + EXPIRES_COLUMN + " < ?;";
        List<PendingRow> expiredRows = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, now);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    expiredRows.add(readRow(resultSet));
                }
            }
        }

        List<String> removedNames = new ArrayList<>();
        for (PendingRow row : expiredRows) {
            if (deleteIfUnchanged(connection, accountTable, row)) {
                removedNames.add(row.name());
            }
        }
        return removedNames;
    }

    private static int update(Connection connection, String accountTable, String name, UUID mojangUuid,
                              long expiresAt) throws SQLException {
        String sql = "UPDATE " + tableName(accountTable) + " SET " + UUID_COLUMN + "=?, "
            + EXPIRES_COLUMN + "=? WHERE " + NAME_COLUMN + "=?;";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, mojangUuid.toString());
            statement.setLong(2, expiresAt);
            statement.setString(3, name);
            return statement.executeUpdate();
        }
    }

    private static boolean matches(Connection connection, String accountTable, String name, UUID mojangUuid,
                                   long expiresAt) throws SQLException {
        String sql = "SELECT 1 FROM " + tableName(accountTable) + " WHERE " + NAME_COLUMN + "=? AND "
            + UUID_COLUMN + "=? AND " + EXPIRES_COLUMN + "=?;";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            statement.setString(2, mojangUuid.toString());
            statement.setLong(3, expiresAt);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    private static PendingRow find(Connection connection, String accountTable, String name) throws SQLException {
        String sql = "SELECT " + NAME_COLUMN + ", " + UUID_COLUMN + ", " + EXPIRES_COLUMN
            + " FROM " + tableName(accountTable) + " WHERE " + NAME_COLUMN + "=?;";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? readRow(resultSet) : null;
            }
        }
    }

    private static PendingRow readRow(ResultSet resultSet) throws SQLException {
        return new PendingRow(resultSet.getString(NAME_COLUMN), resultSet.getString(UUID_COLUMN),
            resultSet.getLong(EXPIRES_COLUMN));
    }

    private static boolean deleteIfUnchanged(Connection connection, String accountTable, PendingRow row)
            throws SQLException {
        String sql = "DELETE FROM " + tableName(accountTable) + " WHERE " + NAME_COLUMN + "=? AND "
            + UUID_COLUMN + "=? AND " + EXPIRES_COLUMN + "=?;";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, row.name());
            statement.setString(2, row.mojangUuid());
            statement.setLong(3, row.expiresAt());
            return statement.executeUpdate() > 0;
        }
    }

    private static String tableName(String accountTable) {
        return accountTable + TABLE_SUFFIX;
    }

    private static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private record PendingRow(String name, String mojangUuid, long expiresAt) {
    }
}
