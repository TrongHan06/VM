package com.example.vocabmaster.model.entity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class QuizQuestionOptions {

    private final List<String> options;
    private final int correctOptionIndex;
    private final String correctAnswer;

    public QuizQuestionOptions(List<String> options, int correctOptionIndex, String correctAnswer) {
        this.options = options != null
                ? Collections.unmodifiableList(new ArrayList<>(options))
                : Collections.emptyList();
        this.correctOptionIndex = correctOptionIndex;
        this.correctAnswer = correctAnswer != null ? correctAnswer : "";
    }

    public List<String> getOptions() {
        return options;
    }

    public int getCorrectOptionIndex() {
        return correctOptionIndex;
    }

    public String getCorrectAnswer() {
        return correctAnswer;
    }
}
