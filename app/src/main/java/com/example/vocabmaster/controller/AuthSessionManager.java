package com.example.vocabmaster.controller;

import android.content.Context;
import android.content.SharedPreferences;

public class AuthSessionManager {
    public static final String OWNER_GUEST = "GUEST";
    private static final String PREF_NAME = "vocab_auth_session";
    private static final String KEY_LOCAL_OWNER_UID = "local_owner_uid";
    private static final String KEY_HAS_GUEST_DATA = "has_guest_data";

    public enum AccountTransition {
        GUEST_NO_DATA,
        GUEST_WITH_DATA,
        SAME_ACCOUNT,
        SWITCH_ACCOUNT,
        INVALID_NEW_UID
    }

    private final SharedPreferences prefs;

    public AuthSessionManager(Context context) {
        this.prefs = context != null ? context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) : null;
    }

    AuthSessionManager(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    public String getLocalOwnerUid() {
        if (prefs == null) return OWNER_GUEST;
        return prefs.getString(KEY_LOCAL_OWNER_UID, OWNER_GUEST);
    }

    public void setLocalOwnerUid(String uid) {
        if (prefs != null) {
            String normalized = (uid != null && !uid.trim().isEmpty()) ? uid.trim() : OWNER_GUEST;
            prefs.edit().putString(KEY_LOCAL_OWNER_UID, normalized).apply();
        }
    }

    public boolean isGuestSession() {
        return OWNER_GUEST.equals(getLocalOwnerUid());
    }

    public boolean hasGuestData() {
        if (prefs == null) return false;
        return prefs.getBoolean(KEY_HAS_GUEST_DATA, false);
    }

    public void setHasGuestData(boolean hasData) {
        if (prefs != null) {
            prefs.edit().putBoolean(KEY_HAS_GUEST_DATA, hasData).apply();
        }
    }

    public void markGuestDataModifiedIfGuest() {
        if (OWNER_GUEST.equals(getLocalOwnerUid())) {
            setHasGuestData(true);
        }
    }

    public void clearSession() {
        if (prefs != null) {
            prefs.edit()
                    .putString(KEY_LOCAL_OWNER_UID, OWNER_GUEST)
                    .putBoolean(KEY_HAS_GUEST_DATA, false)
                    .apply();
        }
    }

    public AccountTransition resolveTransitionForLogin(String newUid) {
        return resolveAccountTransition(getLocalOwnerUid(), hasGuestData(), newUid);
    }

    public static AccountTransition resolveAccountTransition(String localOwnerUid, boolean hasGuestData, String newUid) {
        if (newUid == null || newUid.trim().isEmpty()) {
            return AccountTransition.INVALID_NEW_UID;
        }
        String currentOwner = (localOwnerUid != null && !localOwnerUid.trim().isEmpty())
                ? localOwnerUid.trim()
                : OWNER_GUEST;
        String targetUid = newUid.trim();

        if (OWNER_GUEST.equals(currentOwner)) {
            return hasGuestData ? AccountTransition.GUEST_WITH_DATA : AccountTransition.GUEST_NO_DATA;
        }
        if (currentOwner.equals(targetUid)) {
            return AccountTransition.SAME_ACCOUNT;
        }
        return AccountTransition.SWITCH_ACCOUNT;
    }

    public static boolean canSyncPushForUid(String localOwnerUid, String firebaseUid) {
        if (firebaseUid == null || firebaseUid.trim().isEmpty()) {
            return false;
        }
        if (localOwnerUid == null || OWNER_GUEST.equals(localOwnerUid)) {
            return false;
        }
        return firebaseUid.trim().equals(localOwnerUid.trim());
    }
}
