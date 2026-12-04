package fr.xephi.authme.velocity;

import fr.xephi.authme.proxy.database.ProxyDatabaseType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VelocityConfigManagerTest {

    @TempDir
    private Path tempDirectory;

    @Test
    void shouldCreateConfigFileWithDefaults() {
        VelocityConfigManager configManager = new VelocityConfigManager(tempDirectory);

        assertTrue(Files.exists(tempDirectory.resolve("config.yml")));
        assertTrue(configManager.getConfiguration().authServers().contains("lobby"));
        assertFalse(configManager.getConfiguration().allServersAreAuthServers());
        assertTrue(configManager.getConfiguration().serverSwitchRequiresAuth());
        assertEquals("Authentication required.", configManager.getConfiguration().serverSwitchKickMessage());
        assertFalse(configManager.getConfiguration().autoLoginEnabled());
        assertTrue(configManager.getConfiguration().commandsRequireAuth());
        assertTrue(configManager.getConfiguration().isWhitelistedCommand("login"));
        assertTrue(configManager.getConfiguration().isWhitelistedCommand("/login"));
        assertTrue(configManager.getConfiguration().chatRequiresAuth());
        assertFalse(configManager.getConfiguration().sharedSecret().isEmpty());
        assertFalse(configManager.getConfiguration().keepOfflineUuidCompatibility());
        assertTrue(configManager.getConfiguration().loadPremiumListFromBackend());
        assertFalse(configManager.getConfiguration().premiumDatabase().enabled());
    }

    @Test
    void shouldPreserveExistingSharedSecret() throws IOException {
        Files.writeString(tempDirectory.resolve("config.yml"), "proxySharedSecret: my-existing-secret\n");

        VelocityConfigManager configManager = new VelocityConfigManager(tempDirectory);

        assertEquals("my-existing-secret", configManager.getConfiguration().sharedSecret());
    }

    @Test
    void shouldNormalizeConfiguredServersAndLogoutTarget() throws IOException {
        Files.writeString(tempDirectory.resolve("config.yml"), """
authServers:
- Lobby
- HUB
allServersAreAuthServers: false
serverSwitch:
  requiresAuth: false
  kickMessage: Please authenticate first.
autoLogin: true
sendOnLogout: true
unloggedUserServer: LiMbO
premium:
  keepOfflineUuidCompatibility: true
  loadListFromBackend: false
""");

        VelocityProxyConfiguration configuration = new VelocityConfigManager(tempDirectory).getConfiguration();

        assertTrue(configuration.authServers().contains("lobby"));
        assertTrue(configuration.authServers().contains("hub"));
        assertFalse(configuration.serverSwitchRequiresAuth());
        assertEquals("Please authenticate first.", configuration.serverSwitchKickMessage());
        assertTrue(configuration.autoLoginEnabled());
        assertTrue(configuration.sendOnLogoutEnabled());
        assertEquals("limbo", configuration.sendOnLogoutTarget());
        assertTrue(configuration.keepOfflineUuidCompatibility());
        assertFalse(configuration.loadPremiumListFromBackend());
    }

    @Test
    void shouldNormalizeCommandWhitelist() throws IOException {
        Files.writeString(tempDirectory.resolve("config.yml"), """
            commands:
              requireAuth: true
              whitelist:
              - login
              - /REG
            chatRequiresAuth: true
            """);

        VelocityProxyConfiguration configuration = new VelocityConfigManager(tempDirectory).getConfiguration();

        assertTrue(configuration.commandsRequireAuth());
        assertTrue(configuration.isWhitelistedCommand("login"));
        assertTrue(configuration.isWhitelistedCommand("/login"));
        assertTrue(configuration.isWhitelistedCommand("/REG"));
        assertTrue(configuration.isWhitelistedCommand("reg"));
        assertFalse(configuration.isWhitelistedCommand("spawn"));
        assertTrue(configuration.chatRequiresAuth());
    }

    @Test
    void shouldIgnoreInvalidDirectPremiumDatabaseSettingsWhileDisabled() throws IOException {
        Files.writeString(tempDirectory.resolve("config.yml"), """
premium:
  database:
    enabled: false
    port: 0
    table: auth-me
    poolSize: 0
""");

        var database = new VelocityConfigManager(tempDirectory).getConfiguration().premiumDatabase();

        assertFalse(database.enabled());
    }

    @Test
    void shouldLoadDirectPremiumDatabaseSettings() throws IOException {
        Files.writeString(tempDirectory.resolve("config.yml"), """
premium:
  database:
    enabled: true
    type: MARIADB
    host: database.internal
    port: 3307
    name: minecraft
    username: authme_reader
    password: secret
    table: authme_accounts
    usernameColumn: player_name
    premiumUuidColumn: premium_uuid
    poolSize: 3
    connectionTimeoutMillis: 2500
    useSsl: false
    verifyCertificate: false
    allowPublicKeyRetrieval: true
""");

        var database = new VelocityConfigManager(tempDirectory).getConfiguration().premiumDatabase();

        assertTrue(database.enabled());
        assertEquals(ProxyDatabaseType.MARIADB, database.type());
        assertEquals("database.internal", database.host());
        assertEquals(3307, database.port());
        assertEquals("authme_accounts", database.table());
        assertEquals("player_name", database.usernameColumn());
        assertEquals("premium_uuid", database.premiumUuidColumn());
        assertEquals(2500L, database.connectionTimeoutMillis());
        assertFalse(database.useSsl());
        assertTrue(database.allowPublicKeyRetrieval());
    }
}
