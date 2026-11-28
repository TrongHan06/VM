package com.example.vocabmaster.controller;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class DailyProgressManager {
    private static final String PREF_NAME = "vocab_daily_progress";
    private static final String KEY_DATE = "TODAY_DATE";
    private static final String KEY_LAST_RESET_DATE = "LAST_RESET_DATE";
    private static final String KEY_WORDS_COUNT = "TODAY_WORDS_COUNT";
    private static final String KEY_DAILY_GOAL = "DAILY_GOAL";
    private static final String KEY_QUIZ_COMPLETED = "TOTAL_QUIZ_COMPLETED";
    private static final String KEY_TTS_LOCALE = "TTS_LOCALE";
    private static final String KEY_TTS_SPEED = "TTS_SPEED";
    private static final String KEY_REMINDER_HOUR = "REMINDER_HOUR";
    private static final String KEY_REMINDER_MINUTE = "REMINDER_MINUTE";
    private static final String KEY_REMINDER_ENABLED = "REMINDER_ENABLED";
    private static final String KEY_SETTINGS_UPDATED_AT = "SETTINGS_UPDATED_AT";
    private static final String KEY_GOAL_CELEBRATED = "GOAL_CELEBRATED_TODAY";
    private static final String KEY_QUIZ_HISTORY_CLEARED_AT = "QUIZ_HISTORY_CLEARED_AT";

    private final SharedPreferences prefs;

    public DailyProgressManager(Context context) {
        this(context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE));
    }

    DailyProgressManager(SharedPreferences prefs) {
        this.prefs = prefs;
        ensureTodayState();
    }

    private String getCurrentDateString() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
    }

    private void ensureTodayState() {
        String today = getCurrentDateString();
        String savedDate = prefs.getString(KEY_DATE, prefs.getString(KEY_LAST_RESET_DATE, ""));
        if (!today.equals(savedDate)) {
            prefs.edit()
                    .putString(KEY_DATE, today)
                    .putString(KEY_LAST_RESET_DATE, today)
                    .putInt(KEY_WORDS_COUNT, 0)
                    .putBoolean(KEY_GOAL_CELEBRATED, false)
                    .apply();
        }
    }

    public String getLastResetDate() {
        ensureTodayState();
        return prefs.getString(KEY_LAST_RESET_DATE, prefs.getString(KEY_DATE, getCurrentDateString()));
    }

    public String getTodayDate() {
        ensureTodayState();
        return prefs.getString(KEY_DATE, getCurrentDateString());
    }

    public long getSettingsUpdatedAt() {
        ensureTodayState();
        return prefs.getLong(KEY_SETTINGS_UPDATED_AT, 0L);
    }

    public void setSettingsUpdatedAt(long updatedAt) {
        ensureTodayState();
        if (updatedAt < 0L) return;
        prefs.edit().putLong(KEY_SETTINGS_UPDATED_AT, updatedAt).apply();
    }

    public int getTodayWordsCount() {
        ensureTodayState();
        return prefs.getInt(KEY_WORDS_COUNT, 0);
    }

    public void setTodayWordsCount(int count) {
        ensureTodayState();
        if (count < 0) return;
        prefs.edit()
                .putString(KEY_DATE, getCurrentDateString())
                .putString(KEY_LAST_RESET_DATE, getCurrentDateString())
                .putInt(KEY_WORDS_COUNT, count)
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }

    public void incrementTodayWordsCount() {
        ensureTodayState();
        int current = prefs.getInt(KEY_WORDS_COUNT, 0);
        prefs.edit()
                .putString(KEY_DATE, getCurrentDateString())
                .putString(KEY_LAST_RESET_DATE, getCurrentDateString())
                .putInt(KEY_WORDS_COUNT, current + 1)
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }

    public boolean isGoalCelebratedToday() {
        ensureTodayState();
        return prefs.getBoolean(KEY_GOAL_CELEBRATED, false);
    }

    public void setGoalCelebratedToday(boolean celebrated) {
        ensureTodayState();
        prefs.edit()
                .putBoolean(KEY_GOAL_CELEBRATED, celebrated)
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }

    public int getDailyGoal() {
        ensureTodayState();
        return prefs.getInt(KEY_DAILY_GOAL, 10);
    }

    public void setDailyGoal(int goal) {
        ensureTodayState();
        if (goal <= 0) return;
        prefs.edit()
                .putInt(KEY_DAILY_GOAL, goal)
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }

    public int getTotalQuizCompleted() {
        ensureTodayState();
        return prefs.getInt(KEY_QUIZ_COMPLETED, 0);
    }

    public void setTotalQuizCompleted(int count) {
        ensureTodayState();
        if (count < 0) return;
        prefs.edit()
                .putInt(KEY_QUIZ_COMPLETED, count)
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }

    public void incrementQuizCompleted() {
        ensureTodayState();
        int current = getTotalQuizCompleted();
        prefs.edit()
                .putInt(KEY_QUIZ_COMPLETED, current + 1)
                .putLong(KEY_QUIZ_HISTORY_CLEARED_AT, 0L)
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }

    public void markQuizHistoryCleared() {
        ensureTodayState();
        long now = System.currentTimeMillis();
        prefs.edit()
                .putInt(KEY_QUIZ_COMPLETED, 0)
                .putLong(KEY_QUIZ_HISTORY_CLEARED_AT, now)
                .putLong(KEY_SETTINGS_UPDATED_AT, now)
                .apply();
    }

    public long getQuizHistoryClearedAt() {
        ensureTodayState();
        return prefs.getLong(KEY_QUIZ_HISTORY_CLEARED_AT, 0L);
    }

    public void clearQuizHistoryClearedFlag() {
        ensureTodayState();
        prefs.edit().putLong(KEY_QUIZ_HISTORY_CLEARED_AT, 0L).apply();
    }

    public void resetAllDailyProgress() {
        ensureTodayState();
        prefs.edit()
                .putString(KEY_DATE, getCurrentDateString())
                .putString(KEY_LAST_RESET_DATE, getCurrentDateString())
                .putInt(KEY_WORDS_COUNT, 0)
                .putInt(KEY_QUIZ_COMPLETED, 0)
                .putLong(KEY_QUIZ_HISTORY_CLEARED_AT, 0L)
                .putBoolean(KEY_GOAL_CELEBRATED, false)
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }

    public void resetToDefaults() {
        String today = getCurrentDateString();
        prefs.edit()
                .putString(KEY_DATE, today)
                .putString(KEY_LAST_RESET_DATE, today)
                .putInt(KEY_WORDS_COUNT, 0)
                .putInt(KEY_QUIZ_COMPLETED, 0)
                .putInt(KEY_DAILY_GOAL, 10)
                .putLong(KEY_SETTINGS_UPDATED_AT, 0L)
                .putLong(KEY_QUIZ_HISTORY_CLEARED_AT, 0L)
                .putBoolean(KEY_GOAL_CELEBRATED, false)
                .apply();
    }

    public String getTtsLocale() {
        ensureTodayState();
        return prefs.getString(KEY_TTS_LOCALE, "US");
    }

    public void setTtsLocale(String locale) {
        ensureTodayState();
        if (locale == null || locale.trim().isEmpty()) return;
        prefs.edit()
                .putString(KEY_TTS_LOCALE, locale.trim())
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }

    public float getTtsSpeed() {
        ensureTodayState();
        return prefs.getFloat(KEY_TTS_SPEED, 1.0f);
    }

    public void setTtsSpeed(float speed) {
        ensureTodayState();
        if (speed <= 0f) return;
        prefs.edit()
                .putFloat(KEY_TTS_SPEED, speed)
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }

    public int getReminderHour() {
        ensureTodayState();
        return prefs.getInt(KEY_REMINDER_HOUR, 20);
    }

    public int getReminderMinute() {
        ensureTodayState();
        return prefs.getInt(KEY_REMINDER_MINUTE, 0);
    }

    public boolean isReminderEnabled() {
        ensureTodayState();
        return prefs.getBoolean(KEY_REMINDER_ENABLED, false);
    }

    public void setReminderTime(int hour, int minute, boolean enabled) {
        ensureTodayState();
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return;
        prefs.edit()
                .putInt(KEY_REMINDER_HOUR, hour)
                .putInt(KEY_REMINDER_MINUTE, minute)
                .putBoolean(KEY_REMINDER_ENABLED, enabled)
                .putLong(KEY_SETTINGS_UPDATED_AT, System.currentTimeMillis())
                .apply();
    }
}
