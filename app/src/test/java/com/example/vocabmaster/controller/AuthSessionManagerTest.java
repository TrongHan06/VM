package com.example.vocabmaster.controller;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AuthSessionManagerTest {

    private AuthSessionManager authSessionManager;
    private InMemorySharedPreferences sharedPreferences;

    @Before
    public void setUp() {
        sharedPreferences = new InMemorySharedPreferences();
        authSessionManager = new AuthSessionManager(sharedPreferences);
    }

    @Test
    public void defaultState_isGuestAndNoData() {
        assertEquals(AuthSessionManager.OWNER_GUEST, authSessionManager.getLocalOwnerUid());
        assertTrue(authSessionManager.isGuestSession());
        assertFalse(authSessionManager.hasGuestData());
    }

    @Test
    public void setLocalOwnerUid_updatesUid() {
        authSessionManager.setLocalOwnerUid("user_123");
        assertEquals("user_123", authSessionManager.getLocalOwnerUid());
        assertFalse(authSessionManager.isGuestSession());
    }

    @Test
    public void markGuestDataModifiedIfGuest_setsHasGuestDataOnlyWhenGuest() {
        assertEquals(AuthSessionManager.OWNER_GUEST, authSessionManager.getLocalOwnerUid());
        assertFalse(authSessionManager.hasGuestData());

        authSessionManager.markGuestDataModifiedIfGuest();
        assertTrue(authSessionManager.hasGuestData());

        authSessionManager.clearSession();
        authSessionManager.setLocalOwnerUid("user_123");
        authSessionManager.markGuestDataModifiedIfGuest();
        assertFalse(authSessionManager.hasGuestData());
    }

    @Test
    public void scenarioA_signOutClearsSessionAndBlocksSyncGuard() {
        authSessionManager.setLocalOwnerUid("uid_A");
        authSessionManager.setHasGuestData(false);
        assertTrue(AuthSessionManager.canSyncPushForUid(authSessionManager.getLocalOwnerUid(), "uid_A"));

        authSessionManager.clearSession();

        assertEquals(AuthSessionManager.OWNER_GUEST, authSessionManager.getLocalOwnerUid());
        assertFalse(authSessionManager.hasGuestData());
        assertFalse(AuthSessionManager.canSyncPushForUid(authSessionManager.getLocalOwnerUid(), "uid_A"));
        assertFalse(AuthSessionManager.canSyncPushForUid(authSessionManager.getLocalOwnerUid(), null));
    }

    @Test
    public void scenarioB_switchAccountAtoB_returnsSwitchAccountAndSyncGuardBlocksCrossAccountPush() {
        authSessionManager.setLocalOwnerUid("uid_A");

        assertEquals(AuthSessionManager.AccountTransition.SWITCH_ACCOUNT,
                authSessionManager.resolveTransitionForLogin("uid_B"));
        assertFalse(AuthSessionManager.canSyncPushForUid(authSessionManager.getLocalOwnerUid(), "uid_B"));
    }

    @Test
    public void scenarioC_guestToAccountA_distinguishesNoDataAndWithData() {
        assertEquals(AuthSessionManager.AccountTransition.GUEST_NO_DATA,
                authSessionManager.resolveTransitionForLogin("uid_A"));

        authSessionManager.markGuestDataModifiedIfGuest();
        assertEquals(AuthSessionManager.AccountTransition.GUEST_WITH_DATA,
                authSessionManager.resolveTransitionForLogin("uid_A"));
    }

    @Test
    public void scenarioD_sameAccountAtoA_returnsSameAccountAndAllowsPush() {
        authSessionManager.setLocalOwnerUid("uid_A");

        assertEquals(AuthSessionManager.AccountTransition.SAME_ACCOUNT,
                authSessionManager.resolveTransitionForLogin("uid_A"));
        assertTrue(AuthSessionManager.canSyncPushForUid(authSessionManager.getLocalOwnerUid(), "uid_A"));
    }

    @Test
    public void invalidNewUid_returnsInvalidTransition() {
        assertEquals(AuthSessionManager.AccountTransition.INVALID_NEW_UID,
                authSessionManager.resolveTransitionForLogin(null));
        assertEquals(AuthSessionManager.AccountTransition.INVALID_NEW_UID,
                authSessionManager.resolveTransitionForLogin("   "));
    }
}
