package com.ar.watermarkcamera;

/** Makes Arabic search forgiving: hamza, taa marbuta, vowel marks and digit shapes do not matter. */
final class Words {
    private Words() { }

    static String plain(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u064B' && c <= '\u065F' || c == '\u0670' || c == '\u0640'
                    || c >= '\u200B' && c <= '\u200F') continue;
            if (c == 'أ' || c == 'إ' || c == 'آ' || c == 'ٱ') c = 'ا';
            else if (c == 'ة') c = 'ه';
            else if (c == 'ى' || c == 'ئ') c = 'ي';
            else if (c == 'ؤ') c = 'و';
            else if (Character.isDigit(c)) c = (char) ('0' + Character.digit(c, 10));
            b.append(Character.toLowerCase(c));
        }
        return b.toString();
    }

    /** The next run of spaces that has a digit on both sides, as {start, end}, or null. A new line is not a space here. */
    static int[] gap(CharSequence s, int from) {
        for (int i = Math.max(1, from); i < s.length(); i++) {
            if (!space(s.charAt(i)) || !Character.isDigit(s.charAt(i - 1))) continue;
            int end = i;
            while (end < s.length() && space(s.charAt(end))) end++;
            if (end < s.length() && Character.isDigit(s.charAt(end))) return new int[]{i, end};
            i = end;
        }
        return null;
    }

    /** Spaces, and the invisible direction marks some keyboards add around numbers. */
    private static boolean space(char c) {
        return c == ' ' || c == '\t' || c == '\u00A0' || c == '\u202F' || c >= '\u2000' && c <= '\u200F' || c >= '\u2066' && c <= '\u2069';
    }

    /** "1 2 3" becomes "123"; everything else stays as it is. */
    static String joinDigits(String s) {
        StringBuilder b = new StringBuilder(s);
        for (int[] g = gap(b, 0); g != null; g = gap(b, g[0])) b.delete(g[0], g[1]);
        return b.toString();
    }

    /** The words with the number on its own line under them, as shared and as printed in the files. */
    static String withNumber(String text, String number) {
        return text.isEmpty() ? number : number.isEmpty() ? text : text + "\n" + number;
    }

    /** True when every word of the query appears somewhere in the text, in any order. */
    static boolean match(String plainText, String query) {
        boolean any = false;
        for (String w : plain(query).trim().split("\\s+")) {
            if (w.isEmpty()) continue;
            any = true;
            if (!plainText.contains(w)) return false;
        }
        return any;
    }
}
