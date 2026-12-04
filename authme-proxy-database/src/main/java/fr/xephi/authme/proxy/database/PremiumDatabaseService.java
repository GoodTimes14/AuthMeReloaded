package fr.xephi.authme.proxy.database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.SQLException;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reloadable, read-only premium database service shared by the proxy plugins.
 */
public class PremiumDatabaseService implements AutoCloseable {

    private static final AtomicInteger POOL_IDS = new AtomicInteger();

    private final String threadName;
    private volatile State state;

    public PremiumDatabaseService(PremiumDatabaseConfiguration configuration, String threadName) {
        this.threadName = Objects.requireNonNull(threadName, "threadName");
        reload(configuration);
    }

    public boolean isEnabled() {
        State current = state;
        return current != null && current.configuration().enabled();
    }

    public PremiumDatabaseConfiguration configuration() {
        State current = state;
        return current == null ? PremiumDatabaseConfiguration.disabled() : current.configuration();
    }

    public CompletableFuture<PremiumStatus> lookup(String username) {
        State current = requireEnabledState();
        CompletableFuture<PremiumStatus> lookup;
        try {
            lookup = CompletableFuture.supplyAsync(() -> {
                try {
                    return current.repository().lookup(username, System.currentTimeMillis());
                } catch (SQLException e) {
                    throw new CompletionException("Could not query premium status for '" + username + "'", e);
                }
            }, current.queryExecutor());
        } catch (RejectedExecutionException e) {
            return CompletableFuture.failedFuture(
                new IllegalStateException("The proxy premium database lookup queue is full", e));
        }
        return lookup.orTimeout(current.configuration().connectionTimeoutMillis(), TimeUnit.MILLISECONDS);
    }

    public synchronized void reload(PremiumDatabaseConfiguration configuration) {
        Objects.requireNonNull(configuration, "configuration");
        State current = state;
        State replacement = configuration.enabled()
            ? createState(configuration, threadName)
            : new State(configuration, null, null, null);
        state = replacement;
        closeState(current);
    }

    @Override
    public synchronized void close() {
        State current = state;
        state = null;
        closeState(current);
    }

    private State requireEnabledState() {
        State current = state;
        if (current == null || !current.configuration().enabled() || current.repository() == null) {
            throw new IllegalStateException("Proxy premium database access is disabled");
        }
        return current;
    }

    private static State createState(PremiumDatabaseConfiguration configuration, String threadName) {
        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName("AuthMeProxyPremium-" + POOL_IDS.incrementAndGet());
        hikari.setDriverClassName(configuration.type().driverClassName());
        hikari.setJdbcUrl(configuration.type().jdbcUrl(configuration));
        hikari.setUsername(configuration.username());
        hikari.setPassword(configuration.password());
        hikari.setMaximumPoolSize(configuration.poolSize());
        hikari.setMinimumIdle(0);
        hikari.setConnectionTimeout(configuration.connectionTimeoutMillis());
        hikari.setValidationTimeout(Math.min(5_000L, configuration.connectionTimeoutMillis()));
        hikari.setInitializationFailTimeout(-1L);
        hikari.setReadOnly(true);

        int timeoutMillis = (int) Math.min(Integer.MAX_VALUE, configuration.connectionTimeoutMillis());
        int timeoutSeconds = Math.max(1, (int) Math.ceil(timeoutMillis / 1_000.0));
        if (configuration.type() == ProxyDatabaseType.MYSQL) {
            hikari.addDataSourceProperty("sslMode", !configuration.useSsl()
                ? "DISABLED"
                : (configuration.verifyCertificate() ? "VERIFY_CA" : "REQUIRED"));
            hikari.addDataSourceProperty("allowPublicKeyRetrieval",
                Boolean.toString(configuration.allowPublicKeyRetrieval()));
            hikari.addDataSourceProperty("useUnicode", "true");
            hikari.addDataSourceProperty("characterEncoding", "utf8");
            hikari.addDataSourceProperty("connectTimeout", Integer.toString(timeoutMillis));
            hikari.addDataSourceProperty("socketTimeout", Integer.toString(timeoutMillis));
        } else if (configuration.type() == ProxyDatabaseType.MARIADB) {
            hikari.addDataSourceProperty("sslMode", !configuration.useSsl()
                ? "disable"
                : (configuration.verifyCertificate() ? "verify-ca" : "trust"));
            hikari.addDataSourceProperty("allowPublicKeyRetrieval",
                Boolean.toString(configuration.allowPublicKeyRetrieval()));
            hikari.addDataSourceProperty("connectTimeout", Integer.toString(timeoutMillis));
            hikari.addDataSourceProperty("socketTimeout", Integer.toString(timeoutMillis));
        } else if (configuration.type() == ProxyDatabaseType.POSTGRESQL) {
            hikari.addDataSourceProperty("sslmode", !configuration.useSsl()
                ? "disable"
                : (configuration.verifyCertificate() ? "verify-full" : "require"));
            hikari.addDataSourceProperty("connectTimeout", Integer.toString(timeoutSeconds));
            hikari.addDataSourceProperty("socketTimeout", Integer.toString(timeoutSeconds));
        }

        HikariDataSource dataSource = new HikariDataSource(hikari);
        JdbcPremiumStatusRepository repository = new JdbcPremiumStatusRepository(dataSource, configuration);
        return new State(configuration, dataSource, repository, createExecutor(configuration.poolSize(), threadName));
    }

    private static ExecutorService createExecutor(int poolSize, String threadName) {
        AtomicInteger threadIds = new AtomicInteger();
        ThreadFactory threadFactory = runnable -> {
            Thread thread = new Thread(runnable, threadName + '-' + threadIds.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
        int queueCapacity = Math.max(32, poolSize * 16);
        return new ThreadPoolExecutor(poolSize, poolSize, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(queueCapacity), threadFactory, new ThreadPoolExecutor.AbortPolicy());
    }

    private static void closeState(State state) {
        if (state == null) {
            return;
        }
        if (state.queryExecutor() != null) {
            state.queryExecutor().shutdownNow();
        }
        if (state.dataSource() != null) {
            state.dataSource().close();
        }
    }

    private record State(PremiumDatabaseConfiguration configuration,
                         HikariDataSource dataSource,
                         JdbcPremiumStatusRepository repository,
                         ExecutorService queryExecutor) {
    }
}
