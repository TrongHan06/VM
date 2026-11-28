package com.example.vocabmaster.view.helper;

import com.example.vocabmaster.R;
import com.example.vocabmaster.model.entity.TopicEntity;

import java.util.Locale;

public class TopicIconHelper {

    public static int resolveIconResId(TopicEntity topic) {
        if (topic == null) {
            return R.drawable.ic_home;
        }
        return topic.getIconResId();
    }

    public static int resolveIconResId(int iconResId, String title) {
        if (iconResId != 0) {
            return iconResId;
        }
        if (title != null) {
            String lower = title.trim().toLowerCase(Locale.ROOT);
            if (lower.contains("công nghệ") || lower.contains("tech")) return R.drawable.ic_tech;
            if (lower.contains("du lịch") || lower.contains("travel")) return R.drawable.ic_dulich;
            if (lower.contains("đồ ăn") || lower.contains("food")) return R.drawable.ic_doan;
            if (lower.contains("công việc") || lower.contains("work")) return R.drawable.ic_congviec;
            if (lower.contains("trường học") || lower.contains("học tập") || lower.contains("school")) return R.drawable.ic_school;
            if (lower.contains("gia đình") || lower.contains("family")) return R.drawable.ic_family;
        }
        return R.drawable.ic_home;
    }
}
