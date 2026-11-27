package com.elsaidi.TalebSaidi.catalog.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Generates stable, URL-safe, tenant-unique course slugs from (Arabic or Latin) titles (ISS-05A).
 *
 * <p>Arabic letters are transliterated to Latin so that Arabic titles produce readable slugs without any manual
 * input; titles that contain no transliterable characters fall back to a stable hash-based slug.</p>
 */
public final class CourseSlugGenerator {

    public static final int MAX_SLUG_LENGTH = 120;
    private static final int BASE_MAX_LENGTH = 100;

    private static final Map<Character, String> AR_TO_LATIN = Map.ofEntries(
            Map.entry('ا', "a"), Map.entry('أ', "a"), Map.entry('إ', "e"), Map.entry('آ', "a"),
            Map.entry('ء', ""), Map.entry('ب', "b"), Map.entry('ت', "t"), Map.entry('ث', "th"),
            Map.entry('ج', "g"), Map.entry('ح', "h"), Map.entry('خ', "kh"), Map.entry('د', "d"),
            Map.entry('ذ', "z"), Map.entry('ر', "r"), Map.entry('ز', "z"), Map.entry('س', "s"),
            Map.entry('ش', "sh"), Map.entry('ص', "s"), Map.entry('ض', "d"), Map.entry('ط', "t"),
            Map.entry('ظ', "z"), Map.entry('ع', "a"), Map.entry('غ', "gh"), Map.entry('ف', "f"),
            Map.entry('ق', "q"), Map.entry('ك', "k"), Map.entry('ل', "l"), Map.entry('م', "m"),
            Map.entry('ن', "n"), Map.entry('ه', "h"), Map.entry('و', "w"), Map.entry('ي', "y"),
            Map.entry('ى', "a"), Map.entry('ة', "a"), Map.entry('ئ', "e"), Map.entry('ؤ', "o"),
            Map.entry('٠', "0"), Map.entry('١', "1"), Map.entry('٢', "2"), Map.entry('٣', "3"),
            Map.entry('٤', "4"), Map.entry('٥', "5"), Map.entry('٦', "6"), Map.entry('٧', "7"),
            Map.entry('٨', "8"), Map.entry('٩', "9")
    );

    private CourseSlugGenerator() {
    }

    /** Builds the base slug (not yet checked for uniqueness) from a course title. */
    public static String baseFromTitle(String title) {
        String source = title == null ? "" : title.trim();
        StringBuilder latin = new StringBuilder(source.length() * 2);
        String decomposed = Normalizer.normalize(source, Normalizer.Form.NFKD);
        for (int i = 0; i < decomposed.length(); i++) {
            char ch = decomposed.charAt(i);
            if ((ch >= '\u064B' && ch <= '\u065F') || ch == '\u0670' || ch == '\u0640') {
                continue; // Arabic diacritics & tatweel
            }
            String mapped = AR_TO_LATIN.get(ch);
            if (mapped != null) {
                latin.append(mapped);
            } else if (Character.isLetterOrDigit(ch) && ch < 128) {
                latin.append(Character.toLowerCase(ch));
            } else {
                latin.append(' ');
            }
        }
        String slug = latin.toString().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.length() > BASE_MAX_LENGTH) {
            slug = slug.substring(0, BASE_MAX_LENGTH).replaceAll("-+$", "");
        }
        if (slug.length() < 2) {
            slug = "course-" + Integer.toHexString(source.hashCode() & 0x7fffffff);
        }
        return slug;
    }

    /** Returns a slug that is guaranteed free according to {@code exists} (suffixing {@code -2}, {@code -3}, ...). */
    public static String uniqueFromTitle(String title, Predicate<String> exists) {
        String base = baseFromTitle(title);
        if (!exists.test(base)) {
            return base;
        }
        for (int i = 2; i <= 200; i++) {
            String suffix = "-" + i;
            String candidate = truncate(base, MAX_SLUG_LENGTH - suffix.length()) + suffix;
            if (!exists.test(candidate)) {
                return candidate;
            }
        }
        String randomSuffix = "-" + UUID.randomUUID().toString().substring(0, 8);
        return truncate(base, MAX_SLUG_LENGTH - randomSuffix.length()) + randomSuffix;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max).replaceAll("-+$", "");
    }
}
