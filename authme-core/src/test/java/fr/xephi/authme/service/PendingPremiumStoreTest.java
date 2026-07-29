package fr.xephi.authme.service;

import fr.xephi.authme.datasource.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PendingPremiumStoreTest {

    @Mock
    private DataSource dataSource;

    @Test
    void shouldPersistEnrollmentWithFiveMinuteExpiration() {
        UUID mojangUuid = UUID.randomUUID();
        given(dataSource.savePendingPremium(eq("Bobby"), eq(mojangUuid), anyLong())).willReturn(true);
        PendingPremiumStore store = new PendingPremiumStore(dataSource);
        long before = System.currentTimeMillis();

        boolean result = store.addPending("Bobby", mojangUuid);

        long after = System.currentTimeMillis();
        ArgumentCaptor<Long> expirationCaptor = ArgumentCaptor.forClass(Long.class);
        verify(dataSource).savePendingPremium(eq("Bobby"), eq(mojangUuid), expirationCaptor.capture());
        assertTrue(result);
        assertTrue(expirationCaptor.getValue() >= before + PendingPremiumStore.TTL_MS);
        assertTrue(expirationCaptor.getValue() <= after + PendingPremiumStore.TTL_MS);
    }

    @Test
    void shouldDelegateReadsConsumptionAndCleanup() {
        UUID mojangUuid = UUID.randomUUID();
        given(dataSource.getPendingPremiumUuid(eq("Bobby"), anyLong()))
            .willReturn(mojangUuid);
        given(dataSource.removePendingPremium(eq("Bobby"), anyLong()))
            .willReturn(mojangUuid);
        given(dataSource.removeExpiredPendingPremium(anyLong())).willReturn(List.of("expired"));
        PendingPremiumStore store = new PendingPremiumStore(dataSource);

        assertTrue(store.isPending("Bobby"));
        assertEquals(mojangUuid, store.removePending("Bobby"));
        assertEquals(List.of("expired"), store.evictExpired());
        assertFalse(store.isPending("Unknown"));
    }
}
