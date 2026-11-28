package com.example.vocabmaster.controller;

import com.example.vocabmaster.model.entity.QuizQuestionOptions;
import com.example.vocabmaster.model.entity.VocabEntity;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PracticeControllerTest {

    private DailyProgressManager dailyProgressManager;

    @Before
    public void setUp() {
        dailyProgressManager = new DailyProgressManager(new InMemorySharedPreferences());
    }

    @Test
    public void generateOptions_filtersNullAndEmptyAndHandlesFewerThanFourWords() {
        VocabEntity v1 = new VocabEntity(1, "Apple", "/ˈæpl/", "Quả táo", null, null, false, false);
        VocabEntity v2 = new VocabEntity(1, "Banana", "/bəˈnɑːnə/", "Quả chuối", null, null, false, false);
        VocabEntity v3NullMeaning = new VocabEntity(1, "NullMeaning", "", null, null, null, false, false);
        VocabEntity v4BlankMeaning = new VocabEntity(1, "BlankMeaning", "", "   ", null, null, false, false);

        PracticeController controller = new PracticeController(
                null, false, null, null, dailyProgressManager,
                Arrays.asList(v1, v2, v3NullMeaning, v4BlankMeaning)
        );

        assertEquals(2, controller.getTotalQuestions());
        for (int i = 0; i < controller.getTotalQuestions(); i++) {
            QuizQuestionOptions qOptions = controller.generateQuizQuestionOptions();
            List<String> options = qOptions.getOptions();
            assertEquals(2, options.size());
            assertTrue(qOptions.getCorrectOptionIndex() >= 0);
            assertEquals(qOptions.getCorrectAnswer(), options.get(qOptions.getCorrectOptionIndex()));
            for (String option : options) {
                assertFalse(option == null || option.trim().isEmpty());
            }
            controller.advanceToNextQuestion();
        }
    }

    @Test
    public void generateOptions_skipsPlaceholderMeaningsStartingWithBracket() {
        VocabEntity valid1 = new VocabEntity(1, "Computer", "/kəmˈpjuːtər/", "Máy tính", null, null, false, false);
        VocabEntity valid2 = new VocabEntity(1, "Keyboard", "/ˈkiːbɔːrd/", "Bàn phím", null, null, false, false);
        VocabEntity valid3 = new VocabEntity(1, "Mouse", "/maʊs/", "Chuột máy tính", null, null, false, false);
        VocabEntity valid4 = new VocabEntity(1, "Screen", "/skriːn/", "Màn hình", null, null, false, false);
        VocabEntity placeholder1 = new VocabEntity(1, "Cloudy", "", "[A1 - tính từ] Từ vựng chủ đề Công nghệ: cloudy", null, null, false, false);
        VocabEntity placeholder2 = new VocabEntity(1, "Happen", "", "  [A1 - động từ] Từ vựng chủ đề Công nghệ: happen", null, null, false, false);

        PracticeController controller = new PracticeController(
                null, false, null, null, dailyProgressManager,
                Arrays.asList(valid1, valid2, valid3, valid4, placeholder1, placeholder2)
        );

        assertEquals(4, controller.getTotalQuestions());
        for (int i = 0; i < controller.getTotalQuestions(); i++) {
            VocabEntity q = controller.getCurrentQuestion();
            assertFalse(q.getMeaning().trim().startsWith("["));
            QuizQuestionOptions qOptions = controller.generateQuizQuestionOptions();
            assertEquals(4, qOptions.getOptions().size());
            for (String option : qOptions.getOptions()) {
                assertFalse(option.trim().startsWith("["));
            }
            controller.advanceToNextQuestion();
        }

        PracticeController onlyPlaceholders = new PracticeController(
                null, false, null, null, dailyProgressManager,
                Arrays.asList(placeholder1, placeholder2)
        );
        assertFalse(onlyPlaceholders.hasQuestions());
    }

    @Test
    public void generateOptions_deduplicatesCaseInsensitiveAndTrimmedAndAlwaysContainsCorrectAnswer() {
        VocabEntity target = new VocabEntity(1, "Apple", "", "  Quả táo ", null, null, false, false);
        VocabEntity dup1 = new VocabEntity(1, "AppleDup", "", "quả táo", null, null, false, false);
        VocabEntity dup2 = new VocabEntity(1, "AppleUpper", "", "QUẢ TÁO  ", null, null, false, false);
        VocabEntity d1 = new VocabEntity(1, "Banana", "", "Quả chuối", null, null, false, false);
        VocabEntity d2 = new VocabEntity(1, "BananaDup", "", "  quả chuối  ", null, null, false, false);
        VocabEntity d3 = new VocabEntity(1, "Orange", "", "Quả cam", null, null, false, false);
        VocabEntity d4 = new VocabEntity(1, "Mango", "", "Quả xoài", null, null, false, false);

        PracticeController controller = new PracticeController(
                null, false, null, null, dailyProgressManager,
                Arrays.asList(target, dup1, dup2, d1, d2, d3, d4)
        );

        for (int i = 0; i < controller.getTotalQuestions(); i++) {
            QuizQuestionOptions qOptions = controller.generateQuizQuestionOptions();
            List<String> options = qOptions.getOptions();
            assertEquals(4, options.size());

            Set<String> seen = new HashSet<>();
            for (String opt : options) {
                assertTrue("Duplicate normalized option: " + opt,
                        seen.add(opt.trim().toLowerCase(Locale.ROOT)));
            }

            int idx = qOptions.getCorrectOptionIndex();
            assertTrue(idx >= 0 && idx < options.size());
            assertEquals(qOptions.getCorrectAnswer(), options.get(idx));
            assertTrue(controller.checkAnswer(idx, qOptions));
            controller.advanceToNextQuestion();
        }
    }

    @Test
    public void generateOptions_prefersSameTopicDistractorsBeforeOtherTopics() {
        VocabEntity target = new VocabEntity(1, "Target", "", "Nghĩa đúng", null, null, false, false);
        target.setId(1);
        VocabEntity same1 = new VocabEntity(1, "Same1", "", "Cùng chủ đề 1", null, null, false, false);
        same1.setId(2);
        VocabEntity same2 = new VocabEntity(1, "Same2", "", "Cùng chủ đề 2", null, null, false, false);
        same2.setId(3);
        VocabEntity same3 = new VocabEntity(1, "Same3", "", "Cùng chủ đề 3", null, null, false, false);
        same3.setId(4);
        VocabEntity other1 = new VocabEntity(2, "Other1", "", "Khác chủ đề 1", null, null, false, false);
        other1.setId(5);
        VocabEntity other2 = new VocabEntity(2, "Other2", "", "Khác chủ đề 2", null, null, false, false);
        other2.setId(6);

        PracticeController controller = new PracticeController(
                null, false, null, null, dailyProgressManager,
                Arrays.asList(target, same1, same2, same3, other1, other2)
        );

        // Advance until current question is Target
        while (controller.getCurrentQuestion() != null && controller.getCurrentQuestion().getId() != 1) {
            controller.advanceToNextQuestion();
        }
        QuizQuestionOptions qOptions = controller.generateQuizQuestionOptions();
        List<String> options = qOptions.getOptions();
        assertEquals(4, options.size());
        assertTrue(options.contains("Nghĩa đúng"));
        assertTrue(options.contains("Cùng chủ đề 1"));
        assertTrue(options.contains("Cùng chủ đề 2"));
        assertTrue(options.contains("Cùng chủ đề 3"));
    }

    @Test
    public void checkAnswer_handlesNullSelectedAnswerAndTrimmedCaseInsensitiveMatch() {
        VocabEntity nullMeaningWord = new VocabEntity(1, "Mystery", "", null, null, null, false, false);
        PracticeController nullController = new PracticeController(
                null, false, null, null, dailyProgressManager,
                Collections.singletonList(nullMeaningWord)
        );
        assertFalse(nullController.hasQuestions());
        assertFalse(nullController.checkAnswer(null));
        assertFalse(nullController.checkAnswer("Bất kỳ"));

        VocabEntity validWord = new VocabEntity(1, "Book", "/bʊk/", "  Quyển sách ", null, null, false, false);
        PracticeController validController = new PracticeController(
                null, false, null, null, dailyProgressManager,
                Collections.singletonList(validWord)
        );
        assertFalse(validController.checkAnswer(null));
        assertTrue(validController.checkAnswer("quyển sách"));
        assertEquals(1, validController.getCorrectAnswersCount());
    }

    @Test
    public void sessionCap_truncatesTo10AndDoesNotMutateOriginalList() {
        List<VocabEntity> largeList = new ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            VocabEntity v = new VocabEntity(1, "Word" + i, "", "Nghĩa " + i, null, null, false, false);
            v.setId(i);
            largeList.add(v);
        }
        PracticeController practice = new PracticeController(
                null, false, null, null, dailyProgressManager, largeList
        );
        assertEquals(10, practice.getTotalQuestions());
        assertEquals(25, largeList.size());

        PracticeController exam = new PracticeController(
                null, true, null, null, dailyProgressManager, largeList
        );
        assertEquals(20, exam.getTotalQuestions());
    }

    @Test
    public void finishSession_isIdempotentAndIncrementsQuizCountOnlyOnce() {
        VocabEntity v1 = new VocabEntity(1, "Book", "/bʊk/", "Quyển sách", null, null, false, false);
        PracticeController controller = new PracticeController(
                null, false, null, null, dailyProgressManager,
                Collections.singletonList(v1)
        );

        controller.advanceToNextQuestion();
        controller.finishSession();
        controller.finishSession();
        controller.advanceToNextQuestion();

        assertEquals(1, dailyProgressManager.getTotalQuizCompleted());
    }

    @Test
    public void sessionTitle_isPreservedAndPassedCorrectly() {
        VocabEntity v1 = new VocabEntity(1, "Book", "/bʊk/", "Quyển sách", null, null, false, false);
        PracticeController srsController = new PracticeController(
                null, false, null, null, dailyProgressManager,
                Collections.singletonList(v1), "Ôn tập ngắt quãng (SRS)"
        );
        assertEquals("Ôn tập ngắt quãng (SRS)", srsController.getSessionTitle());

        PracticeController retryController = srsController.createRetryController();
        assertEquals("Ôn tập ngắt quãng (SRS)", retryController.getSessionTitle());
    }
}
