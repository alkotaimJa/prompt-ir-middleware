package com.jawaher.GPT.experiment.service;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * Short, human-friendly codes (e.g. {@code K7PM-Q3XD}) that let a participant
 * continue the study after closing the browser, on another device, or when the
 * browser does not keep local storage (private windows, in-app browsers of chat
 * apps). 31 symbols without look-alikes (0/O, 1/I/L), 8 characters: about
 * 8.5 * 10^11 combinations; lookups are also rate-limited.
 */
final class ResumeCodes {

    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private ResumeCodes() {
    }

    static String generate() {
        StringBuilder sb = new StringBuilder(9);
        for (int i = 0; i < 8; i++) {
            if (i == 4) {
                sb.append('-');
            }
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** Accepts lower case, spaces and missing/extra dashes; returns the canonical form or null. */
    static String normalise(String input) {
        if (input == null) {
            return null;
        }
        String s = input.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (s.length() != 8) {
            return null;
        }
        for (char c : s.toCharArray()) {
            if (ALPHABET.indexOf(c) < 0) {
                return null;
            }
        }
        return s.substring(0, 4) + "-" + s.substring(4);
    }
}
