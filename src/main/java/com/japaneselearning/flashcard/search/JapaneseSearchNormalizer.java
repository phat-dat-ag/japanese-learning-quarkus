package com.japaneselearning.flashcard.search;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static java.text.Normalizer.Form.NFC;
import static java.text.Normalizer.Form.NFD;
import static java.text.Normalizer.Form.NFKC;

/**
 * Generate literal ICU alternatives for kana only. MySQL's default
 * accent-insensitive comparison conflates small kana and voiced forms.
 */
final class JapaneseSearchNormalizer {
    private static final Pattern HALF_WIDTH = Pattern.compile("[ｦ-ﾟ]+");
    private static final Map<String, String> WIDTH_FORMS = widthForms();

    private JapaneseSearchNormalizer() {
    }

    private static Map<String, String> widthForms() {
        Map<String, String> forms = new HashMap<>();

        for (char value = 'ｦ'; value <= 'ﾟ'; value++) {
            String half = String.valueOf(value);

            forms.put(Normalizer.normalize(half, NFKC), half);
        }

        return Map.copyOf(forms);
    }

    private static String normalize(String text) {
        String wide = HALF_WIDTH.matcher(text)
                .replaceAll(match -> Normalizer.normalize(match.group(), NFKC));

        return Normalizer.normalize(wide, NFC);
    }

    private static String alternateKana(int point) {
        if (point >= 'ぁ' && point <= 'ゖ') {
            return Character.toString(point + ('ァ' - 'ぁ'));
        }

        if (point >= 'ァ' && point <= 'ヶ') {
            return Character.toString(point - ('ァ' - 'ぁ'));
        }

        return Character.toString(point);
    }

    private static String literal(String value) {
        return Pattern.quote(value);
    }

    private static String variants(int point) {
        String original = Character.toString(point);
        Set<String> choices = new LinkedHashSet<>();

        for (String form : List.of(original, alternateKana(point))) {
            choices.add(literal(form));

            String base = Normalizer.normalize(form, NFD);

            choices.add(literal(base));

            if (point >= 'ぁ' && point <= 'ヿ') {
                StringBuilder half = new StringBuilder();

                base.codePoints()
                        .mapToObj(Character::toString)
                        .forEach(part -> half.append(WIDTH_FORMS.getOrDefault(part, part)));

                choices.add(literal(half.toString()));
            }
        }

        String expression = "(?:" + String.join("|", choices) + ")";

        if (point >= 'ぁ' && point <= 'ヿ') {
            return expression + "(?![゙゚ﾞﾟ])";
        }

        return expression;
    }

    public static String pattern(String keyword) {
        StringBuilder pattern = new StringBuilder();

        normalize(keyword).codePoints()
                .mapToObj(JapaneseSearchNormalizer::variants)
                .forEach(pattern::append);

        return pattern.toString();
    }
}
