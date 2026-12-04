package fr.xephi.authme.bungee;

import com.google.common.io.ByteArrayDataInput;
import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import fr.xephi.authme.bungee.events.AuthMeBungeeLoginEvent;
import fr.xephi.authme.bungee.events.AuthMeBungeeLogoutEvent;
import fr.xephi.authme.bungee.premium.BungeePremiumOnlineModeHandler;
import fr.xephi.authme.bungee.premium.PremiumVerificationManager;
import fr.xephi.authme.bungee.premium.PremiumVerificationManagers;
import fr.xephi.authme.proxy.database.PremiumDatabaseService;
import fr.xephi.authme.proxy.database.PremiumStatus;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.ChatEvent;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PreLoginEvent;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.ServerConnectEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.event.EventPriority;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.UUID;
import java.util.logging.Logger;

public final class BungeeProxyBridge implements Listener {

    static final String AUTHME_CHANNEL = "authme:main";

    private static final String LOGIN_MESSAGE = "login";
    private static final String LOGOUT_MESSAGE = "logout";
    private static final String PERFORM_LOGIN_MESSAGE = "perform.login";
    private static final String PERFORM_LOGIN_ACK_MESSAGE = "perform.login.ack";
    private static final String PROXY_STARTED_MESSAGE = "proxy.started";
    private static final String PREMIUM_SET_MESSAGE = "premium.set";
    private static final String PREMIUM_UNSET_MESSAGE = "premium.unset";
    private static final String PREMIUM_LIST_MESSAGE = "premium.list";
    private static final String PREMIUM_LIST_CHUNK_MESSAGE = "premium.list.chunk";
    private static final String PREMIUM_PENDING_SET_MESSAGE = "premium.pending.set";
    private static final String PROXY_IDENTITY = "bungee";
    private static final int MAX_RETRIES = 3;

    private final ProxyServer proxyServer;
    private final Logger logger;
    private volatile BungeeProxyConfiguration configuration;
    private final BungeeAuthenticationStore authenticationStore;
    private final Map<String, AtomicInteger> pendingAutoLogins = new ConcurrentHashMap<>();
    private final Set<String> notifiedAuthServers = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> premiumUsernames = new ConcurrentHashMap<>();
    private final AtomicLong premiumListGeneration = new AtomicLong();
    private final Map<String, PremiumListSync> premiumListSyncs = new ConcurrentHashMap<>();
    // Players with a pending premium verification (ran /premium but not yet confirmed via reconnect)
    private volatile Set<String> pendingPremiumUsernames = ConcurrentHashMap.newKeySet();
    private final BungeePremiumOnlineModeHandler premiumOnlineModeHandler;
    private final PremiumVerificationManager premiumVerificationManager;
    private final Plugin plugin;
    private final PremiumDatabaseService premiumDatabase;
    private final Map<String, PremiumStatus> resolvedPremiumStatuses = new ConcurrentHashMap<>();
    private final Map<String, PremiumStatus> databasePreLoginHandoffs = new ConcurrentHashMap<>();
    private final Map<String, Long> activeEarlyDatabaseLookups = new ConcurrentHashMap<>();
    private final AtomicLong earlyDatabaseLookupIds = new AtomicLong();
    private final AtomicLong premiumDatabaseGeneration = new AtomicLong();
    private final ScheduledExecutorService retryScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "authme-bungee-retry");
        t.setDaemon(true);
        return t;
    });
    private final Path cacheFile;

    BungeeProxyBridge(ProxyServer proxyServer, Logger logger, BungeeProxyConfiguration configuration,
                      BungeeAuthenticationStore authenticationStore, Path dataDirectory) {
        this(proxyServer, logger, configuration, authenticationStore, dataDirectory, null,
            new PremiumDatabaseService(configuration.premiumDatabase(), "authme-bungee-database"));
    }

    BungeeProxyBridge(ProxyServer proxyServer, Logger logger, BungeeProxyConfiguration configuration,
                      BungeeAuthenticationStore authenticationStore, Path dataDirectory, Plugin plugin) {
        this(proxyServer, logger, configuration, authenticationStore, dataDirectory, plugin,
            new PremiumDatabaseService(configuration.premiumDatabase(), "authme-bungee-database"));
    }

    BungeeProxyBridge(ProxyServer proxyServer, Logger logger, BungeeProxyConfiguration configuration,
                      BungeeAuthenticationStore authenticationStore, Path dataDirectory,
                      Plugin plugin, PremiumDatabaseService premiumDatabase) {
        this.proxyServer = proxyServer;
        this.logger = logger;
        this.configuration = configuration;
        this.authenticationStore = authenticationStore;
        this.plugin = plugin;
        this.premiumDatabase = premiumDatabase;
        this.premiumOnlineModeHandler = new BungeePremiumOnlineModeHandler(this::requiresPremiumVerification);
        this.premiumVerificationManager =
            PremiumVerificationManagers.create(proxyServer, logger,
                this::requiresPremiumVerification, this::isPendingPremiumVerification,
                this::clearPendingPremiumVerification,
                () -> this.configuration.keepOfflineUuidCompatibility(),
                () -> this.configuration.premiumDatabase().enabled(),
                this::resolvePremiumStatusBeforePreLogin);
        this.cacheFile = dataDirectory != null ? dataDirectory.resolve("premium_names.cache") : null;
        if (cacheFile != null) {
            loadPremiumNamesCache();
        }
    }

    private void loadPremiumNamesCache() {
        int initialSize = premiumUsernames.size();
        try (BufferedReader reader = Files.newBufferedReader(cacheFile, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String name = line.trim();
                if (!name.isEmpty()) {
                    premiumUsernames.put(normalizeName(name), premiumListGeneration.get());
                }
            }
            logger.info("Loaded " + (premiumUsernames.size() - initialSize) + " premium username(s) from cache");
        } catch (NoSuchFileException ignored) {
            // No cache yet — first startup
        } catch (IOException e) {
            logger.warning("Failed to load premium names cache: " + e.getMessage());
        }
    }

    private void savePremiumNamesAsync() {
        if (cacheFile == null) {
            return;
        }
        Set<String> snapshot = new HashSet<>(premiumUsernames.keySet());
        retryScheduler.execute(() -> {
            Path tmp = cacheFile.resolveSibling(cacheFile.getFileName() + ".tmp");
            try (BufferedWriter writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                for (String name : snapshot) {
                    writer.write(name);
                    writer.newLine();
                }
                Files.move(tmp, cacheFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                logger.warning("Failed to save premium names cache: " + e.getMessage());
            }
        });
    }

    void reload(BungeeProxyConfiguration configuration) {
        boolean startBackendListLoading = (!this.configuration.loadPremiumListFromBackend()
            || this.configuration.premiumDatabase().enabled())
            && configuration.loadPremiumListFromBackend()
            && !configuration.premiumDatabase().enabled();
        premiumDatabaseGeneration.incrementAndGet();
        // Keep the statuses of connected players: they only describe their already completed login
        resolvedPremiumStatuses.keySet().removeIf(name -> proxyServer.getPlayer(name) == null);
        databasePreLoginHandoffs.clear();
        activeEarlyDatabaseLookups.clear();
        premiumDatabase.reload(configuration.premiumDatabase());
        this.configuration = configuration;
        premiumDatabaseGeneration.incrementAndGet();
        premiumVerificationManager.refreshRegistration();
        if (startBackendListLoading) {
            notifiedAuthServers.clear();
            broadcastProxyStartedHandshake();
        }
        logger.info("Configuration reloaded");
    }

    void logConfigurationDetails() {
        if (configuration.allServersAreAuthServers()) {
            logger.info("All registered backend servers are treated as auth servers");
        } else if (configuration.authServers().isEmpty()) {
            logger.warning("No auth servers are configured; autoLogin will only work after authServers is populated"
                + " or allServersAreAuthServers is enabled");
        } else {
            logger.info("Current auth servers:");
            configuration.authServers().forEach(serverName -> logger.info("> " + serverName));
        }

        if (!configuration.autoLoginEnabled()) {
            logger.info("autoLogin is disabled");
        }

        logger.info("premium.keepOfflineUuidCompatibility is "
            + (configuration.keepOfflineUuidCompatibility() ? "enabled" : "disabled"));
        logger.info("premium.loadListFromBackend is "
            + (configuration.loadPremiumListFromBackend() ? "enabled" : "disabled"));
        logger.info("premium.database.enabled is "
            + (configuration.premiumDatabase().enabled() ? "enabled" : "disabled"));

        if (configuration.sendOnLogoutEnabled() && configuration.sendOnLogoutTarget().isEmpty()) {
            logger.warning("sendOnLogout is enabled but unloggedUserServer is empty; logout redirects will be skipped");
        }
    }

    void registerChannels() {
        proxyServer.registerChannel(AUTHME_CHANNEL);
        logger.info("Registered AuthMe BungeeCord bridge channel");
        broadcastProxyStartedHandshake();
        premiumVerificationManager.register();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(PreLoginEvent event) {
        if (!configuration.premiumDatabase().enabled()) {
            if (!configuration.keepOfflineUuidCompatibility()) {
                // PlayerHandshakeEvent runs before LOGIN_START, so the connection name is still null there.
                // PreLoginEvent runs after LOGIN_START and before Bungee chooses the encryption path.
                premiumOnlineModeHandler.enableOnlineModeIfRequired(event.getConnection());
            }
            return;
        }
        if (event.isCancelled()) {
            // Another plugin already denied this connection: do not query the database or replace its reason
            return;
        }

        String username = event.getConnection().getName();
        if (username == null) {
            denyLoginForDatabaseFailure(event, "<unknown>",
                new IllegalStateException("Player name is unavailable during pre-login"));
            return;
        }
        String normalizedName = normalizeName(username);
        PremiumStatus earlyStatus = databasePreLoginHandoffs.remove(normalizedName);
        if (earlyStatus != null) {
            activeEarlyDatabaseLookups.remove(normalizedName);
            resolvedPremiumStatuses.put(normalizedName, earlyStatus);
            return;
        }
        resolvedPremiumStatuses.remove(normalizedName);
        if (plugin == null) {
            denyLoginForDatabaseFailure(event, normalizedName,
                new IllegalStateException("Bungee plugin owner is unavailable"));
            return;
        }

        long generation = premiumDatabaseGeneration.get();
        event.registerIntent(plugin);
        try {
            premiumDatabase.lookup(normalizedName).whenComplete((status, error) -> {
                try {
                    if (generation != premiumDatabaseGeneration.get()
                            || !configuration.premiumDatabase().enabled()) {
                        denyLoginForDatabaseFailure(event, normalizedName,
                            new IllegalStateException("Premium database configuration changed during login"));
                    } else if (error != null) {
                        denyLoginForDatabaseFailure(event, normalizedName, error);
                    } else {
                        resolvedPremiumStatuses.put(normalizedName, status);
                        if (!configuration.keepOfflineUuidCompatibility()) {
                            premiumOnlineModeHandler.enableOnlineModeIfRequired(
                                event.getConnection(), normalizedName);
                        }
                    }
                } catch (RuntimeException e) {
                    denyLoginForDatabaseFailure(event, normalizedName, e);
                } finally {
                    event.completeIntent(plugin);
                }
            });
        } catch (RuntimeException e) {
            denyLoginForDatabaseFailure(event, normalizedName, e);
            event.completeIntent(plugin);
        }
    }

    CompletableFuture<PremiumStatus> resolvePremiumStatusBeforePreLogin(String normalizedName) {
        long generation = premiumDatabaseGeneration.get();
        long lookupId = earlyDatabaseLookupIds.incrementAndGet();
        activeEarlyDatabaseLookups.put(normalizedName, lookupId);
        databasePreLoginHandoffs.remove(normalizedName);
        resolvedPremiumStatuses.remove(normalizedName);
        CompletableFuture<PremiumStatus> lookup;
        try {
            lookup = premiumDatabase.lookup(normalizedName);
        } catch (RuntimeException e) {
            activeEarlyDatabaseLookups.remove(normalizedName, lookupId);
            return CompletableFuture.failedFuture(e);
        }
        CompletableFuture<PremiumStatus> resolution = lookup.thenApply(status -> {
            if (status == null) {
                throw new IllegalStateException("Premium database returned no status");
            }
            if (generation != premiumDatabaseGeneration.get()
                    || !configuration.premiumDatabase().enabled()
                    || !configuration.keepOfflineUuidCompatibility()
                    || !Long.valueOf(lookupId).equals(activeEarlyDatabaseLookups.get(normalizedName))) {
                throw new IllegalStateException("Premium database configuration changed during login");
            }
            resolvedPremiumStatuses.put(normalizedName, status);
            databasePreLoginHandoffs.put(normalizedName, status);
            return status;
        });
        return resolution.whenComplete((status, error) -> {
            if (error != null) {
                activeEarlyDatabaseLookups.remove(normalizedName, lookupId);
            }
        });
    }

    private boolean requiresPremiumVerification(String normalizedName) {
        if (configuration.premiumDatabase().enabled()) {
            PremiumStatus status = resolvedPremiumStatuses.get(normalizedName);
            return status == null || status.requiresOnlineVerification();
        }
        return premiumUsernames.containsKey(normalizedName) || pendingPremiumUsernames.contains(normalizedName);
    }

    private boolean isPremiumForLoginEvent(String normalizedName) {
        if (configuration.premiumDatabase().enabled()) {
            // An unknown status is treated as premium for the handshake (fail closed), but must not be
            // reported as premium to listeners of the login event
            PremiumStatus status = resolvedPremiumStatuses.get(normalizedName);
            return status != null && status.requiresOnlineVerification();
        }
        return requiresPremiumVerification(normalizedName);
    }

    private boolean isPendingPremiumVerification(String normalizedName) {
        if (configuration.premiumDatabase().enabled()) {
            return resolvedPremiumStatuses.get(normalizedName) == PremiumStatus.PENDING_PREMIUM;
        }
        return pendingPremiumUsernames.contains(normalizedName);
    }

    private void clearPendingPremiumVerification(String normalizedName) {
        if (configuration.premiumDatabase().enabled()) {
            resolvedPremiumStatuses.remove(normalizedName);
            premiumVerificationManager.clearVerifiedPremium(normalizedName);
            logger.warning("Cleared the resolved pending premium status for '" + normalizedName
                + "' after a failed proxy-side premium handshake; the database will be queried again on reconnect");
            return;
        }
        if (pendingPremiumUsernames.remove(normalizedName)) {
            premiumVerificationManager.clearVerifiedPremium(normalizedName);
            logger.warning("Cleared pending premium verification for '" + normalizedName
                + "' after a failed proxy-side premium handshake");
        }
    }

    void broadcastProxyStartedHandshake() {
        if (configuration.premiumDatabase().enabled()) {
            logger.info("Direct premium database lookup is enabled; backend premium list sync is not needed");
            return;
        }
        if (!configuration.loadPremiumListFromBackend()) {
            logger.info("Backend premium list loading is disabled; using premium_names.cache only");
            return;
        }
        byte[] payload = createProxyStartedMessage();
        int notified = 0;
        int deferred = 0;
        for (ServerInfo server : proxyServer.getServers().values()) {
            if (!configuration.isAuthServer(server)) {
                continue;
            }
            String serverName = server.getName();
            if (!server.getPlayers().isEmpty()) {
                server.sendData(AUTHME_CHANNEL, payload, false);
                notifiedAuthServers.add(serverName);
                notified++;
                logger.info("Sent proxy.started handshake to auth server '" + serverName + "'");
            } else {
                deferred++;
                logger.info("Deferred proxy.started handshake for '" + serverName + "' (no connected players yet);"
                    + " will retry on first player connection");
            }
        }
        if (notified > 0 || deferred > 0) {
            logger.info("Proxy startup handshake: " + notified + " auth server(s) notified, "
                + deferred + " deferred until first connection");
        }
    }

    private byte[] createProxyStartedMessage() {
        ByteArrayDataOutput output = ByteStreams.newDataOutput();
        output.writeUTF(PROXY_STARTED_MESSAGE);
        output.writeUTF(PROXY_IDENTITY);
        return output.toByteArray();
    }

    @EventHandler
    public void onPluginMessage(PluginMessageEvent event) {
        if (event.isCancelled() || !AUTHME_CHANNEL.equals(event.getTag())) {
            return;
        }
        if (!(event.getSender() instanceof Server server)) {
            event.setCancelled(true);
            return;
        }
        event.setCancelled(true);

        ParsedPluginMessage parsedMessage = parsePluginMessage(event.getData());
        if (parsedMessage.typeId() == null || parsedMessage.playerName() == null) {
            return;
        }

        String playerName = normalizeName(parsedMessage.playerName());

        if (configuration.premiumDatabase().enabled() && isPremiumStateMessage(parsedMessage.typeId())) {
            logger.fine(() -> "Ignored '" + parsedMessage.typeId()
                + "' because direct premium database lookup is authoritative");
            return;
        }

        if (LOGIN_MESSAGE.equals(parsedMessage.typeId())) {
            if (configuration.isAuthServer(server.getInfo())) {
                logger.info("Player " + parsedMessage.playerName() + " authenticated on auth server '"
                    + server.getInfo().getName() + "'");

                ProxiedPlayer player = proxyServer.getPlayer(playerName);
                if (player != null) {
                    boolean premium = isPremiumForLoginEvent(playerName);
                    proxyServer.getPluginManager().callEvent(new AuthMeBungeeLoginEvent(player, premium));
                }

                authenticationStore.markAuthenticated(parsedMessage.playerName());

                sendAutoLoginIfAlreadySwitched(parsedMessage.playerName(), server.getInfo());
                redirectToLoginServer(parsedMessage.playerName());
            } else if (pendingAutoLogins.containsKey(parsedMessage.playerName())) {
                // Implicit ACK: login from non-auth server confirms perform.login was processed
                logger.info("Auto-login confirmed for " + parsedMessage.playerName()
                    + " via login from server '" + server.getInfo().getName() + "'");
                cancelPendingLogin(parsedMessage.playerName());
            }
        } else if (LOGOUT_MESSAGE.equals(parsedMessage.typeId())) {
            authenticationStore.markLoggedOut(parsedMessage.playerName());
            ProxiedPlayer player = proxyServer.getPlayer(playerName);
            if (player != null) {
                proxyServer.getPluginManager().callEvent(new AuthMeBungeeLogoutEvent(player));
            }

            redirectLoggedOutPlayer(parsedMessage.playerName());
        } else if (PERFORM_LOGIN_ACK_MESSAGE.equals(parsedMessage.typeId())) {
            logger.info("Auto-login ACK received for " + parsedMessage.playerName()
                + " from server '" + server.getInfo().getName() + "'");
            cancelPendingLogin(parsedMessage.playerName());
        } else if (PREMIUM_SET_MESSAGE.equals(parsedMessage.typeId())) {
            premiumUsernames.put(parsedMessage.playerName(), premiumListGeneration.get());
            pendingPremiumUsernames.remove(parsedMessage.playerName());
            logger.fine(() -> "Premium enabled for '" + parsedMessage.playerName() + "' (proxy cache updated)");
            savePremiumNamesAsync();
        } else if (PREMIUM_UNSET_MESSAGE.equals(parsedMessage.typeId())) {
            premiumUsernames.remove(parsedMessage.playerName());
            pendingPremiumUsernames.remove(parsedMessage.playerName());
            premiumVerificationManager.clearVerifiedPremium(parsedMessage.playerName());
            logger.fine(() -> "Premium disabled for '" + parsedMessage.playerName() + "' (proxy cache updated)");
            savePremiumNamesAsync();
        } else if (PREMIUM_PENDING_SET_MESSAGE.equals(parsedMessage.typeId())) {
            pendingPremiumUsernames.add(parsedMessage.playerName());
            premiumVerificationManager.clearVerifiedPremium(parsedMessage.playerName());
            logger.fine(() -> "Pending premium verification started for '" + parsedMessage.playerName() + "'");
        } else if (PREMIUM_LIST_MESSAGE.equals(parsedMessage.typeId())) {
            handlePremiumList(parsedMessage.playerName());
        } else if (PREMIUM_LIST_CHUNK_MESSAGE.equals(parsedMessage.typeId())) {
            handlePremiumListChunk(server, parsedMessage.playerName());
        }
    }

    private synchronized void handlePremiumList(String csv) {
        if (!configuration.loadPremiumListFromBackend()) {
            logger.fine("Ignored premium list from backend because premium.loadListFromBackend is disabled");
            return;
        }
        long generation = premiumListGeneration.incrementAndGet();
        premiumListSyncs.clear();
        mergePremiumNames(csv, generation);
        removeNamesMissingFromGeneration(generation);
        logger.info("Premium list merged from backend: " + premiumUsernames.size() + " premium player(s) cached");
        savePremiumNamesAsync();
    }

    private synchronized void handlePremiumListChunk(Server server, String payload) {
        if (!configuration.loadPremiumListFromBackend()) {
            logger.fine("Ignored premium list chunk from backend because premium.loadListFromBackend is disabled");
            return;
        }
        String[] parts = payload.split(":", 3);
        if (parts.length < 3) {
            logger.warning("Malformed premium.list.chunk payload: " + payload);
            return;
        }
        int sequence;
        try {
            sequence = Integer.parseInt(parts[0]);
        } catch (NumberFormatException e) {
            logger.warning("Malformed premium.list.chunk sequence: " + parts[0]);
            return;
        }
        String sourceServer = server.getInfo().getName();
        PremiumListSync sync = premiumListSyncs.get(sourceServer);
        if (sequence == 0) {
            sync = new PremiumListSync(premiumListGeneration.incrementAndGet(), 0);
            premiumListSyncs.put(sourceServer, sync);
        }
        if (sync == null || sequence != sync.nextSequence()) {
            premiumListSyncs.remove(sourceServer);
            logger.warning("Ignored out-of-order premium.list.chunk sequence " + sequence
                + " from backend '" + sourceServer + "'");
            return;
        }
        if (sync.generation() != premiumListGeneration.get()) {
            premiumListSyncs.remove(sourceServer);
            return;
        }
        mergePremiumNames(parts[2], sync.generation());
        if ("1".equals(parts[1])) {
            premiumListSyncs.remove(sourceServer);
            removeNamesMissingFromGeneration(sync.generation());
            logger.info("Premium list chunks merged from backend: " + premiumUsernames.size()
                + " premium player(s) cached");
            savePremiumNamesAsync();
        } else {
            premiumListSyncs.put(sourceServer,
                new PremiumListSync(sync.generation(), sync.nextSequence() + 1));
        }
    }

    @EventHandler
    public void onServerSwitch(ServerSwitchEvent event) {
        ProxiedPlayer player = event.getPlayer();
        Server currentServer = player.getServer();
        if (currentServer != null) {
            sendProxyStartedHandshakeIfPending(currentServer.getInfo());
        }

        if (!configuration.autoLoginEnabled()) {
            return;
        }

        if (currentServer == null) {
            return;
        }

        boolean connectingToAuthServer = configuration.isAuthServer(currentServer.getInfo());
        boolean leavingAuthServer = event.getFrom() != null && configuration.isAuthServer(event.getFrom());
        if (!connectingToAuthServer && !leavingAuthServer) {
            return;
        }

        String normalizedName = normalizeName(player.getName());
        UUID verifiedPremiumUuid = premiumVerificationManager.getVerifiedPremiumUuid(normalizedName);
        boolean isPremiumJoin = connectingToAuthServer && verifiedPremiumUuid != null;
        if (!authenticationStore.isAuthenticated(player) && !isPremiumJoin) {
            return;
        }
        if (isPremiumJoin) {
            logger.fine("PacketEvents-verified premium player " + normalizedName
                + " joining auth server — sending perform.login immediately");
        }
        String serverName = currentServer.getInfo().getName();
        logger.info("Sending auto-login request to server '" + serverName + "' for player " + normalizedName);
        currentServer.getInfo().sendData(
            AUTHME_CHANNEL, createPerformLoginMessage(normalizedName, verifiedPremiumUuid), false);
        initiatePendingLogin(normalizedName);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(ChatEvent event) {
        if (event.isCancelled() || !event.isCommand() || !configuration.commandsRequireAuth()) {
            return;
        }
        if (!(event.getSender() instanceof ProxiedPlayer player)) {
            return;
        }
        if (authenticationStore.isAuthenticated(player) || player.getServer() == null
            || !configuration.isAuthServer(player.getServer().getInfo())) {
            return;
        }
        if (configuration.isWhitelistedCommand(event.getMessage())) {
            return;
        }

        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerChat(ChatEvent event) {
        if (event.isCancelled() || event.isCommand() || !configuration.chatRequiresAuth()) {
            return;
        }
        if (!(event.getSender() instanceof ProxiedPlayer player)) {
            return;
        }
        if (authenticationStore.isAuthenticated(player) || player.getServer() == null
            || !configuration.isAuthServer(player.getServer().getInfo())) {
            return;
        }

        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerConnectingToServer(ServerConnectEvent event) {
        if (event.isCancelled() || !configuration.serverSwitchRequiresAuth()) {
            return;
        }

        ProxiedPlayer player = event.getPlayer();
        if (authenticationStore.isAuthenticated(player) || configuration.isAuthServer(event.getTarget())) {
            return;
        }

        event.setCancelled(true);
        TextComponent reasonMessage = new TextComponent(configuration.serverSwitchKickMessage());
        reasonMessage.setColor(ChatColor.RED);
        if (player.getServer() == null) {
            player.disconnect(reasonMessage);
        } else {
            player.sendMessage(reasonMessage);
        }
    }

    @EventHandler
    public void onPlayerDisconnect(PlayerDisconnectEvent event) {
        String normalizedName = normalizeName(event.getPlayer().getName());
        if (pendingAutoLogins.containsKey(normalizedName)) {
            logger.fine("Cancelling pending auto-login for " + normalizedName + " (player disconnected)");
        }
        cancelPendingLogin(normalizedName);
        authenticationStore.clear(event.getPlayer());
        premiumVerificationManager.clearVerifiedPremium(normalizedName);
        resolvedPremiumStatuses.remove(normalizedName);
        databasePreLoginHandoffs.remove(normalizedName);
        activeEarlyDatabaseLookups.remove(normalizedName);
    }

    void shutdown() {
        proxyServer.unregisterChannel(AUTHME_CHANNEL);
        premiumVerificationManager.shutdown();
        premiumDatabase.close();
        retryScheduler.shutdownNow();
    }

    private void sendAutoLoginIfAlreadySwitched(String normalizedName, ServerInfo authServer) {
        if (!configuration.autoLoginEnabled()) {
            return;
        }
        ProxiedPlayer player = proxyServer.getPlayer(normalizedName);
        if (player == null) {
            return;
        }
        Server currentConn = player.getServer();
        if (currentConn == null) {
            return;
        }
        if (currentConn.getInfo().equals(authServer)) {
            // Still on auth server — normal flow, ServerSwitchEvent will handle it on switch
            return;
        }

        String currentServerName = currentConn.getInfo().getName();
        logger.info("Player " + normalizedName + " already on server '" + currentServerName
            + "' when login message arrived — sending auto-login immediately");
        UUID verifiedPremiumUuid = premiumVerificationManager.getVerifiedPremiumUuid(normalizedName);
        currentConn.getInfo().sendData(
            AUTHME_CHANNEL, createPerformLoginMessage(normalizedName, verifiedPremiumUuid), false);
        initiatePendingLogin(normalizedName);
    }

    private void sendProxyStartedHandshakeIfPending(ServerInfo server) {
        if (configuration.premiumDatabase().enabled()
                || !configuration.loadPremiumListFromBackend()
                || !configuration.isAuthServer(server)) {
            return;
        }
        String serverName = server.getName();
        if (!notifiedAuthServers.add(serverName)) {
            return;
        }
        if (!server.getPlayers().isEmpty()) {
            server.sendData(AUTHME_CHANNEL, createProxyStartedMessage(), false);
            logger.info("Sent deferred proxy.started handshake to auth server '" + serverName + "'");
        } else {
            notifiedAuthServers.remove(serverName);
            logger.info("Failed to send deferred proxy.started handshake to '" + serverName + "'; scheduling retry");
            retryScheduler.schedule(() -> sendProxyStartedHandshakeIfPending(server), 1, TimeUnit.SECONDS);
        }
    }

    private void initiatePendingLogin(String normalizedName) {
        pendingAutoLogins.put(normalizedName, new AtomicInteger(0));
        scheduleRetry(normalizedName);
    }

    private void cancelPendingLogin(String normalizedName) {
        pendingAutoLogins.remove(normalizedName);
    }

    private void scheduleRetry(String normalizedName) {
        retryScheduler.schedule(() -> {
            AtomicInteger attempts = pendingAutoLogins.get(normalizedName);
            if (attempts == null) {
                return;
            }
            int current = attempts.getAndIncrement();
            if (current >= MAX_RETRIES) {
                pendingAutoLogins.remove(normalizedName);
                logger.warning("No auto-login ACK received for " + normalizedName
                    + " after " + MAX_RETRIES + " retries; giving up");
                return;
            }
            ProxiedPlayer player = proxyServer.getPlayer(normalizedName);
            if (player == null) {
                pendingAutoLogins.remove(normalizedName);
                logger.fine("Auto-login retry cancelled for " + normalizedName + " (player no longer online)");
                return;
            }
            Server server = player.getServer();
            if (server == null) {
                pendingAutoLogins.remove(normalizedName);
                logger.fine("Auto-login retry cancelled for " + normalizedName + " (player has no active server)");
                return;
            }

            String serverName = server.getInfo().getName();
            logger.fine("Retrying auto-login for " + normalizedName + " on server '" + serverName
                + "' (attempt " + (current + 1) + "/" + MAX_RETRIES + ")");
            UUID verifiedPremiumUuid = premiumVerificationManager.getVerifiedPremiumUuid(normalizedName);
            server.getInfo().sendData(
                AUTHME_CHANNEL, createPerformLoginMessage(normalizedName, verifiedPremiumUuid), false);
            scheduleRetry(normalizedName);
        }, 1, TimeUnit.SECONDS);
    }

    private ParsedPluginMessage parsePluginMessage(byte[] data) {
        ByteArrayDataInput input = ByteStreams.newDataInput(data);

        try {
            String typeId = input.readUTF();
            if (!LOGIN_MESSAGE.equals(typeId) && !LOGOUT_MESSAGE.equals(typeId)
                    && !PERFORM_LOGIN_ACK_MESSAGE.equals(typeId)
                    && !PREMIUM_SET_MESSAGE.equals(typeId)
                    && !PREMIUM_UNSET_MESSAGE.equals(typeId)
                    && !PREMIUM_LIST_MESSAGE.equals(typeId)
                    && !PREMIUM_LIST_CHUNK_MESSAGE.equals(typeId)
                    && !PREMIUM_PENDING_SET_MESSAGE.equals(typeId)) {
                return ParsedPluginMessage.ignored();
            }
            String argument = input.readUTF();
            return new ParsedPluginMessage(typeId,
                (PREMIUM_LIST_MESSAGE.equals(typeId) || PREMIUM_LIST_CHUNK_MESSAGE.equals(typeId))
                    ? argument : normalizeName(argument));
        } catch (IllegalStateException e) {
            logger.warning("Received malformed AuthMe plugin message on the authme:main channel");
            return ParsedPluginMessage.ignored();
        }
    }

    private void redirectToLoginServer(String normalizedPlayerName) {
        if (configuration.loginServer().isEmpty()) {
            return;
        }
        ProxiedPlayer player = proxyServer.getPlayer(normalizedPlayerName);
        if (player == null) {
            logger.fine("Cannot redirect " + normalizedPlayerName + " to loginServer: player no longer on proxy");
            return;
        }
        ServerInfo targetServer = proxyServer.getServerInfo(configuration.loginServer());
        if (targetServer == null) {
            logger.warning("loginServer '" + configuration.loginServer()
                + "' is not registered on the proxy; cannot redirect " + normalizedPlayerName);
            return;
        }
        logger.info("Redirecting " + normalizedPlayerName + " to login server '"
            + configuration.loginServer() + "' after authentication");
        player.connect(targetServer);
    }

    private void redirectLoggedOutPlayer(String normalizedPlayerName) {
        if (!configuration.sendOnLogoutEnabled()) {
            return;
        }
        if (configuration.sendOnLogoutTarget().isEmpty()) {
            logger.warning("Received logout for " + normalizedPlayerName
                + " but sendOnLogout has no configured target server");
            return;
        }

        ProxiedPlayer player = proxyServer.getPlayer(normalizedPlayerName);
        if (player == null) {
            return;
        }

        ServerInfo targetServer = proxyServer.getServerInfo(configuration.sendOnLogoutTarget());
        if (targetServer == null) {
            logger.warning("Received logout for " + normalizedPlayerName + " but target server '"
                + configuration.sendOnLogoutTarget() + "' is not registered on the proxy");
            return;
        }

        player.connect(targetServer);
    }

    private byte[] createPerformLoginMessage(String normalizedName, UUID verifiedPremiumUuid) {
        long timestamp = System.currentTimeMillis();
        String hmac = ProxyMessageSecurity.computeHmac(
            configuration.sharedSecret(), normalizedName, timestamp, verifiedPremiumUuid);
        ByteArrayDataOutput output = ByteStreams.newDataOutput();
        output.writeUTF(PERFORM_LOGIN_MESSAGE);
        output.writeUTF(normalizedName);
        output.writeLong(timestamp);
        output.writeUTF(verifiedPremiumUuid == null ? "" : verifiedPremiumUuid.toString());
        output.writeUTF(hmac);
        return output.toByteArray();
    }

    private void mergePremiumNames(String csv, long generation) {
        if (csv.isEmpty()) {
            return;
        }
        for (String name : csv.split(",")) {
            String normalizedName = normalizeName(name.trim());
            if (!normalizedName.isEmpty()) {
                premiumUsernames.put(normalizedName, generation);
            }
        }
    }

    private void removeNamesMissingFromGeneration(long generation) {
        premiumUsernames.entrySet().removeIf(entry -> entry.getValue() < generation);
    }

    private void denyLoginForDatabaseFailure(PreLoginEvent event, String normalizedName, Throwable error) {
        resolvedPremiumStatuses.remove(normalizedName);
        databasePreLoginHandoffs.remove(normalizedName);
        activeEarlyDatabaseLookups.remove(normalizedName);
        TextComponent reason = new TextComponent("Premium status verification is temporarily unavailable.");
        reason.setColor(ChatColor.RED);
        event.setReason(reason);
        event.setCancelled(true);
        logger.warning("Denied login for '" + normalizedName + "' because its premium status could not be queried: "
            + rootCauseMessage(error));
    }

    private static boolean isPremiumStateMessage(String typeId) {
        return PREMIUM_SET_MESSAGE.equals(typeId)
            || PREMIUM_UNSET_MESSAGE.equals(typeId)
            || PREMIUM_PENDING_SET_MESSAGE.equals(typeId)
            || PREMIUM_LIST_MESSAGE.equals(typeId)
            || PREMIUM_LIST_CHUNK_MESSAGE.equals(typeId);
    }

    private static String rootCauseMessage(Throwable throwable) {
        Throwable root = throwable;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
    }

    private static String normalizeName(String playerName) {
        return playerName.toLowerCase(Locale.ROOT);
    }

    private record ParsedPluginMessage(String typeId, String playerName) {

        private static ParsedPluginMessage ignored() {
            return new ParsedPluginMessage(null, null);
        }
    }

    private record PremiumListSync(long generation, int nextSequence) {
    }
}
