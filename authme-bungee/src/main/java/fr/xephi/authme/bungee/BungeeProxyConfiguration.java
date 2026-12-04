package fr.xephi.authme.bungee;

import ch.jalu.configme.SettingsManager;
import fr.xephi.authme.bungee.config.BungeeConfigProperties;
import fr.xephi.authme.proxy.database.PremiumDatabaseConfiguration;
import net.md_5.bungee.api.config.ServerInfo;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

final class BungeeProxyConfiguration {

    private final Set<String> authServers;
    private final boolean allServersAreAuthServers;
    private final boolean commandsRequireAuth;
    private final Set<String> commandWhitelist;
    private final boolean chatRequiresAuth;
    private final boolean serverSwitchRequiresAuth;
    private final String serverSwitchKickMessage;
    private final boolean autoLoginEnabled;
    private final boolean sendOnLogoutEnabled;
    private final String sendOnLogoutTarget;
    private final String loginServer;
    private final String sharedSecret;
    private final boolean keepOfflineUuidCompatibility;
    private final boolean loadPremiumListFromBackend;
    private final PremiumDatabaseConfiguration premiumDatabase;

    BungeeProxyConfiguration(Set<String> authServers, boolean allServersAreAuthServers,
                             boolean commandsRequireAuth, Set<String> commandWhitelist,
                             boolean chatRequiresAuth, boolean serverSwitchRequiresAuth,
                             String serverSwitchKickMessage, boolean autoLoginEnabled,
                             boolean sendOnLogoutEnabled, String sendOnLogoutTarget,
                             String loginServer, String sharedSecret,
                             boolean keepOfflineUuidCompatibility) {
        this(authServers, allServersAreAuthServers, commandsRequireAuth, commandWhitelist,
            chatRequiresAuth, serverSwitchRequiresAuth, serverSwitchKickMessage, autoLoginEnabled,
            sendOnLogoutEnabled, sendOnLogoutTarget, loginServer, sharedSecret,
            keepOfflineUuidCompatibility, true, PremiumDatabaseConfiguration.disabled());
    }

    BungeeProxyConfiguration(Set<String> authServers, boolean allServersAreAuthServers,
                             boolean commandsRequireAuth, Set<String> commandWhitelist,
                             boolean chatRequiresAuth, boolean serverSwitchRequiresAuth,
                             String serverSwitchKickMessage, boolean autoLoginEnabled,
                             boolean sendOnLogoutEnabled, String sendOnLogoutTarget,
                             String loginServer, String sharedSecret,
                             boolean keepOfflineUuidCompatibility, boolean loadPremiumListFromBackend) {
        this(authServers, allServersAreAuthServers, commandsRequireAuth, commandWhitelist,
            chatRequiresAuth, serverSwitchRequiresAuth, serverSwitchKickMessage, autoLoginEnabled,
            sendOnLogoutEnabled, sendOnLogoutTarget, loginServer, sharedSecret,
            keepOfflineUuidCompatibility, loadPremiumListFromBackend, PremiumDatabaseConfiguration.disabled());
    }

    BungeeProxyConfiguration(Set<String> authServers, boolean allServersAreAuthServers,
                             boolean commandsRequireAuth, Set<String> commandWhitelist,
                             boolean chatRequiresAuth, boolean serverSwitchRequiresAuth,
                             String serverSwitchKickMessage, boolean autoLoginEnabled,
                             boolean sendOnLogoutEnabled, String sendOnLogoutTarget,
                             String loginServer, String sharedSecret,
                             boolean keepOfflineUuidCompatibility, boolean loadPremiumListFromBackend,
                             PremiumDatabaseConfiguration premiumDatabase) {
        this.authServers = authServers;
        this.allServersAreAuthServers = allServersAreAuthServers;
        this.commandsRequireAuth = commandsRequireAuth;
        this.commandWhitelist = commandWhitelist;
        this.chatRequiresAuth = chatRequiresAuth;
        this.serverSwitchRequiresAuth = serverSwitchRequiresAuth;
        this.serverSwitchKickMessage = serverSwitchKickMessage;
        this.autoLoginEnabled = autoLoginEnabled;
        this.sendOnLogoutEnabled = sendOnLogoutEnabled;
        this.sendOnLogoutTarget = normalizeServerName(sendOnLogoutTarget);
        this.loginServer = normalizeServerName(loginServer);
        this.sharedSecret = sharedSecret;
        this.keepOfflineUuidCompatibility = keepOfflineUuidCompatibility;
        this.loadPremiumListFromBackend = loadPremiumListFromBackend;
        this.premiumDatabase = premiumDatabase;
    }

    static BungeeProxyConfiguration from(SettingsManager settingsManager) {
        return new BungeeProxyConfiguration(
            normalizeServerNames(settingsManager.getProperty(BungeeConfigProperties.AUTH_SERVERS)),
            settingsManager.getProperty(BungeeConfigProperties.ALL_SERVERS_ARE_AUTH_SERVERS),
            settingsManager.getProperty(BungeeConfigProperties.COMMANDS_REQUIRE_AUTH),
            normalizeCommandAliases(settingsManager.getProperty(BungeeConfigProperties.COMMANDS_WHITELIST)),
            settingsManager.getProperty(BungeeConfigProperties.CHAT_REQUIRES_AUTH),
            settingsManager.getProperty(BungeeConfigProperties.SERVER_SWITCH_REQUIRES_AUTH),
            settingsManager.getProperty(BungeeConfigProperties.SERVER_SWITCH_KICK_MESSAGE),
            settingsManager.getProperty(BungeeConfigProperties.AUTOLOGIN),
            settingsManager.getProperty(BungeeConfigProperties.ENABLE_SEND_ON_LOGOUT),
            settingsManager.getProperty(BungeeConfigProperties.SEND_ON_LOGOUT_TARGET),
            settingsManager.getProperty(BungeeConfigProperties.LOGIN_SERVER),
            settingsManager.getProperty(BungeeConfigProperties.PROXY_SHARED_SECRET),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_KEEP_OFFLINE_UUID_COMPATIBILITY),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_LOAD_LIST_FROM_BACKEND),
            readPremiumDatabaseConfiguration(settingsManager));
    }

    Set<String> authServers() {
        return authServers;
    }

    boolean allServersAreAuthServers() {
        return allServersAreAuthServers;
    }

    boolean commandsRequireAuth() {
        return commandsRequireAuth;
    }

    boolean chatRequiresAuth() {
        return chatRequiresAuth;
    }

    boolean serverSwitchRequiresAuth() {
        return serverSwitchRequiresAuth;
    }

    String serverSwitchKickMessage() {
        return serverSwitchKickMessage;
    }

    boolean autoLoginEnabled() {
        return autoLoginEnabled;
    }

    boolean sendOnLogoutEnabled() {
        return sendOnLogoutEnabled;
    }

    String sendOnLogoutTarget() {
        return sendOnLogoutTarget;
    }

    String loginServer() {
        return loginServer;
    }

    String sharedSecret() {
        return sharedSecret;
    }

    boolean keepOfflineUuidCompatibility() {
        return keepOfflineUuidCompatibility;
    }

    boolean loadPremiumListFromBackend() {
        return loadPremiumListFromBackend;
    }

    PremiumDatabaseConfiguration premiumDatabase() {
        return premiumDatabase;
    }

    boolean isAuthServer(ServerInfo serverInfo) {
        return allServersAreAuthServers || authServers.contains(normalizeServerName(serverInfo.getName()));
    }

    boolean isWhitelistedCommand(String command) {
        return commandWhitelist.contains(normalizeCommandAlias(command));
    }

    static String normalizeCommandAlias(String command) {
        String trimmedCommand = command.trim();
        if (trimmedCommand.isEmpty()) {
            return "";
        }
        int firstWhitespace = trimmedCommand.indexOf(' ');
        String commandAlias = firstWhitespace >= 0 ? trimmedCommand.substring(0, firstWhitespace) : trimmedCommand;
        if (!commandAlias.startsWith("/")) {
            commandAlias = "/" + commandAlias;
        }
        return commandAlias.toLowerCase(Locale.ROOT);
    }

    private static Set<String> normalizeServerNames(Collection<String> serverNames) {
        LinkedHashSet<String> normalizedServers = new LinkedHashSet<>();
        for (String serverName : serverNames) {
            String normalizedServerName = normalizeServerName(serverName);
            if (!normalizedServerName.isEmpty()) {
                normalizedServers.add(normalizedServerName);
            }
        }
        return Set.copyOf(normalizedServers);
    }

    private static Set<String> normalizeCommandAliases(Collection<String> commands) {
        LinkedHashSet<String> normalizedCommands = new LinkedHashSet<>();
        for (String command : commands) {
            String normalizedCommand = normalizeCommandAlias(command);
            if (!normalizedCommand.isEmpty()) {
                normalizedCommands.add(normalizedCommand);
            }
        }
        return Set.copyOf(normalizedCommands);
    }

    private static String normalizeServerName(String serverName) {
        return serverName.trim().toLowerCase(Locale.ROOT);
    }

    private static PremiumDatabaseConfiguration readPremiumDatabaseConfiguration(SettingsManager settingsManager) {
        if (!settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_ENABLED)) {
            // Settings of a disabled lookup are never used: do not let them prevent the plugin from loading
            return PremiumDatabaseConfiguration.disabled();
        }
        return new PremiumDatabaseConfiguration(
            true,
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_TYPE),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_HOST),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_PORT),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_NAME),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_USERNAME),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_PASSWORD),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_TABLE),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_USERNAME_COLUMN),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_PREMIUM_UUID_COLUMN),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_POOL_SIZE),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_CONNECTION_TIMEOUT),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_USE_SSL),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_VERIFY_CERTIFICATE),
            settingsManager.getProperty(BungeeConfigProperties.PREMIUM_DATABASE_ALLOW_PUBLIC_KEY_RETRIEVAL));
    }
}
