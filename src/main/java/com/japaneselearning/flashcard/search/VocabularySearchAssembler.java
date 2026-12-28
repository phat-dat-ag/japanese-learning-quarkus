package com.japaneselearning.flashcard.search;

import com.japaneselearning.flashcard.search.VocabularySearchItemResponse.Lesson;
import com.japaneselearning.flashcard.search.VocabularySearchItemResponse.Level;
import com.japaneselearning.flashcard.search.VocabularySearchItemResponse.Part;

import io.vertx.mutiny.sqlclient.Row;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class VocabularySearchAssembler {
    private final long id;
    private final String word;
    private final List<Part> parts = new ArrayList<>();
    private final List<Level> levels = new ArrayList<>();
    private final List<Lesson> lessons = new ArrayList<>();
    private String reading;
    private String matched;
    private String meaning;
    private int bestScore = 3;

    VocabularySearchAssembler(Row row) {
        id = row.getLong("id");
        word = row.getString("word");
    }

    public void accept(Row row, VocabularySearchCriteria criteria) {
        String label = row.getString("label");
        String code = row.getString("code");

        switch (row.getString("kind")) {
            case "reading" -> addReading(label, row.getInteger("score"));
            case "meaning" -> {
                if (meaning == null) {
                    meaning = label;
                }
            }
            case "part" -> parts.add(new Part(code, label));
            case "level" -> levels.add(new Level(code, label));
            case "lesson" -> {
                long lessonId = row.getLong("ref");
                boolean selected = (criteria.level() == null || criteria.level().equals(code))
                        && (criteria.lessonId() == null || criteria.lessonId() == lessonId);
                int number = row.getInteger("number_value");
                lessons.add(new Lesson(lessonId, code, number, label, selected));
            }
            default -> throw new IllegalStateException("Unknown vocabulary metadata");
        }
    }

    private void addReading(String value, int score) {
        if (reading == null) {
            reading = value;
        }

        if (score < bestScore) {
            bestScore = score;
            matched = value;
        }
    }

    public VocabularySearchItemResponse build() {
        return new VocabularySearchItemResponse(
                id,
                word,
                reading,
                Objects.equals(reading, matched) ? null : matched,
                meaning,
                parts,
                levels,
                lessons
        );
    }
}
