package com.sondurukedella.common.validation;

// The loose "something@something.something" check the frontend forms use, written as plain loops.
// The old regexes did the same thing but could backtrack badly on long input (Sonar S8786).
public final class EmailShape {

    private EmailShape() {
    }

    // was [^\s@]+@[^\s@]+\.[^\s@]+ : exactly one @
    public static boolean withOneAtSign(String value) {
        int at = value.indexOf('@');
        return at > 0 && value.indexOf('@', at + 1) < 0 && check(value, at);
    }

    // was \S+@\S+\.\S+ : the parts may contain more @ signs
    public static boolean withAnyAtSigns(String value) {
        return check(value, value.indexOf('@', 1));
    }

    private static boolean check(String value, int at) {
        if (at < 1 || hasWhitespace(value)) {
            return false;
        }
        // after the @ there has to be "x.y": a dot with at least one character on each side
        int dot = value.indexOf('.', at + 2);
        return dot > 0 && dot < value.length() - 1;
    }

    // the same characters as regex \s
    private static boolean hasWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            switch (value.charAt(i)) {
                case ' ', '\t', '\n', '\u000B', '\f', '\r' -> {
                    return true;
                }
                default -> {
                }
            }
        }
        return false;
    }
}
