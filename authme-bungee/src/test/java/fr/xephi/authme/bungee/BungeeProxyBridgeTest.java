package fr.xephi.authme.bungee;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import fr.xephi.authme.bungee.events.AuthMeBungeeLoginEvent;
import fr.xephi.authme.bungee.events.AuthMeBungeeLogoutEvent;
import fr.xephi.authme.proxy.database.PremiumDatabaseConfiguration;
import fr.xephi.authme.proxy.database.PremiumDatabaseService;
import fr.xephi.authme.proxy.database.PremiumStatus;
import fr.xephi.authme.proxy.database.ProxyDatabaseType;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.PendingConnection;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.ChatEvent;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.PreLoginEvent;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.ServerConnectEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.api.plugin.PluginManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
class BungeeProxyBridgeTest {

    @TempDir
    private Path tempDirectory;

    @Mock
    private ProxyServer proxyServer;

    @Mock
    private Logger logger;

    @Mock
    private PluginMessageEvent pluginMessageEvent;

    @Mock
    private Server sourceServer;

    @Mock
    private ProxiedPlayer player;

    @Mock
    private Server currentServer;

    @Mock
    private ServerInfo authServerInfo;

    @Mock
    private ServerInfo nonAuthServerInfo;

    @Mock
    private ServerSwitchEvent serverSwitchEvent;

    @Mock
    private PlayerDisconnectEvent playerDisconnectEvent;

    @Mock
    private ChatEvent commandEvent;

    @Mock
    private ChatEvent chatEvent;

    @Mock
    private ServerConnectEvent serverConnectEvent;

    @Mock
    private PreLoginEvent preLoginEvent;

    @Mock
    private PendingConnection pendingConnection;

    @Mock
    private PluginManager pluginManager;

    @Mock
    private Plugin plugin;

    @Mock
    private PremiumDatabaseService premiumDatabase;

    @Mock
    private Plugin packetEventsPlugin;

    @Captor
    private ArgumentCaptor<byte[]> payloadCaptor;

    @BeforeEach
    void registerPacketEventsOnTheProxy() {
        given(proxyServer.getPluginManager()).willReturn(pluginManager);
        given(pluginManager.getPlugin("packetevents")).willReturn(packetEventsPlugin);
    }

    @Test
    void shouldTrackAuthenticatedPlayerAndForwardPerformLoginOnServerSwitch() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(serverSwitchEvent.getPlayer()).willReturn(player);
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onServerSwitch(serverSwitchEvent);

        verify(authServerInfo).sendData(eq(BungeeProxyBridge.AUTHME_CHANNEL), payloadCaptor.capture(), eq(false));
        assertPerformLoginPayload(payloadCaptor.getValue(), "alice", "test-secret");
        verify(pluginMessageEvent).setCancelled(true);
    }

    @Test
    void shouldNotForwardBackendPremiumListToClient() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("premium.list.chunk", "0:1:notch,jeb_"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);

        verify(pluginMessageEvent).setCancelled(true);
    }

    @Test
    void shouldIgnoreUnrelatedPluginMessages() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("unknown-type", "hub"));
        given(serverSwitchEvent.getPlayer()).willReturn(player);
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(serverSwitchEvent.getFrom()).willReturn(authServerInfo);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onServerSwitch(serverSwitchEvent);

        verify(authServerInfo, never()).sendData(any(String.class), any(byte[].class), eq(false));
    }

    @Test
    void shouldDropSessionWhenPlayerDisconnects() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(playerDisconnectEvent.getPlayer()).willReturn(player);
        given(serverSwitchEvent.getPlayer()).willReturn(player);
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPlayerDisconnect(playerDisconnectEvent);
        bridge.onServerSwitch(serverSwitchEvent);

        verify(authServerInfo, never()).sendData(any(String.class), any(byte[].class), eq(false));
    }

    @Test
    void shouldRedirectPlayerOnLogoutWhenConfigured() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("logout", "Alice"));
        given(proxyServer.getPlayer("alice")).willReturn(player);
        given(proxyServer.getServerInfo("limbo")).willReturn(nonAuthServerInfo);

        stubEventsAllowed();
        BungeeProxyBridge bridge = new BungeeProxyBridge(
            proxyServer, logger, new BungeeProxyConfiguration(
                Set.of("lobby"), false, true, Set.of("/login"), true, true,
                "Authentication required.", true, true, "limbo", "", "", false),
            new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);

        verify(player).connect(nonAuthServerInfo);
    }

    @Test
    void shouldCancelClientPluginMessageToPreventForwarding() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(player);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);

        verify(pluginMessageEvent).setCancelled(true);
    }

    @Test
    void shouldCancelPendingLoginOnExplicitAck() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(serverSwitchEvent.getPlayer()).willReturn(player);
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);
        given(serverSwitchEvent.getFrom()).willReturn(null);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onServerSwitch(serverSwitchEvent);

        // Backend sends explicit ACK
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("perform.login.ack", "Alice"));
        bridge.onPluginMessage(pluginMessageEvent);

        // getPlayer called twice: once by login event lookup, once by sendAutoLoginIfAlreadySwitched — not by any retry
        verify(proxyServer, org.mockito.Mockito.times(2)).getPlayer("alice");
    }

    @Test
    void shouldCancelPendingLoginOnImplicitAckFromNonAuthServer() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(authServerInfo.getName()).willReturn("lobby");
        given(nonAuthServerInfo.getName()).willReturn("survival");
        given(serverSwitchEvent.getPlayer()).willReturn(player);
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);

        // Mark authenticated via auth server login
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onServerSwitch(serverSwitchEvent);

        // Backend confirms auto-login with login from non-auth server
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(nonAuthServerInfo);
        bridge.onPluginMessage(pluginMessageEvent);

        // getPlayer called twice: once by login event lookup, once by sendAutoLoginIfAlreadySwitched — not by retries
        verify(proxyServer, org.mockito.Mockito.times(2)).getPlayer("alice");
    }

    @Test
    void shouldNotMarkPlayerAuthenticatedIfLoginComesFromNonAuthServer() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(nonAuthServerInfo);
        given(nonAuthServerInfo.getName()).willReturn("survival");
        given(serverSwitchEvent.getPlayer()).willReturn(player);
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onServerSwitch(serverSwitchEvent);

        verify(authServerInfo, never()).sendData(any(String.class), any(byte[].class), eq(false));
    }

    @Test
    void shouldBlockNonWhitelistedCommandForUnauthenticatedPlayer() {
        given(commandEvent.isCancelled()).willReturn(false);
        given(commandEvent.isCommand()).willReturn(true);
        given(commandEvent.getSender()).willReturn(player);
        given(commandEvent.getMessage()).willReturn("/spawn");
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onCommand(commandEvent);

        verify(commandEvent).setCancelled(true);
    }

    @Test
    void shouldAllowWhitelistedCommandForUnauthenticatedPlayer() {
        given(commandEvent.isCancelled()).willReturn(false);
        given(commandEvent.isCommand()).willReturn(true);
        given(commandEvent.getSender()).willReturn(player);
        given(commandEvent.getMessage()).willReturn("/login secret");
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onCommand(commandEvent);

        verify(commandEvent, never()).setCancelled(true);
    }

    @Test
    void shouldBlockChatForUnauthenticatedPlayer() {
        given(chatEvent.isCancelled()).willReturn(false);
        given(chatEvent.isCommand()).willReturn(false);
        given(chatEvent.getSender()).willReturn(player);
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPlayerChat(chatEvent);

        verify(chatEvent).setCancelled(true);
    }

    @Test
    void shouldDenySwitchToNonAuthServerForUnauthenticatedPlayer() {
        given(serverConnectEvent.isCancelled()).willReturn(false);
        given(serverConnectEvent.getPlayer()).willReturn(player);
        given(serverConnectEvent.getTarget()).willReturn(nonAuthServerInfo);
        given(nonAuthServerInfo.getName()).willReturn("survival");
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPlayerConnectingToServer(serverConnectEvent);

        verify(serverConnectEvent).setCancelled(true);
        verify(player).sendMessage(any(net.md_5.bungee.api.chat.TextComponent.class));
    }

    @Test
    void shouldDisconnectPlayerOnInitialJoinToNonAuthServerWhenSwitchRequiresAuth() {
        given(serverConnectEvent.isCancelled()).willReturn(false);
        given(serverConnectEvent.getPlayer()).willReturn(player);
        given(serverConnectEvent.getTarget()).willReturn(nonAuthServerInfo);
        given(nonAuthServerInfo.getName()).willReturn("survival");
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(null);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPlayerConnectingToServer(serverConnectEvent);

        verify(serverConnectEvent).setCancelled(true);
        verify(player).disconnect(any(net.md_5.bungee.api.chat.TextComponent.class));
    }

    @Test
    void shouldNotForwardPerformLoginToNonAuthServers() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(serverSwitchEvent.getPlayer()).willReturn(player);
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(nonAuthServerInfo);
        given(nonAuthServerInfo.getName()).willReturn("survival");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onServerSwitch(serverSwitchEvent);

        verify(nonAuthServerInfo, never()).sendData(any(String.class), any(byte[].class), eq(false));
    }

    @Test
    void shouldForwardPerformLoginWhenLeavingAuthServer() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(serverSwitchEvent.getPlayer()).willReturn(player);
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(nonAuthServerInfo);
        given(nonAuthServerInfo.getName()).willReturn("survival");
        given(serverSwitchEvent.getFrom()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onServerSwitch(serverSwitchEvent);

        verify(nonAuthServerInfo).sendData(eq(BungeeProxyBridge.AUTHME_CHANNEL), payloadCaptor.capture(), eq(false));
        assertPerformLoginPayload(payloadCaptor.getValue(), "alice", "test-secret");
    }

    @Test
    void shouldSendProxyStartedHandshakeToAuthServerOnStartup() {
        given(proxyServer.getServers()).willReturn(Map.of("lobby", authServerInfo));
        given(authServerInfo.getName()).willReturn("lobby");
        given(authServerInfo.getPlayers()).willReturn(List.of(player));

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.broadcastProxyStartedHandshake();

        verify(authServerInfo).sendData(eq(BungeeProxyBridge.AUTHME_CHANNEL), payloadCaptor.capture(), eq(false));
        com.google.common.io.ByteArrayDataInput in = ByteStreams.newDataInput(payloadCaptor.getValue());
        assertEquals("proxy.started", in.readUTF());
        assertEquals("bungee", in.readUTF());
    }

    @Test
    void shouldNotRequestPremiumListFromBackendWhenLoadingIsDisabled() {
        BungeeProxyBridge bridge = new BungeeProxyBridge(
            proxyServer, logger, createConfiguration(false), new BungeeAuthenticationStore(), null);
        bridge.broadcastProxyStartedHandshake();

        verify(authServerInfo, never()).sendData(any(String.class), any(byte[].class), eq(false));
    }

    @Test
    void shouldDeferProxyStartedHandshakeWhenNoPlayersOnAuthServer() {
        given(proxyServer.getServers()).willReturn(Map.of("lobby", authServerInfo));
        given(authServerInfo.getName()).willReturn("lobby");
        given(authServerInfo.getPlayers()).willReturn(List.of());
        given(serverSwitchEvent.getPlayer()).willReturn(player);
        given(player.getName()).willReturn("Alice");
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.broadcastProxyStartedHandshake();

        // No handshake sent yet (no players at startup)
        verify(authServerInfo, never()).sendData(any(String.class), any(byte[].class), eq(false));

        // First player connection to that auth server triggers the deferred handshake
        given(authServerInfo.getPlayers()).willReturn(List.of(player));
        bridge.onServerSwitch(serverSwitchEvent);

        verify(authServerInfo).sendData(eq(BungeeProxyBridge.AUTHME_CHANNEL), payloadCaptor.capture(), eq(false));
        com.google.common.io.ByteArrayDataInput in = ByteStreams.newDataInput(payloadCaptor.getValue());
        assertEquals("proxy.started", in.readUTF());
        assertEquals("bungee", in.readUTF());
    }

    @Test
    void shouldSendAutoLoginImmediatelyWhenPlayerAlreadySwitchedBeforeLoginMessage() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        // Player is already on a non-auth server when the login message arrives
        given(proxyServer.getPlayer("alice")).willReturn(player);
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(nonAuthServerInfo);
        given(nonAuthServerInfo.getName()).willReturn("survival");

        stubEventsAllowed();
        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);

        verify(nonAuthServerInfo).sendData(eq(BungeeProxyBridge.AUTHME_CHANNEL), payloadCaptor.capture(), eq(false));
        assertPerformLoginPayload(payloadCaptor.getValue(), "alice", "test-secret");
    }

    @Test
    void shouldForceOnlineModeForPremiumHandshakeWhenOfflineCompatibilityDisabled() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("premium.set", "Alice"));
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(pendingConnection.isOnlineMode()).willReturn(false);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPreLogin(preLoginEvent);

        verify(pendingConnection).setOnlineMode(true);
    }

    @Test
    void shouldForceOnlineModeForPendingPremiumEnrollmentAtPreLogin() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("premium.pending.set", "Alice"));
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(pendingConnection.isOnlineMode()).willReturn(false);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPreLogin(preLoginEvent);

        verify(pendingConnection).setOnlineMode(true);
    }

    @Test
    void shouldHoldPreLoginUntilDirectPremiumDatabaseLookupCompletes() {
        CompletableFuture<PremiumStatus> lookup = new CompletableFuture<>();
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(pendingConnection.isOnlineMode()).willReturn(false);
        given(premiumDatabase.lookup("alice")).willReturn(lookup);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createDatabaseConfiguration(),
            new BungeeAuthenticationStore(), null, plugin, premiumDatabase);
        bridge.onPreLogin(preLoginEvent);

        verify(preLoginEvent).registerIntent(plugin);
        verify(preLoginEvent, never()).completeIntent(plugin);
        verify(pendingConnection, never()).setOnlineMode(true);

        lookup.complete(PremiumStatus.PREMIUM);

        verify(pendingConnection).setOnlineMode(true);
        verify(preLoginEvent).completeIntent(plugin);
    }

    @Test
    void shouldReuseEarlyDirectLookupAtPreLoginForOfflineUuidCompatibility() {
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(premiumDatabase.lookup("alice"))
            .willReturn(CompletableFuture.completedFuture(PremiumStatus.CRACKED));

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger,
            createDatabaseConfiguration(true), new BungeeAuthenticationStore(), null, plugin, premiumDatabase);
        assertEquals(PremiumStatus.CRACKED, bridge.resolvePremiumStatusBeforePreLogin("alice").join());
        bridge.onPreLogin(preLoginEvent);

        verify(premiumDatabase).lookup("alice");
        verify(preLoginEvent, never()).registerIntent(plugin);
        verify(pendingConnection, never()).setOnlineMode(true);
    }

    @Test
    void shouldQueryDirectDatabaseAgainForEveryBungeeLogin() {
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(premiumDatabase.lookup("alice"))
            .willReturn(CompletableFuture.completedFuture(PremiumStatus.CRACKED));

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createDatabaseConfiguration(),
            new BungeeAuthenticationStore(), null, plugin, premiumDatabase);
        bridge.onPreLogin(preLoginEvent);
        bridge.onPreLogin(preLoginEvent);

        verify(premiumDatabase, times(2)).lookup("alice");
        verify(preLoginEvent, times(2)).registerIntent(plugin);
        verify(preLoginEvent, times(2)).completeIntent(plugin);
        verify(pendingConnection, never()).setOnlineMode(true);
    }

    @Test
    void shouldDenyBungeeLoginWhenDirectDatabaseLookupFails() {
        CompletableFuture<PremiumStatus> lookup = new CompletableFuture<>();
        lookup.completeExceptionally(new IllegalStateException("database unavailable"));
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(premiumDatabase.lookup("alice")).willReturn(lookup);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createDatabaseConfiguration(),
            new BungeeAuthenticationStore(), null, plugin, premiumDatabase);
        bridge.onPreLogin(preLoginEvent);

        verify(preLoginEvent).setCancelled(true);
        verify(preLoginEvent).setReason(any(TextComponent.class));
        verify(preLoginEvent).completeIntent(plugin);
        verify(pendingConnection, never()).setOnlineMode(true);
    }

    @Test
    void shouldReleaseAndDenyBungeeLoginWhenDirectDatabaseLookupCannotStart() {
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(premiumDatabase.lookup("alice")).willThrow(new IllegalStateException("database reloading"));

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createDatabaseConfiguration(),
            new BungeeAuthenticationStore(), null, plugin, premiumDatabase);
        bridge.onPreLogin(preLoginEvent);

        verify(preLoginEvent).registerIntent(plugin);
        verify(preLoginEvent).setCancelled(true);
        verify(preLoginEvent).completeIntent(plugin);
        verify(pendingConnection, never()).setOnlineMode(true);
    }

    @Test
    void shouldNotQueryDirectDatabaseWhenBungeePreLoginIsAlreadyCancelled() {
        given(preLoginEvent.isCancelled()).willReturn(true);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createDatabaseConfiguration(),
            new BungeeAuthenticationStore(), null, plugin, premiumDatabase);
        bridge.onPreLogin(preLoginEvent);

        verify(premiumDatabase, never()).lookup(any());
        verify(preLoginEvent, never()).registerIntent(plugin);
        verify(preLoginEvent, never()).setReason(any(TextComponent.class));
    }

    @Test
    void shouldKeepDirectDatabaseStatusOfConnectedPlayerForLoginEventAcrossReload() {
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(premiumDatabase.lookup("alice"))
            .willReturn(CompletableFuture.completedFuture(PremiumStatus.PREMIUM));
        givenLoginMessageFromAuthServer();

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createDatabaseConfiguration(),
            new BungeeAuthenticationStore(), null, plugin, premiumDatabase);
        bridge.onPreLogin(preLoginEvent);
        bridge.reload(createDatabaseConfiguration());
        bridge.onPluginMessage(pluginMessageEvent);

        ArgumentCaptor<AuthMeBungeeLoginEvent> eventCaptor = ArgumentCaptor.forClass(AuthMeBungeeLoginEvent.class);
        verify(pluginManager).callEvent(eventCaptor.capture());
        assertTrue(eventCaptor.getValue().isPremium());
    }

    @Test
    void shouldNotReportUnresolvedDirectDatabaseStatusAsPremiumInLoginEvent() {
        givenLoginMessageFromAuthServer();

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createDatabaseConfiguration(),
            new BungeeAuthenticationStore(), null, plugin, premiumDatabase);
        bridge.onPluginMessage(pluginMessageEvent);

        ArgumentCaptor<AuthMeBungeeLoginEvent> eventCaptor = ArgumentCaptor.forClass(AuthMeBungeeLoginEvent.class);
        verify(pluginManager).callEvent(eventCaptor.capture());
        assertFalse(eventCaptor.getValue().isPremium());
    }

    @Test
    void shouldForceOnlineModeForPremiumHandshakeAfterChunkedPremiumListResync() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createChunkPayload(0, true, "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(pendingConnection.isOnlineMode()).willReturn(false);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPreLogin(preLoginEvent);

        verify(pendingConnection).setOnlineMode(true);
    }

    @Test
    void shouldDeduplicateChunksAndPreserveNamesLoadedFromCache() throws IOException {
        Files.writeString(tempDirectory.resolve("premium_names.cache"), "Alice\n");
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createChunkPayload(0, false, "Bob,bob,BOB"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice", "Bob");
        given(pendingConnection.isOnlineMode()).willReturn(false);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(),
            new BungeeAuthenticationStore(), tempDirectory);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPreLogin(preLoginEvent);
        bridge.onPreLogin(preLoginEvent);

        verify(pendingConnection, times(2)).setOnlineMode(true);
    }

    @Test
    void shouldRemoveCachedNamesMissingFromCompletedChunkSync() throws IOException {
        Files.writeString(tempDirectory.resolve("premium_names.cache"), "Alice\nBob\n");
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createChunkPayload(0, true, "Bob,Charlie"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice", "Bob", "Charlie");
        given(pendingConnection.isOnlineMode()).willReturn(false);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(),
            new BungeeAuthenticationStore(), tempDirectory);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPreLogin(preLoginEvent);
        bridge.onPreLogin(preLoginEvent);
        bridge.onPreLogin(preLoginEvent);

        verify(pendingConnection, times(2)).setOnlineMode(true);
    }

    @Test
    void shouldIgnorePremiumChunksWhenBackendLoadingIsDisabled() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createChunkPayload(0, true, "Alice"));
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(false),
            new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPreLogin(preLoginEvent);

        verify(pendingConnection, never()).setOnlineMode(true);
    }

    @Test
    void shouldFireLoginEventWhenPlayerAuthenticatesOnAuthServer() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(proxyServer.getPlayer("alice")).willReturn(player);
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);

        stubEventsAllowed();

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);

        ArgumentCaptor<AuthMeBungeeLoginEvent> eventCaptor = ArgumentCaptor.forClass(AuthMeBungeeLoginEvent.class);
        verify(pluginManager).callEvent(eventCaptor.capture());
        assertSame(player, eventCaptor.getValue().getPlayer());
        assertFalse(eventCaptor.getValue().isPremium());
    }

    @Test
    void shouldFirePremiumLoginEventWhenPremiumPlayerAuthenticatesOnAuthServer() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(
            createAuthMePayload("premium.set", "Alice"),
            createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(proxyServer.getPlayer("alice")).willReturn(player);
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);

        stubEventsAllowed();

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPluginMessage(pluginMessageEvent);

        ArgumentCaptor<AuthMeBungeeLoginEvent> eventCaptor = ArgumentCaptor.forClass(AuthMeBungeeLoginEvent.class);
        verify(pluginManager).callEvent(eventCaptor.capture());
        assertSame(player, eventCaptor.getValue().getPlayer());
        assertTrue(eventCaptor.getValue().isPremium());
    }

    @Test
    void shouldFireLogoutEventWhenPlayerLogsOut() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("logout", "Alice"));
        given(proxyServer.getPlayer("alice")).willReturn(player);

        stubEventsAllowed();

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);

        ArgumentCaptor<AuthMeBungeeLogoutEvent> eventCaptor = ArgumentCaptor.forClass(AuthMeBungeeLogoutEvent.class);
        verify(pluginManager).callEvent(eventCaptor.capture());
        assertSame(player, eventCaptor.getValue().getPlayer());
    }

    @Test
    void shouldDiscardPremiumListWithMissingChunk() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData())
            .willReturn(createChunkPayload(0, true, "Alice"), createChunkPayload(0, false, "Bob"),
                createChunkPayload(2, true, "Carol"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(preLoginEvent.getConnection()).willReturn(pendingConnection);
        given(pendingConnection.getName()).willReturn("Alice");
        given(pendingConnection.isOnlineMode()).willReturn(false);

        BungeeProxyBridge bridge = new BungeeProxyBridge(proxyServer, logger, createConfiguration(), new BungeeAuthenticationStore(), null);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPluginMessage(pluginMessageEvent);
        bridge.onPreLogin(preLoginEvent);

        verify(pendingConnection).setOnlineMode(true);
    }

    private static byte[] createChunkPayload(int seq, boolean last, String csv) {
        ByteArrayDataOutput output = ByteStreams.newDataOutput();
        output.writeUTF("premium.list.chunk");
        output.writeUTF(seq + ":" + (last ? "1" : "0") + ":" + csv);
        return output.toByteArray();
    }

    private void givenLoginMessageFromAuthServer() {
        given(pluginMessageEvent.isCancelled()).willReturn(false);
        given(pluginMessageEvent.getTag()).willReturn(BungeeProxyBridge.AUTHME_CHANNEL);
        given(pluginMessageEvent.getSender()).willReturn(sourceServer);
        given(pluginMessageEvent.getData()).willReturn(createAuthMePayload("login", "Alice"));
        given(sourceServer.getInfo()).willReturn(authServerInfo);
        given(authServerInfo.getName()).willReturn("lobby");
        given(proxyServer.getPlayer("alice")).willReturn(player);
        given(player.getServer()).willReturn(currentServer);
        given(currentServer.getInfo()).willReturn(authServerInfo);
        stubEventsAllowed();
    }

    private void stubEventsAllowed() {
        given(proxyServer.getPluginManager()).willReturn(pluginManager);
        given(pluginManager.callEvent(any())).willAnswer(inv -> inv.getArgument(0));
    }

    private static BungeeProxyConfiguration createConfiguration() {
        return createConfiguration(true);
    }

    private static BungeeProxyConfiguration createConfiguration(boolean loadPremiumListFromBackend) {
        return new BungeeProxyConfiguration(
            Set.of("lobby"), false, true, Set.of("/login", "/register", "/l", "/reg", "/email", "/captcha", "/2fa", "/totp", "/log"),
            true, true, "Authentication required.", true, false, "", "", "test-secret", false,
            loadPremiumListFromBackend);
    }

    private static BungeeProxyConfiguration createDatabaseConfiguration() {
        return createDatabaseConfiguration(false);
    }

    private static BungeeProxyConfiguration createDatabaseConfiguration(boolean keepOfflineUuidCompatibility) {
        return new BungeeProxyConfiguration(
            Set.of("lobby"), false, true,
            Set.of("/login", "/register", "/l", "/reg", "/email", "/captcha", "/2fa", "/totp", "/log"),
            true, true, "Authentication required.", true, false, "", "", "test-secret",
            keepOfflineUuidCompatibility, true,
            new PremiumDatabaseConfiguration(true, ProxyDatabaseType.MYSQL, "localhost", 3306,
                "authme", "authme_proxy", "secret", "authme", "username", "premiumUUID",
                2, 3_000L, false, true, false));
    }

    private static byte[] createAuthMePayload(String typeId, String playerName) {
        ByteArrayDataOutput output = ByteStreams.newDataOutput();
        output.writeUTF(typeId);
        output.writeUTF(playerName);
        return output.toByteArray();
    }

    private static void assertPerformLoginPayload(byte[] payload, String expectedPlayerName, String sharedSecret) {
        com.google.common.io.ByteArrayDataInput in = ByteStreams.newDataInput(payload);
        assertEquals("perform.login", in.readUTF());
        assertEquals(expectedPlayerName, in.readUTF());
        long timestamp = in.readLong();
        assertEquals("", in.readUTF());
        String hmac = in.readUTF();
        assertTrue(Math.abs(System.currentTimeMillis() - timestamp) < 5000L, "timestamp should be recent");
        assertEquals(ProxyMessageSecurity.computeHmac(sharedSecret, expectedPlayerName, timestamp, null), hmac);
    }
}
