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
