package com.example.vocabmaster.controller;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.example.vocabmaster.model.database.AppDatabase;
import com.example.vocabmaster.model.entity.DashboardStats;
import com.example.vocabmaster.model.entity.LearningProgressEntity;
import com.example.vocabmaster.model.entity.ProficiencyReport;
import com.example.vocabmaster.model.entity.PronunciationResult;
import com.example.vocabmaster.model.entity.VocabEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

public class LearningProgressController {

    private final AppDatabase db;
    private final AuthSessionManager authSessionManager;
    private final ExecutorService executor = AppDatabase.getDbExecutor();
    private final Handler mainHandler = createMainHandler();

    private static Handler createMainHandler() {
        try {
            return new Handler(Looper.getMainLooper());
        } catch (Throwable ignored) {
            return null;
        }
    }

    public LearningProgressController(Context context) {
        this.db = context != null ? AppDatabase.getInstance(context) : null;
        this.authSessionManager = context != null ? new AuthSessionManager(context) : null;
    }

    public void recordAnswer(int vocabId, int topicId, boolean isCorrect) {
        recordAnswer(vocabId, topicId, isCorrect, null, null);
    }

    public void recordAnswer(int vocabId, int topicId, boolean isCorrect, DailyProgressManager dailyProgressManager) {
        recordAnswer(vocabId, topicId, isCorrect, dailyProgressManager, null);
    }

    public void recordAnswer(int vocabId, int topicId, boolean isCorrect, DailyProgressManager dailyProgressManager, Runnable onComplete) {
        if (db == null) {
            if (onComplete != null) onComplete.run();
            return;
        }
        executor.execute(() -> {
            long now = System.currentTimeMillis();
            LearningProgressEntity progress = db.learningProgressDao().getProgressByVocabId(vocabId);

            if (progress == null) {
                progress = new LearningProgressEntity(vocabId, "LEARNING", 0, 0, now);
            }
            applySrsResult(progress, isCorrect, now);
            db.learningProgressDao().insertProgress(progress);

            if (isCorrect) {
                int updatedRows = db.vocabDao().markAsLearnedIfUnlearned(vocabId);
                if (updatedRows > 0) {
                    if (topicId > 0) {
                        db.topicDao().updateTopicLearnedCount(topicId);
                    }
                    if (dailyProgressManager != null) {
                        dailyProgressManager.incrementTodayWordsCount();
                        FirebaseSyncController.getInstance().pushDailySettings(dailyProgressManager);
                    }
                }
            }

            if (authSessionManager != null) {
                authSessionManager.markGuestDataModifiedIfGuest();
            }

            VocabEntity v = db.vocabDao().getVocabById(vocabId);
            if (v != null) {
                FirebaseSyncController.getInstance().pushVocabState(v, progress);
            }

            if (onComplete != null) {
                if (mainHandler != null) {
                    mainHandler.post(onComplete);
                } else {
                    onComplete.run();
                }
            }
        });
    }

    public List<VocabEntity> getDueReviewVocabs() {
        if (db == null) return new ArrayList<>();
        long now = System.currentTimeMillis();
        return db.vocabDao().getDueReviewVocabs(now);
    }

    public int getCountByStatus(String status) {
        return db != null ? db.learningProgressDao().getCountByStatus(status) : 0;
    }

    public int calculateOverallAccuracy() {
        if (db == null) return 0;
        int totalCorrect = db.learningProgressDao().getTotalCorrectCount();
        int totalWrong = db.learningProgressDao().getTotalWrongCount();
        int totalAttempts = totalCorrect + totalWrong;
        if (totalAttempts == 0) return 0;
        return (totalCorrect * 100) / totalAttempts;
    }

    public DashboardStats getDashboardStats(TopicController topicController, DailyProgressManager dailyProgressManager) {
        if (topicController == null || dailyProgressManager == null) {
            return new DashboardStats(0, 0, 0, 0, 0, 0, 0, 10, 0, "");
        }

        int learnedCount = db != null ? db.vocabDao().getLearnedWordsCount() : 0;
        int customCount = db != null ? db.vocabDao().getCustomWordsCount() : 0;
        int wrongCount = db != null ? db.learningProgressDao().getWrongWordsCount() : 0;

        int quizCompleted = dailyProgressManager.getTotalQuizCompleted();
        int actualTotalCorrectQuiz = db != null ? db.learningProgressDao().getTotalCorrectCount() : 0;
        int accuracy = calculateOverallAccuracy();

        int todayCount = dailyProgressManager.getTodayWordsCount();
        int dailyGoal = dailyProgressManager.getDailyGoal();
        int dailyPercent = Math.min(100, (todayCount * 100) / (dailyGoal > 0 ? dailyGoal : 10));

        String statusStr;
        if (todayCount >= dailyGoal) {
            statusStr = "Đã hoàn thành mục tiêu hôm nay!";
        } else {
            statusStr = "Hoàn thành thêm " + (dailyGoal - todayCount) + " từ hôm nay";
        }

        return new DashboardStats(learnedCount, quizCompleted, actualTotalCorrectQuiz, accuracy,
                wrongCount, customCount, todayCount, dailyGoal, dailyPercent, statusStr);
    }

    public ProficiencyReport getProficiencyReport() {
        int totalVocabs = db != null ? db.vocabDao().getTotalVocabsCount() : 0;
        return getProficiencyReport(totalVocabs);
    }

    public ProficiencyReport getProficiencyReport(int totalVocabs) {
        int accuracy = calculateOverallAccuracy();
        int masteredCount = getCountByStatus("mastered");

        String level = "Mới bắt đầu (Beginner)";
        if (accuracy >= 85 && masteredCount >= 10) {
            level = "Nâng cao (Advanced)";
        } else if (accuracy >= 60 && masteredCount >= 5) {
            level = "Trung cấp (Intermediate)";
        }

        String feedback = "Lời khuyên: Hãy duy trì ôn tập hằng ngày và làm thêm bài kiểm tra để tăng tốc độ ghi nhớ!";

        return new ProficiencyReport(level, accuracy, masteredCount, totalVocabs, feedback);
    }

    public PronunciationResult evaluatePronunciation(String targetWord, String recognizedText) {
        String target = targetWord != null ? targetWord.trim() : "";
        String recognized = recognizedText != null ? recognizedText.trim() : "";

        if (target.isEmpty() || recognized.isEmpty()) {
            return new PronunciationResult("Chưa chính xác! Thử lại xem sao nhé.", "#DC2626", recognized, target, false);
        }

        if (recognized.equalsIgnoreCase(target)) {
            return new PronunciationResult("Chính xác 100%!", "#16A34A", recognized, target, true);
        }

        String targetLower = target.toLowerCase(Locale.ROOT);
        String recognizedLower = recognized.toLowerCase(Locale.ROOT);
        if (recognized.length() >= 2
                && (recognizedLower.contains(targetLower) || calculateSimilarity(targetLower, recognizedLower) >= 0.6)) {
            return new PronunciationResult("Gần đúng! Phát âm chuẩn hơn nữa nhé.", "#D97706", recognized, target, false);
        }

        return new PronunciationResult("Chưa chính xác! Thử lại xem sao nhé.", "#DC2626", recognized, target, false);
    }

    static double calculateSimilarity(String a, String b) {
        int maxLen = Math.max(a.length(), b.length());
        if (maxLen == 0) return 1.0;
        int distance = levenshteinDistance(a, b);
        return (double) (maxLen - distance) / maxLen;
    }

    static int levenshteinDistance(String a, String b) {
        int lenA = a.length();
        int lenB = b.length();
        int[] prev = new int[lenB + 1];
        int[] curr = new int[lenB + 1];

        for (int j = 0; j <= lenB; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= lenA; i++) {
            curr[0] = i;
            char charA = a.charAt(i - 1);
            for (int j = 1; j <= lenB; j++) {
                int cost = (charA == b.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] temp = prev;
            prev = curr;
            curr = temp;
        }
        return prev[lenB];
    }

    public void resetProgress(int vocabId, int topicId) {
        resetProgress(vocabId, topicId, null);
    }

    public void resetProgress(int vocabId, int topicId, Runnable onComplete) {
        if (db == null) {
            if (onComplete != null) onComplete.run();
            return;
        }
        executor.execute(() -> {
            int resolvedTopicId = topicId;
            if (resolvedTopicId <= 0) {
                VocabEntity vTmp = db.vocabDao().getVocabById(vocabId);
                if (vTmp != null) resolvedTopicId = vTmp.getTopicId();
            }
            db.learningProgressDao().deleteProgressByVocabId(vocabId);
            db.vocabDao().updateLearnedStatus(vocabId, false);
            if (resolvedTopicId > 0) {
                db.topicDao().updateTopicLearnedCount(resolvedTopicId);
            }
            if (authSessionManager != null) {
                authSessionManager.markGuestDataModifiedIfGuest();
            }
            VocabEntity v = db.vocabDao().getVocabById(vocabId);
            if (v != null) {
                FirebaseSyncController.getInstance().pushVocabState(v, null);
            }
            if (onComplete != null) {
                if (mainHandler != null) {
                    mainHandler.post(onComplete);
                } else {
                    onComplete.run();
                }
            }
        });
    }

    public void resetProgress(int vocabId) {
        resetProgress(vocabId, 0, null);
    }

    public void resetProgress(int vocabId, Runnable onComplete) {
        resetProgress(vocabId, 0, onComplete);
    }

    /**
     * Pure SRS update logic extracted for unit-testability (no DB access).
     * Intervals (correct answers): 1 -> 3 -> 7 -> 14 -> 30 days (capped at 30d).
     * Wrong answer: demote to LEARNING, nextReview = now + 1 hour.
     */
    public static void applySrsResult(
            com.example.vocabmaster.model.entity.LearningProgressEntity progress,
            boolean isCorrect,
            long now) {
        if (isCorrect) {
            int newCorrect = progress.getCorrectCount() + 1;
            progress.setCorrectCount(newCorrect);
            progress.setStatus(newCorrect >= 2 ? "MASTERED" : "LEARNING");
            long interval = srsIntervalMs(newCorrect);
            progress.setNextReview(now + interval);
        } else {
            progress.setWrongCount(progress.getWrongCount() + 1);
            progress.setStatus("LEARNING");
            progress.setNextReview(now + 3_600_000L);
        }
    }

    /** Returns the SRS review interval in milliseconds for a given correct-answer count. */
    private static long srsIntervalMs(int correctCount) {
        // 1->1d, 2->3d, 3->7d, 4->14d, 5+->30d
        int[] DAYS = {1, 3, 7, 14, 30};
        int idx = Math.min(correctCount - 1, DAYS.length - 1);
        return DAYS[idx] * 86_400_000L;
    }
}
