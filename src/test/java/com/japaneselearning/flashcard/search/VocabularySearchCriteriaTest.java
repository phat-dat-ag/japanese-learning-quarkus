package com.japaneselearning.flashcard.search;

import com.japaneselearning.common.exception.ValidationException;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VocabularySearchCriteriaTest {
    private VocabularySearchCriteria criteria(String keyword) {
        return new VocabularySearchCriteria(keyword, null, null, 0, 20);
    }

    @Test
    public void countsCodePointsAfterTrimmingAndPreservesInternalPunctuation() {
        String keyword = "𠮷".repeat(100);

        assertEquals(keyword, criteria("　" + keyword + " ").keyword());
        assertThrows(ValidationException.class, () -> criteria(keyword + "あ"));
        assertNull(criteria(" 　\t").keyword());
        assertEquals("あ ・ い", criteria(" あ ・ い ").keyword());
    }

    @Test
    public void rejectsOverflowBeforeBuildingPage() {
        assertThrows(
                ValidationException.class,
                () -> new VocabularySearchCriteria(null, null, null, Integer.MAX_VALUE, 2)
        );
    }

    @Test
    public void keepsUserPatternsLiteral() {
        for (String term : List.of(".*", "%_", "\\E", "[字]", "(?i)", "' or 1=1")) {
            var pattern = Pattern.compile(JapaneseSearchNormalizer.pattern(term));

            assertTrue(pattern.matcher(term).matches());
            assertFalse(pattern.matcher("学校").find());
        }
    }

    @Test
    public void preservesJapaneseDistinctionsInBothDirections() {
        var pattern = Pattern.compile(JapaneseSearchNormalizer.pattern("ｶﾞｯｺｳ"));

        assertTrue(pattern.matcher("か\u3099っこう").matches());
        assertTrue(pattern.matcher("ガッコウ").matches());
        assertFalse(pattern.matcher("がつこう").matches());
        assertFalse(pattern.matcher("かっこう").matches());
        assertFalse(pattern.matcher("がっこー").matches());

        var unvoiced = Pattern.compile(JapaneseSearchNormalizer.pattern("は"));

        assertFalse(unvoiced.matcher("は\u309a").find());
        assertFalse(unvoiced.matcher("ﾊﾟ").find());
    }
}
