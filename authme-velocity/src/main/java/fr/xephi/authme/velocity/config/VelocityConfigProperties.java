package fr.xephi.authme.velocity.config;

import ch.jalu.configme.Comment;
import ch.jalu.configme.SettingsHolder;
import ch.jalu.configme.properties.Property;
import fr.xephi.authme.proxy.database.ProxyDatabaseType;

import java.util.List;

import static ch.jalu.configme.properties.PropertyInitializer.newListProperty;
import static ch.jalu.configme.properties.PropertyInitializer.newProperty;

public final class VelocityConfigProperties implements SettingsHolder {

    @Comment("List of servers in the network where AuthMe is installed")
    public static final Property<List<String>> AUTH_SERVERS =
        newListProperty("authServers", "lobby");

    @Comment("Treat every backend as an auth-aware server")
    public static final Property<Boolean> ALL_SERVERS_ARE_AUTH_SERVERS =
        newProperty("allServersAreAuthServers", false);

    @Comment("Kick all players who switch servers without being authenticated")
    public static final Property<Boolean> SERVER_SWITCH_REQUIRES_AUTH =
        newProperty("serverSwitch.requiresAuth", true);

    @Comment("Message shown when an unauthenticated player is blocked from switching servers")
    public static final Property<String> SERVER_SWITCH_KICK_MESSAGE =
        newProperty("serverSwitch.kickMessage", "Authentication required.");

    @Comment("Enable perform.login forwarding when an authenticated player joins an auth server")
    public static final Property<Boolean> AUTOLOGIN =
        newProperty("autoLogin", false);

    @Comment("If enabled, logged-out users will be sent to the unloggedUserServer backend")
    public static final Property<Boolean> ENABLE_SEND_ON_LOGOUT =
        newProperty("sendOnLogout", false);

    @Comment("If sendOnLogout is enabled, logged-out users will be sent to this backend")
    public static final Property<String> SEND_ON_LOGOUT_TARGET =
        newProperty("unloggedUserServer", "");

    @Comment("Block unauthenticated players on auth servers from running non-whitelisted commands")
    public static final Property<Boolean> COMMANDS_REQUIRE_AUTH =
        newProperty("commands.requireAuth", true);

    @Comment("Commands that unauthenticated players are allowed to run on auth servers")
    public static final Property<List<String>> COMMANDS_WHITELIST =
        newListProperty("commands.whitelist",
            "/login", "/register", "/l", "/reg", "/email", "/captcha", "/2fa", "/totp", "/log");

    @Comment("Block unauthenticated players on auth servers from sending chat messages")
    public static final Property<Boolean> CHAT_REQUIRES_AUTH =
        newProperty("chatRequiresAuth", true);

    @Comment({
        "Server to redirect players to after successful authentication on an auth server.",
        "Leave empty to disable proxy-side login redirect (backend handles it via BUNGEECORD_SERVER)."
    })
    public static final Property<String> LOGIN_SERVER =
        newProperty("loginServer", "");

    @Comment({
        "Shared secret used to sign perform.login messages sent to backend servers.",
        "Generated automatically on first start — copy this value to the proxySharedSecret",
        "setting of every backend server running AuthMe."
    })
    public static final Property<String> PROXY_SHARED_SECRET =
        newProperty("proxySharedSecret", "");

    @Comment({
        "Keep verified premium players on the backend offline UUID for plugin compatibility.",
        "When false, premium players keep their Mojang UUID on the backend instead.",
        "Velocity can do both modes natively; false is the default."
    })
    public static final Property<Boolean> PREMIUM_KEEP_OFFLINE_UUID_COMPATIBILITY =
        newProperty("premium.keepOfflineUuidCompatibility", false);

    @Comment({
        "Request and accept the full premium username list from an AuthMe backend.",
        "Disable this when premium_names.cache is provisioned directly in the proxy plugin folder.",
        "Ignored while premium.database.enabled is true."
    })
    public static final Property<Boolean> PREMIUM_LOAD_LIST_FROM_BACKEND =
        newProperty("premium.loadListFromBackend", true);

    @Comment({
        "Read premium status directly from the AuthMe SQL database before every login.",
        "When enabled, this is authoritative and premium list plugin messages are not used."
    })
    public static final Property<Boolean> PREMIUM_DATABASE_ENABLED =
        newProperty("premium.database.enabled", false);

    @Comment("Database type used by AuthMe on the backend")
    public static final Property<ProxyDatabaseType> PREMIUM_DATABASE_TYPE =
        newProperty(ProxyDatabaseType.class, "premium.database.type", ProxyDatabaseType.MYSQL);

    @Comment("Database server hostname")
    public static final Property<String> PREMIUM_DATABASE_HOST =
        newProperty("premium.database.host", "127.0.0.1");

    @Comment("Database server port")
    public static final Property<Integer> PREMIUM_DATABASE_PORT =
        newProperty("premium.database.port", 3306);

    @Comment("Database name")
    public static final Property<String> PREMIUM_DATABASE_NAME =
        newProperty("premium.database.name", "authme");

    @Comment("Read-only database username")
    public static final Property<String> PREMIUM_DATABASE_USERNAME =
        newProperty("premium.database.username", "authme_proxy");

    @Comment("Read-only database password")
    public static final Property<String> PREMIUM_DATABASE_PASSWORD =
        newProperty("premium.database.password", "");

    @Comment("AuthMe account table")
    public static final Property<String> PREMIUM_DATABASE_TABLE =
        newProperty("premium.database.table", "authme");

    @Comment("AuthMe username column")
    public static final Property<String> PREMIUM_DATABASE_USERNAME_COLUMN =
        newProperty("premium.database.usernameColumn", "username");

    @Comment("AuthMe premium UUID column")
    public static final Property<String> PREMIUM_DATABASE_PREMIUM_UUID_COLUMN =
        newProperty("premium.database.premiumUuidColumn", "premiumUUID");

    @Comment("Maximum connections in the proxy's read-only database pool")
    public static final Property<Integer> PREMIUM_DATABASE_POOL_SIZE =
        newProperty("premium.database.poolSize", 2);

    @Comment("Maximum time for acquiring a connection and completing a login lookup, in milliseconds")
    public static final Property<Integer> PREMIUM_DATABASE_CONNECTION_TIMEOUT =
        newProperty("premium.database.connectionTimeoutMillis", 3000);

    @Comment("Connect to the database over TLS")
    public static final Property<Boolean> PREMIUM_DATABASE_USE_SSL =
        newProperty("premium.database.useSsl", true);

    @Comment("Verify the database server certificate (PostgreSQL also verifies the host name)")
    public static final Property<Boolean> PREMIUM_DATABASE_VERIFY_CERTIFICATE =
        newProperty("premium.database.verifyCertificate", true);

    @Comment("Allow MySQL or MariaDB RSA public-key retrieval")
    public static final Property<Boolean> PREMIUM_DATABASE_ALLOW_PUBLIC_KEY_RETRIEVAL =
        newProperty("premium.database.allowPublicKeyRetrieval", false);

    private VelocityConfigProperties() {
    }
}
