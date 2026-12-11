package com.sondurukedella.security.user;

import com.sondurukedella.common.validation.EmailShape;
import java.util.Locale;

// stored lower case so the unique index works. Usernames can't contain @, so anything typed at
// sign-in with an @ in it is an email.
public final class Emails {

    public static final String RULE = "Check the email address, e.g. name@example.com.";

    private Emails() {
    }

    public static String normalize(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    public static boolean isValid(String normalized) {
        // same loose check as the frontend forms
        return normalized.length() <= 254 && EmailShape.withOneAtSign(normalized);
    }

    public static boolean looksLikeEmail(String value) {
        return value.indexOf('@') >= 0;
    }
}
