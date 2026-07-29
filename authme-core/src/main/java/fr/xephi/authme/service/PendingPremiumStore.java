package fr.xephi.authme.service;

import fr.xephi.authme.datasource.DataSource;

import javax.inject.Inject;
import java.util.Collection;
import java.util.UUID;

/**
 * Stores premium verification requests until a cryptographic Mojang session check confirms them.
 * Entries are persisted in the configured database so all backend servers observe the same state.
 */
public class PendingPremiumStore {

    static final long TTL_MS = 5 * 60 * 1000L;

    private final DataSource dataSource;

    @Inject
    PendingPremiumStore(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Registers a pending premium verification for the given player name.
     *
     * @param name the player name (case-insensitive)
     * @param mojangUuid the Mojang UUID fetched from the profile API
     * @return true if the enrollment was persisted
     */
    public boolean addPending(String name, UUID mojangUuid) {
        return dataSource.savePendingPremium(name, mojangUuid, System.currentTimeMillis() + TTL_MS);
    }

    /**
     * Returns whether a non-expired pending entry exists for the given player name.
     *
     * @param name the player name (case-insensitive)
     * @return true if a pending entry exists and has not yet expired
     */
    public boolean isPending(String name) {
        return getPendingUuid(name) != null;
    }

    /**
     * Returns the Mojang UUID associated with the pending entry for the given player name.
     *
     * @param name the player name (case-insensitive)
     * @return the pending Mojang UUID, or null
     */
    public UUID getPendingUuid(String name) {
        return dataSource.getPendingPremiumUuid(name, System.currentTimeMillis());
    }

    /**
     * Atomically removes and returns the pending Mojang UUID for the given player name.
     *
     * @param name the player name (case-insensitive)
     * @return the pending Mojang UUID if a valid entry was consumed, or null
     */
    public UUID removePending(String name) {
        return dataSource.removePendingPremium(name, System.currentTimeMillis());
    }

    /**
     * Removes all expired entries and returns their player names so the proxy can be notified.
     *
     * @return the names of removed entries
     */
    public Collection<String> evictExpired() {
        return dataSource.removeExpiredPendingPremium(System.currentTimeMillis());
    }
}
