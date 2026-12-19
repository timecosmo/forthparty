package forthparty;

import java.util.Locale;

/** String matching for marker search. Ignores spaces and case, and supports Hangul initial-consonant (chosung) search. */
final class Search {
    private Search() {}

    static boolean matches(String text, String query) {
        String q = norm(query);
        if (q.isEmpty()) return false;
        String t = norm(text);
        if (t.contains(q)) return true;
        return q.chars().allMatch(Search::isJamo) && chosung(t).contains(q);
    }

    private static String norm(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isWhitespace(c)) sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    private static final char[] CHO = "\u3131\u3132\u3134\u3137\u3138\u3139\u3141\u3142\u3143\u3145\u3146\u3147\u3148\u3149\u314A\u314B\u314C\u314D\u314E".toCharArray();

    private static String chosung(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (c >= 0xAC00 && c <= 0xD7A3) sb.append(CHO[(c - 0xAC00) / (21 * 28)]);
            else sb.append(c);
        }
        return sb.toString();
    }

    private static boolean isJamo(int c) { return c >= 0x3131 && c <= 0x314E; }
}
