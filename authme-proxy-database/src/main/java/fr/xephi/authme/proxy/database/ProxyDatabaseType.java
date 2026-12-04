package fr.xephi.authme.proxy.database;

/**
 * SQL database implementations supported by the proxy-side premium status reader.
 */
public enum ProxyDatabaseType {

    MYSQL("mysql", "com.mysql.cj.jdbc.Driver"),

    MARIADB("mariadb", "org.mariadb.jdbc.Driver"),

    POSTGRESQL("postgresql", "org.postgresql.Driver");

    private final String jdbcScheme;
    private final String driverClassName;

    ProxyDatabaseType(String jdbcScheme, String driverClassName) {
        this.jdbcScheme = jdbcScheme;
        this.driverClassName = driverClassName;
    }

    String jdbcUrl(PremiumDatabaseConfiguration configuration) {
        return "jdbc:" + jdbcScheme + "://" + configuration.host() + ":" + configuration.port()
            + "/" + configuration.database();
    }

    String driverClassName() {
        return driverClassName;
    }
}
