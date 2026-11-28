package com.example.vocabmaster.model.entity;

import com.example.vocabmaster.R;
import com.example.vocabmaster.controller.TopicController;
import com.example.vocabmaster.view.helper.TopicIconHelper;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Kiểm thử cột is_custom (isCustom), bảo vệ xóa từ có sẵn (id = 500, isCustom = false)
 * và ánh xạ icon 6 chủ đề từ vựng trong TopicIconHelper.
 */
public class VocabEntityCustomFlagTest {

    @Test
    public void builtInWordWithHighId_isNotCustomAndCannotBeDeleted() {
        VocabEntity vocab = new VocabEntity(
                1, "Algorithm", "/ˈælɡərɪðəm/", "Thuật toán",
                "This algorithm is fast.", "Thuật toán này nhanh.",
                false, false
        );
        vocab.setId(500);
        vocab.setCustom(false);

        assertFalse(vocab.isCustom());
        assertFalse(TopicController.canDeleteVocab(vocab));
    }

    @Test
    public void setCustomTrue_marksVocabAsCustomAndAllowsDeletionRegardlessOfId() {
        VocabEntity vocab = new VocabEntity(
                1, "Refactor", "/ˌriːˈfæktər/", "Tái cấu trúc mã",
                "We refactored the controller.", "Chúng tôi đã tái cấu trúc controller.",
                false, false
        );
        vocab.setId(12);
        vocab.setCustom(true);

        assertTrue(vocab.isCustom());
        assertTrue(TopicController.canDeleteVocab(vocab));
    }

    @Test
    public void setCustomFalse_unmarksCustomFlagAndBlocksDeletion() {
        VocabEntity vocab = new VocabEntity(
                2, "Migration", "/maɪˈɡreɪʃn/", "Di trú dữ liệu",
                null, null, false, false
        );
        vocab.setCustom(true);
        assertTrue(vocab.isCustom());
        assertTrue(TopicController.canDeleteVocab(vocab));

        vocab.setCustom(false);
        assertFalse(vocab.isCustom());
        assertFalse(TopicController.canDeleteVocab(vocab));
        assertFalse(TopicController.canDeleteVocab(null));
    }

    @Test
    public void topicIconHelper_resolvesAllSixDatabaseTopicsWhenIconResIdIsZero() {
        assertEquals(R.drawable.ic_tech, TopicIconHelper.resolveIconResId(new TopicEntity("Công nghệ", "", 0, 267, 0)));
        assertEquals(R.drawable.ic_dulich, TopicIconHelper.resolveIconResId(new TopicEntity("Du lịch", "", 0, 267, 0)));
        assertEquals(R.drawable.ic_doan, TopicIconHelper.resolveIconResId(new TopicEntity("Đồ ăn", "", 0, 267, 0)));
        assertEquals(R.drawable.ic_congviec, TopicIconHelper.resolveIconResId(new TopicEntity("Công việc", "", 0, 267, 0)));
        assertEquals(R.drawable.ic_school, TopicIconHelper.resolveIconResId(new TopicEntity("Trường học", "", 0, 267, 0)));
        assertEquals(R.drawable.ic_family, TopicIconHelper.resolveIconResId(new TopicEntity("Gia đình", "", 0, 265, 0)));
    }

    @Test
    public void duplicateCheckInSameTopic_rejectsCaseAndWhitespaceDuplicatesButAllowsDifferentTopics() {
        VocabEntity existing = new VocabEntity(1, "Algorithm", "", "Thuật toán", null, null, false, false);
        assertTrue(TopicController.containsDuplicateInTopic(Collections.singletonList(existing), 1, "  algorithm "));
        assertFalse(TopicController.containsDuplicateInTopic(Collections.singletonList(existing), 2, "algorithm"));
        assertFalse(TopicController.containsDuplicateInTopic(Collections.singletonList(existing), 1, "Database"));
    }
}
