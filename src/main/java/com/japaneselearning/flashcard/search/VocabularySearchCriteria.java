package com.japaneselearning.flashcard.search;

import com.japaneselearning.flashcard.service.FlashcardValidation;

import java.util.Locale;

public record VocabularySearchCriteria(
        String keyword,
        String level,
        Long lessonId,
        int page,
        int size
) {
    private static final int MAX_KEYWORD = 100;

    public VocabularySearchCriteria {
        FlashcardValidation.pagination(page, size);

        if (lessonId != null && lessonId <= 0) {
            throw FlashcardValidation.invalid(
                    "lessonId", "Lesson ID must be positive"
            );
        }

        if (level != null) {
            level = level.strip().toUpperCase(Locale.ROOT);
        }

        keyword = keyword == null || keyword.isBlank() ? null : keyword.strip();

        if (keyword != null && keyword.codePointCount(0, keyword.length()) > MAX_KEYWORD) {
            throw FlashcardValidation.invalid("keyword", "Maximum length is 100 characters");
        }
    }
}
