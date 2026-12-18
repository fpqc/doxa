package io.github.fpqc.doxa.epubreader;

import java.util.Set;
import java.util.regex.Pattern;

/** Experimental English-only filter for ICU standard sentence candidates.
 * Inspect bounded context in the original UTF-16 string. Never manufacture a boundary.
 */
public final class EnglishBoundaryVeto {
    private EnglishBoundaryVeto() {}

    private static final Set<String> TITLES = Set.of(
        "Mr", "Mrs", "Ms", "Dr", "Prof", "Rev", "Hon", "Rt", "St", "Messrs", "Mme", "Mlle",
        "Capt", "Sgt", "Lt", "Lieut", "Gen", "Col", "Maj", "Brig", "Cmdr", "Adm", "Gov", "Sen", "Rep"
    );
    private static final Set<String> REFERENCES = Set.of(
        "vol", "ch", "sec", "pt", "fig", "no", "art", "p", "pp"
    );
    private static final Pattern NUMBER = Pattern.compile("(?:[0-9]+|[IVXLCDM]+)\\b");
    private static final Pattern INITIALS = Pattern.compile("(?:\\p{Lu}\\.)+");
    private static final Pattern ATTRIBUTION = Pattern.compile(
        "(?:he|she|they|we|you|it|said|asked|cried|replied|whispered|shouted|answered|murmured|"
            + "called|exclaimed|yelled|demanded|added|continued)\\b"
    );

    public static boolean keep(String text, int next) {
        if (next <= 0 || next >= text.length()) return true;
        int end = next;
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) end--;
        if (end == 0 || end == next) return true;
        int limit = Math.min(text.length(), next + 32);
        char last = text.charAt(end - 1);
        if ("”’»\"'".indexOf(last) >= 0 && end >= 2 && "!?".indexOf(text.charAt(end - 2)) >= 0) {
            return !ATTRIBUTION.matcher(text).region(next, limit).lookingAt();
        }
        if (last != '.') return true;
        int start = end - 1;
        while (start > 0 && (Character.isLetter(text.charAt(start - 1)) || text.charAt(start - 1) == '.')) {
            if (end - start >= 16) return true;
            start--;
        }
        String word = text.substring(start, end - 1);
        if (word.equalsIgnoreCase("e.g") || word.equalsIgnoreCase("i.e")) return false;
        if (REFERENCES.contains(word.toLowerCase(java.util.Locale.ROOT))
                && NUMBER.matcher(text).region(next, limit).lookingAt()) return false;
        if (!Character.isUpperCase(text.codePointAt(next))) return true;
        // A capitalized short word can be a complete name (Dan, May, Howe).
        // Only suppress recognized titles and initials, never all short words.
        return !TITLES.contains(word) && !INITIALS.matcher(text).region(start, end).matches();
    }
}
