package com.example.vocabmaster.controller;

import com.example.vocabmaster.model.entity.VocabEntity;

import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FirebaseSyncLogicTest {

    private DailyProgressManager manager;

    @Before
    public void setUp() {
        manager = new DailyProgressManager(new InMemorySharedPreferences());
    }

    @Test
    public void buildCustomVocabDocKey_isStableNormalizedAndDistinct() {
        String key1 = FirebaseSyncController.buildCustomVocabDocKey(1, "Apple");
        String key2 = FirebaseSyncController.buildCustomVocabDocKey(1, "  apple ");
        String keyDifferentTopic = FirebaseSyncController.buildCustomVocabDocKey(2, "Apple");
        String keyDifferentWord = FirebaseSyncController.buildCustomVocabDocKey(1, "Banana");

        assertNotNull(key1);
        assertEquals(64, key1.length());
        assertEquals(key1, key2);
        assertNotEquals(key1, keyDifferentTopic);
        assertNotEquals(key1, keyDifferentWord);

        assertNull(FirebaseSyncController.buildCustomVocabDocKey(1, null));
        assertNull(FirebaseSyncController.buildCustomVocabDocKey(1, "   "));
    }

    @Test
    public void settingsSyncDirection_respectsTimestampsAndNewDeviceDefaults() {
        assertTrue(FirebaseSyncController.shouldPullSettings(true, 5000L, 0L));
        assertFalse(FirebaseSyncController.shouldPushSettings(true, 5000L, 0L));

        assertFalse(FirebaseSyncController.shouldPullSettings(false, 0L, 0L));
        assertTrue(FirebaseSyncController.shouldPushSettings(false, 0L, 0L));

        assertFalse(FirebaseSyncController.shouldPullSettings(true, 5000L, 8000L));
        assertTrue(FirebaseSyncController.shouldPushSettings(true, 5000L, 8000L));

        assertFalse(FirebaseSyncController.shouldPullSettings(true, 5000L, 5000L));
        assertFalse(FirebaseSyncController.shouldPushSettings(true, 5000L, 5000L));
    }

    @Test
    public void mergeDailySettings_changingTtsLocallyDoesNotOverwriteCloudTodayWordsWithZero() {
        String today = manager.getTodayDate();
        // Local changed TTS (localUpdatedAt=8000 > cloudUpdatedAt=5000), local todayWordsCount=0, Cloud has todayWordsCount=6
        FirebaseSyncController.DailySettingsMergeDecision decision =
                FirebaseSyncController.evaluateDailySettingsMerge(
                        true,
                        5000L,
                        8000L,
                        today,
                        today,
                        0,
                        6,
                        1,
                        4,
                        0L
                );

        assertEquals(6, decision.mergedTodayWords);
        assertEquals(4, decision.mergedTotalQuiz);
        assertFalse(decision.shouldPullSettingsFields);
        assertTrue(decision.needsPushBack);
    }

    @Test
    public void mergeDailySettings_localHigherTodayProgressPushesBackEvenWhenCloudSettingsNewer() {
        String today = manager.getTodayDate();
        // Cloud has newer settings (cloudUpdatedAt=9000 > localUpdatedAt=2000), but local has more learned words today (9 > 3)
        FirebaseSyncController.DailySettingsMergeDecision decision =
                FirebaseSyncController.evaluateDailySettingsMerge(
                        true,
                        9000L,
                        2000L,
                        today,
                        today,
                        9,
                        3,
                        5,
                        2,
                        0L
                );

        assertTrue(decision.shouldPullSettingsFields);
        assertEquals(9, decision.mergedTodayWords);
        assertEquals(5, decision.mergedTotalQuiz);
        assertTrue(decision.needsPushBack);
    }

    @Test
    public void mergeDailySettings_staleCloudTodayDateKeepsLocalTodayWordsAndPushesBack() {
        String today = manager.getTodayDate();
        FirebaseSyncController.DailySettingsMergeDecision decision =
                FirebaseSyncController.evaluateDailySettingsMerge(
                        true,
                        9000L,
                        2000L,
                        today,
                        "1999-12-31",
                        4,
                        15,
                        2,
                        7,
                        0L
                );

        assertTrue(decision.shouldPullSettingsFields);
        assertEquals(4, decision.mergedTodayWords);
        assertEquals(7, decision.mergedTotalQuiz);
        assertTrue(decision.needsPushBack);
    }

    @Test
    public void mergeDailySettings_activeClearHistoryOverridesCloudQuizCountAndPushesZero() {
        String today = manager.getTodayDate();
        FirebaseSyncController.DailySettingsMergeDecision decision =
                FirebaseSyncController.evaluateDailySettingsMerge(
                        true,
                        5000L,
                        8000L,
                        today,
                        today,
                        3,
                        3,
                        0,
                        10,
                        8000L
                );

        assertEquals(0, decision.mergedTotalQuiz);
        assertTrue(decision.needsPushBack);
        assertTrue(decision.clearQuizHistoryFlagAfterMerge);
    }

    @Test
    public void applyCloudSettings_mergesAllFieldsAndSchedulesReminder() {
        manager.setTodayWordsCount(3);
        manager.setTotalQuizCompleted(6);
        manager.setSettingsUpdatedAt(0L);

        AtomicBoolean scheduled = new AtomicBoolean(false);
        AtomicBoolean cancelled = new AtomicBoolean(false);

        long cloudUpdatedAt = 987654321L;
        FirebaseSyncController.applyCloudSettings(
                manager,
                30,
                "UK",
                1.25f,
                manager.getTodayDate(),
                12,
                4,
                7,
                45,
                true,
                cloudUpdatedAt,
                () -> scheduled.set(true),
                () -> cancelled.set(true)
        );

        assertEquals(30, manager.getDailyGoal());
        assertEquals("UK", manager.getTtsLocale());
        assertEquals(1.25f, manager.getTtsSpeed(), 0.001f);
        assertEquals(12, manager.getTodayWordsCount());
        assertEquals(6, manager.getTotalQuizCompleted());
        assertEquals(7, manager.getReminderHour());
        assertEquals(45, manager.getReminderMinute());
        assertTrue(manager.isReminderEnabled());
        assertTrue(scheduled.get());
        assertFalse(cancelled.get());
        assertEquals(cloudUpdatedAt, manager.getSettingsUpdatedAt());
    }

    @Test
    public void applyCloudSettings_skipsStaleTodayWordsAndCancelsDisabledReminder() {
        manager.setTodayWordsCount(2);
        manager.setTotalQuizCompleted(1);

        AtomicBoolean scheduled = new AtomicBoolean(false);
        AtomicBoolean cancelled = new AtomicBoolean(false);

        long cloudUpdatedAt = 555555L;
        FirebaseSyncController.applyCloudSettings(
                manager,
                20,
                "US",
                0.75f,
                "1999-12-31",
                19,
                9,
                20,
                15,
                false,
                cloudUpdatedAt,
                () -> scheduled.set(true),
                () -> cancelled.set(true)
        );

        assertEquals(20, manager.getDailyGoal());
        assertEquals(2, manager.getTodayWordsCount());
        assertEquals(9, manager.getTotalQuizCompleted());
        assertFalse(manager.isReminderEnabled());
        assertFalse(scheduled.get());
        assertTrue(cancelled.get());
        assertEquals(cloudUpdatedAt, manager.getSettingsUpdatedAt());
    }

    @Test
    public void mergeCustomVocabFields_neverOverwritesBuiltInWordAndPreservesLearnedStatus() {
        VocabEntity builtIn = new VocabEntity(1, "Algorithm", "/ˈælɡərɪðəm/", "Thuật toán", "Ex", "Vd", true, false);
        builtIn.setId(500);
        builtIn.setCustom(false);

        VocabEntity mergedBuiltIn = FirebaseSyncController.mergeCustomVocabFields(
                builtIn, 1, "Algorithm", "/fake/", "Nghĩa giả bị ghi đè", "Fake", "Fake", "v", "C2", false, true
        );

        assertFalse(mergedBuiltIn.isCustom());
        assertEquals("Thuật toán", mergedBuiltIn.getMeaning());
        assertTrue(mergedBuiltIn.isLearned());
        assertTrue(mergedBuiltIn.isFavorite());

        VocabEntity custom = new VocabEntity(1, "CustomWord", "/ipa/", "Old", null, null, true, false);
        custom.setCustom(true);

        VocabEntity mergedCustom = FirebaseSyncController.mergeCustomVocabFields(
                custom, 1, "CustomWord", "/new/", "New", "Ex", "Vd", "v", "B2", false, true
        );

        assertTrue(mergedCustom.isCustom());
        assertEquals("New", mergedCustom.getMeaning());
        assertEquals("v", mergedCustom.getWordType());
        assertEquals("B2", mergedCustom.getLevel());
        assertTrue(mergedCustom.isLearned());
        assertTrue(mergedCustom.isFavorite());
    }
}
