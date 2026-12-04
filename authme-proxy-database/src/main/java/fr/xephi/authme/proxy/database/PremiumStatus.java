package fr.xephi.authme.proxy.database;

/**
 * Premium state relevant to the proxy login handshake.
 */
public enum PremiumStatus {

    CRACKED,

    PENDING_PREMIUM,

    PREMIUM;

    public boolean requiresOnlineVerification() {
        return this != CRACKED;
    }
}
