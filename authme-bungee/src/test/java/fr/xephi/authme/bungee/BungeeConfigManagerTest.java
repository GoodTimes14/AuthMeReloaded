package fr.xephi.authme.bungee;

import fr.xephi.authme.proxy.database.ProxyDatabaseType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BungeeConfigManagerTest {

    @TempDir
    private Path tempDirectory;

    @Test
    void shouldCreateConfigFileWithDefaults() {
        BungeeConfigManager configManager = new BungeeConfigManager(tempDirectory);

        assertTrue(Files.exists(tempDirectory.resolve("config.yml")));
        assertTrue(configManager.getConfiguration().authServers().contains("lobby"));
        assertFalse(configManager.getConfiguration().allServersAreAuthServers());
        assertTrue(configManager.getConfiguration().commandsRequireAuth());
        assertTrue(configManager.getConfiguration().chatRequiresAuth());
        assertTrue(configManager.getConfiguration().serverSwitchRequiresAuth());
        assertFalse(configManager.getConfiguration().autoLoginEnabled());
        assertFalse(configManager.getConfiguration().sharedSecret().isEmpty());
        assertFalse(configManager.getConfiguration().keepOfflineUuidCompatibility());
        assertTrue(configManager.getConfiguration().loadPremiumListFromBackend());
        assertFalse(configManager.getConfiguration().premiumDatabase().enabled());
    }

    @Test
    void shouldPreserveExistingSharedSecret() throws IOException {
        Files.writeString(tempDirectory.resolve("config.yml"), "proxySharedSecret: my-existing-secret\n");

        BungeeConfigManager configManager = new BungeeConfigManager(tempDirectory);

        assertEquals("my-existing-secret", configManager.getConfiguration().sharedSecret());
    }

    @Test
    void shouldNormalizeConfiguredSettings() throws IOException {
        Files.writeString(tempDirectory.resolve("config.yml"), """
authServers:
- Lobby
- HUB
allServersAreAuthServers: false
commands:
  whitelist:
  - login
  - /REG
chatRequiresAuth: false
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

        BungeeProxyConfiguration configuration = new BungeeConfigManager(tempDirectory).getConfiguration();

        assertTrue(configuration.authServers().contains("lobby"));
        assertTrue(configuration.authServers().contains("hub"));
        assertTrue(configuration.isWhitelistedCommand("login"));
        assertTrue(configuration.isWhitelistedCommand("/reg"));
        assertFalse(configuration.chatRequiresAuth());
        assertFalse(configuration.serverSwitchRequiresAuth());
        assertEquals("Please authenticate first.", configuration.serverSwitchKickMessage());
        assertTrue(configuration.autoLoginEnabled());
        assertTrue(configuration.sendOnLogoutEnabled());
        assertEquals("limbo", configuration.sendOnLogoutTarget());
        assertTrue(configuration.keepOfflineUuidCompatibility());
        assertFalse(configuration.loadPremiumListFromBackend());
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

        var database = new BungeeConfigManager(tempDirectory).getConfiguration().premiumDatabase();

        assertFalse(database.enabled());
    }

    @Test
    void shouldLoadDirectPremiumDatabaseSettings() throws IOException {
        Files.writeString(tempDirectory.resolve("config.yml"), """
premium:
  database:
    enabled: true
    type: POSTGRESQL
    host: database.internal
    port: 5433
    name: minecraft
    username: authme_reader
    password: secret
    table: public.authme
    usernameColumn: player_name
    premiumUuidColumn: premium_uuid
    poolSize: 3
    connectionTimeoutMillis: 2500
    useSsl: true
    verifyCertificate: false
    allowPublicKeyRetrieval: false
""");

        var database = new BungeeConfigManager(tempDirectory).getConfiguration().premiumDatabase();

        assertTrue(database.enabled());
        assertEquals(ProxyDatabaseType.POSTGRESQL, database.type());
        assertEquals("database.internal", database.host());
        assertEquals(5433, database.port());
        assertEquals("public.authme", database.table());
        assertEquals("player_name", database.usernameColumn());
        assertEquals("premium_uuid", database.premiumUuidColumn());
        assertEquals(2500L, database.connectionTimeoutMillis());
        assertFalse(database.verifyCertificate());
    }
}
