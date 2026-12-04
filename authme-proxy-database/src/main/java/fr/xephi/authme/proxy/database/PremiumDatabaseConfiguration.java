package fr.xephi.authme.proxy.database;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Connection and schema settings required for read-only proxy premium status lookups.
 *
 * @param enabled whether direct proxy lookups are authoritative
 * @param type database driver type
 * @param host database host
 * @param port database port
 * @param database database name
 * @param username read-only account name
 * @param password read-only account password
 * @param table AuthMe account table, optionally schema-qualified
 * @param usernameColumn account username column
 * @param premiumUuidColumn account premium UUID column
 * @param poolSize maximum connection and query concurrency
 * @param connectionTimeoutMillis total per-login lookup timeout
 * @param useSsl whether transport encryption is required
 * @param verifyCertificate whether the server certificate is verified
 * @param allowPublicKeyRetrieval whether MySQL-compatible RSA key retrieval is allowed
 */
public record PremiumDatabaseConfiguration(
        boolean enabled,
        ProxyDatabaseType type,
        String host,
        int port,
        String database,
        String username,
        String password,
        String table,
        String usernameColumn,
        String premiumUuidColumn,
        int poolSize,
        long connectionTimeoutMillis,
        boolean useSsl,
        boolean verifyCertificate,
        boolean allowPublicKeyRetrieval) {

    private static final Pattern TABLE_IDENTIFIER =
        Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*");
    private static final Pattern COLUMN_IDENTIFIER = Pattern.compile("[A-Za-z0-9_]+");

    public PremiumDatabaseConfiguration {
        Objects.requireNonNull(type, "type");
        host = requireNonBlank(host, "host");
        database = requireNonBlank(database, "database");
        username = Objects.requireNonNull(username, "username");
        password = Objects.requireNonNull(password, "password");
        table = requireIdentifier(table, TABLE_IDENTIFIER, "table");
        usernameColumn = requireIdentifier(usernameColumn, COLUMN_IDENTIFIER, "usernameColumn");
        premiumUuidColumn = requireIdentifier(premiumUuidColumn, COLUMN_IDENTIFIER, "premiumUuidColumn");
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("port must be between 1 and 65535");
        }
        if (poolSize < 1 || poolSize > 32) {
            throw new IllegalArgumentException("poolSize must be between 1 and 32");
        }
        if (connectionTimeoutMillis < 250L || connectionTimeoutMillis > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                "connectionTimeoutMillis must be between 250 and " + Integer.MAX_VALUE);
        }
    }

    public static PremiumDatabaseConfiguration disabled() {
        return new PremiumDatabaseConfiguration(false, ProxyDatabaseType.MYSQL, "127.0.0.1", 3306,
            "authme", "authme", "", "authme", "username", "premiumUUID",
            2, 3_000L, true, true, false);
    }

    @Override
    public String toString() {
        return "PremiumDatabaseConfiguration[enabled=" + enabled + ", type=" + type + ", host=" + host
            + ", port=" + port + ", database=" + database + ", username=" + username
            + ", password=<redacted>, table=" + table + ", usernameColumn=" + usernameColumn
            + ", premiumUuidColumn=" + premiumUuidColumn + ", poolSize=" + poolSize
            + ", connectionTimeoutMillis=" + connectionTimeoutMillis + ", useSsl=" + useSsl
            + ", verifyCertificate=" + verifyCertificate
            + ", allowPublicKeyRetrieval=" + allowPublicKeyRetrieval + ']';
    }

    private static String requireNonBlank(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    private static String requireIdentifier(String value, Pattern pattern, String field) {
        requireNonBlank(value, field);
        if (!pattern.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " contains unsupported SQL identifier characters: " + value);
        }
        return value;
    }
}
