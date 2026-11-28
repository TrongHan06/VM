package com.example.vocabmaster.controller;

import android.util.Log;

import com.example.vocabmaster.model.entity.QuizQuestionOptions;
import com.example.vocabmaster.model.entity.TopicEntity;
import com.example.vocabmaster.model.entity.VocabEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Controller điều phối luồng làm bài tập trắc nghiệm / kiểm tra từ vựng.
 * Quản lý danh sách câu hỏi, sinh ngẫu nhiên 4 đáp án A/B/C/D, kiểm tra kết quả và ghi nhận điểm số.
 */
public class PracticeController {

    private static final String TAG = "PracticeController";

    private final TopicEntity topic;
    private final boolean isExam;
    private final TopicController topicController;
    private final LearningProgressController learningProgressController;
    private final DailyProgressManager dailyProgressManager;
    private final List<VocabEntity> customVocabs;
    private final List<VocabEntity> sessionVocabs;
    private final List<VocabEntity> allVocabs;
    private final String sessionTitle;
    private int questionIndex = 0;
    private int correctAnswersCount = 0;
    private boolean sessionFinished = false;
    private QuizQuestionOptions currentQuestionOptions;

    /**
     * Khởi tạo PracticeController theo chủ đề hoặc bài kiểm tra tổng hợp.
     */
    public PracticeController(TopicEntity topic, boolean isExam, TopicController topicController, LearningProgressController learningProgressController, DailyProgressManager dailyProgressManager) {
        this(topic, isExam, topicController, learningProgressController, dailyProgressManager, null, null);
    }

    /**
     * Khởi tạo PracticeController với danh sách từ vựng tùy chỉnh (ví dụ: từ vựng SRS, từ vựng hay sai).
     */
    public PracticeController(TopicEntity topic, boolean isExam, TopicController topicController, LearningProgressController learningProgressController, DailyProgressManager dailyProgressManager, List<VocabEntity> customVocabs) {
        this(topic, isExam, topicController, learningProgressController, dailyProgressManager, customVocabs, null);
    }

    /**
     * Khởi tạo PracticeController với danh sách từ vựng tùy chỉnh và tiêu đề phiên thi tùy chọn.
     */
    public PracticeController(TopicEntity topic, boolean isExam, TopicController topicController, LearningProgressController learningProgressController, DailyProgressManager dailyProgressManager, List<VocabEntity> customVocabs, String sessionTitle) {
        this.topic = topic;
        this.isExam = isExam;
        this.topicController = topicController;
        this.learningProgressController = learningProgressController;
        this.dailyProgressManager = dailyProgressManager;
        this.customVocabs = customVocabs;
        this.sessionTitle = sessionTitle;
        this.allVocabs = topicController != null
                ? topicController.getAllVocabs()
                : (customVocabs != null ? new ArrayList<>(customVocabs) : new ArrayList<>());

        List<VocabEntity> rawVocabs;
        if (customVocabs != null && !customVocabs.isEmpty()) {
            rawVocabs = customVocabs;
        } else if (topic != null && topicController != null) {
            rawVocabs = topicController.getVocabsForTopic(topic.getTitle());
        } else {
            rawVocabs = allVocabs;
        }

        int placeholderSkippedCount = 0;
        List<VocabEntity> filtered = new ArrayList<>();
        if (isExam) {
            for (VocabEntity v : rawVocabs) {
                if (v == null) continue;
                if (!isValidMeaning(v.getMeaning())) {
                    if (isPlaceholderMeaning(v.getMeaning())) {
                        placeholderSkippedCount++;
                    }
                    continue;
                }
                if (v.isLearned()) {
                    filtered.add(v);
                }
            }
            if (filtered.isEmpty()) {
                for (VocabEntity v : rawVocabs) {
                    if (v != null && isValidMeaning(v.getMeaning())) {
                        filtered.add(v);
                    }
                }
            }
        } else {
            for (VocabEntity v : rawVocabs) {
                if (v == null) continue;
                if (!isValidMeaning(v.getMeaning())) {
                    if (isPlaceholderMeaning(v.getMeaning())) {
                        placeholderSkippedCount++;
                    }
                    continue;
                }
                filtered.add(v);
            }
        }

        if (placeholderSkippedCount > 0) {
            safeLogWarning("Skipped " + placeholderSkippedCount
                    + " vocab(s) with placeholder '[' meaning; please update placeholder meanings in vocabulary_app.db.");
        }

        Collections.shuffle(filtered);
        int maxQuestions = isExam ? 20 : 10;
        if (filtered.size() > maxQuestions) {
            filtered = new ArrayList<>(filtered.subList(0, maxQuestions));
        }
        this.sessionVocabs = filtered;
    }

    public static boolean isPlaceholderMeaning(String meaning) {
        return meaning != null && meaning.trim().startsWith("[");
    }

    public static boolean isValidMeaning(String meaning) {
        if (meaning == null) return false;
        String trimmed = meaning.trim();
        return !trimmed.isEmpty() && !trimmed.startsWith("[");
    }

    private static void safeLogWarning(String message) {
        try {
            Log.w(TAG, message);
        } catch (Throwable ignored) {
            // Ignored in pure JVM unit tests where android.util.Log is not mocked
        }
    }

    /**
     * Tạo một PracticeController mới cho việc làm lại (Retry) với giữ nguyên danh sách từ vựng ban đầu.
     */
    public PracticeController createRetryController() {
        List<VocabEntity> retrySource = customVocabs != null
                ? customVocabs
                : (topicController == null ? sessionVocabs : null);
        return new PracticeController(topic, isExam, topicController, learningProgressController, dailyProgressManager, retrySource, sessionTitle);
    }

    /**
     * Kiểm tra phiên kiểm tra có câu hỏi hay không.
     */
    public boolean hasQuestions() {
        return sessionVocabs != null && !sessionVocabs.isEmpty();
    }

    /**
     * Kiểm tra phiên kiểm tra đã hoàn thành tất cả câu hỏi chưa.
     */
    public boolean isSessionCompleted() {
        return sessionVocabs == null || sessionVocabs.isEmpty() || questionIndex >= sessionVocabs.size();
    }

    /**
     * Lấy thực thể từ vựng của câu hỏi hiện tại.
     */
    public VocabEntity getCurrentQuestion() {
        if (!isSessionCompleted()) {
            return sessionVocabs.get(questionIndex);
        }
        return null;
    }

    /**
     * Tạo ngẫu nhiên 4 đáp án trắc nghiệm A/B/C/D kèm chỉ số đáp án đúng và chuỗi đáp án đã chuẩn hóa.
     */
    public QuizQuestionOptions generateQuizQuestionOptions() {
        VocabEntity current = getCurrentQuestion();
        if (current == null || !isValidMeaning(current.getMeaning())) {
            currentQuestionOptions = new QuizQuestionOptions(Collections.emptyList(), -1, "");
            return currentQuestionOptions;
        }

        String correctAnswer = current.getMeaning().trim();
        String normalizedCorrect = correctAnswer.toLowerCase(Locale.ROOT);

        List<String> options = new ArrayList<>();
        options.add(correctAnswer);

        Set<String> usedNormalizedMeanings = new HashSet<>();
        usedNormalizedMeanings.add(normalizedCorrect);

        List<String> sameTopicDistractors = new ArrayList<>();
        List<String> otherTopicDistractors = new ArrayList<>();

        if (allVocabs != null) {
            for (VocabEntity v : allVocabs) {
                if (v == null || v == current) continue;
                if (v.getId() != 0 && current.getId() != 0 && v.getId() == current.getId()) continue;
                if (!isValidMeaning(v.getMeaning())) continue;

                String candidateMeaning = v.getMeaning().trim();
                String normalized = candidateMeaning.toLowerCase(Locale.ROOT);
                if (usedNormalizedMeanings.contains(normalized)) continue;

                if (v.getTopicId() == current.getTopicId()) {
                    sameTopicDistractors.add(candidateMeaning);
                } else {
                    otherTopicDistractors.add(candidateMeaning);
                }
            }
        }

        Collections.shuffle(sameTopicDistractors);
        Collections.shuffle(otherTopicDistractors);

        List<String> pool = new ArrayList<>(sameTopicDistractors.size() + otherTopicDistractors.size());
        pool.addAll(sameTopicDistractors);
        pool.addAll(otherTopicDistractors);

        for (String distractor : pool) {
            if (options.size() >= 4) break;
            String normalized = distractor.toLowerCase(Locale.ROOT);
            if (usedNormalizedMeanings.add(normalized)) {
                options.add(distractor);
            }
        }

        Collections.shuffle(options);
        int correctOptionIndex = -1;
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).equalsIgnoreCase(correctAnswer)) {
                correctOptionIndex = i;
                break;
            }
        }

        currentQuestionOptions = new QuizQuestionOptions(options, correctOptionIndex, correctAnswer);
        return currentQuestionOptions;
    }

    /**
     * Tạo ngẫu nhiên 4 đáp án trắc nghiệm A/B/C/D (1 đáp án đúng + 3 đáp án sai xáo trộn).
     */
    public List<String> generateOptionsForCurrentQuestion() {
        return new ArrayList<>(generateQuizQuestionOptions().getOptions());
    }

    public QuizQuestionOptions getCurrentQuestionOptions() {
        return currentQuestionOptions;
    }

    /**
     * Kiểm tra đáp án theo vị trí thẻ chọn so với QuizQuestionOptions đã sinh.
     */
    public boolean checkAnswer(int selectedOptionIndex, QuizQuestionOptions questionOptions) {
        VocabEntity current = getCurrentQuestion();
        if (current == null || questionOptions == null) return false;

        boolean isCorrect = selectedOptionIndex >= 0
                && selectedOptionIndex == questionOptions.getCorrectOptionIndex();
        if (!isCorrect && selectedOptionIndex >= 0 && selectedOptionIndex < questionOptions.getOptions().size()) {
            String selectedText = questionOptions.getOptions().get(selectedOptionIndex);
            isCorrect = current.getMeaning() != null
                    && selectedText != null
                    && current.getMeaning().trim().equalsIgnoreCase(selectedText.trim());
        }

        recordAnswerResult(current, isCorrect);
        return isCorrect;
    }

    /**
     * Kiểm tra đáp án người dùng chọn đúng hay sai và lưu vết kết quả vào DB.
     */
    public boolean checkAnswer(String selectedAnswer) {
        VocabEntity current = getCurrentQuestion();
        if (current == null) return false;

        String correctAnswer = current.getMeaning();
        boolean isCorrect = correctAnswer != null
                && !correctAnswer.trim().isEmpty()
                && selectedAnswer != null
                && correctAnswer.trim().equalsIgnoreCase(selectedAnswer.trim());

        recordAnswerResult(current, isCorrect);
        return isCorrect;
    }

    private void recordAnswerResult(VocabEntity current, boolean isCorrect) {
        if (isCorrect) {
            correctAnswersCount++;
        }
        if (learningProgressController != null) {
            learningProgressController.recordAnswer(current.getId(), current.getTopicId(), isCorrect, dailyProgressManager);
        }
    }

    /**
     * Tăng vị trí câu hỏi sang câu tiếp theo. Tự động kết thúc bài thi nếu làm xong câu cuối.
     */
    public void advanceToNextQuestion() {
        questionIndex++;
        currentQuestionOptions = null;
        if (isSessionCompleted()) {
            finishSession();
        }
    }

    /**
     * Kết thúc phiên học: lưu bài quiz và kết quả làm bài vào Room DB, tăng bộ đếm bài làm.
     */
    public void finishSession() {
        if (sessionFinished) {
            return;
        }
        sessionFinished = true;
        if (topicController != null && getTotalQuestions() > 0) {
            int score = (correctAnswersCount * 100) / getTotalQuestions();
            Integer topicId = (topic != null && topic.getId() > 0) ? topic.getId() : null;
            String name = (sessionTitle != null && !sessionTitle.trim().isEmpty())
                    ? sessionTitle.trim()
                    : (isExam ? "Kiểm tra tổng hợp" : ("Ôn tập " + (topic != null ? topic.getTitle() : "tổng hợp")));
            topicController.saveQuizResult(name, topicId, getTotalQuestions(), score, correctAnswersCount);
        }
        if (dailyProgressManager != null) {
            dailyProgressManager.incrementQuizCompleted();
            FirebaseSyncController.getInstance().pushDailySettings(dailyProgressManager);
        }
    }

    public String getSessionTitle() {
        return sessionTitle;
    }

    /**
     * Kiểm tra câu hỏi hiện tại có phải câu cuối cùng không.
     */
    public boolean isLastQuestion() {
        return sessionVocabs != null && questionIndex == sessionVocabs.size() - 1;
    }

    public TopicEntity getTopic() {
        return topic;
    }

    public boolean isExam() {
        return isExam;
    }

    public List<VocabEntity> getCustomVocabs() {
        return customVocabs;
    }

    public int getQuestionIndex() {
        return questionIndex;
    }

    public int getTotalQuestions() {
        return sessionVocabs != null ? sessionVocabs.size() : 0;
    }

    public int getCorrectAnswersCount() {
        return correctAnswersCount;
    }
}
