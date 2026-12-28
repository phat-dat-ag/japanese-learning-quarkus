package com.japaneselearning.flashcard.search;

import java.util.List;

public record VocabularySearchItemResponse(
        long id,
        String word,
        String reading,
        String matchedReading,
        String meaningVi,
        List<Part> partsOfSpeech,
        List<Level> levels,
        List<Lesson> lessons
) {
    public record Part(String code, String nameVi) {
    }

    public record Level(String code, String name) {
    }

    public record Lesson(
            long lessonId,
            String levelCode,
            int lessonNumber,
            String title,
            boolean matchesFilter
    ) {
    }
}
