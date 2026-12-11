package com.jawaher.GPT.experiment.service;

import com.jawaher.GPT.experiment.domain.VoteChoice;
import com.jawaher.GPT.experiment.web.ApiException;
import org.springframework.http.HttpStatus;

import java.util.*;

/**
 * Fixed list of reasons a participant can tick after voting, plus "Other" with
 * free text. The lists are worded neutrally (they describe the chosen answer,
 * never "raw" or "transformed") and include both directions of length
 * ("more concise" and "more detail"), so the tick-box data can show whether
 * preferences are driven by answer length.
 * <p>
 * Codes are stored in {@code votes.reason_tags}; never rename a code once data
 * has been collected (labels may be reworded).
 */
public final class ReasonCatalog {

    public record ReasonOption(String code, String label) {
    }

    public static final String OTHER = "OTHER";

    /** Reasons for "A is better" / "B is better": they describe the chosen answer. */
    public static final List<ReasonOption> PREFERRED = List.of(
            new ReasonOption("ACCURATE", "More accurate or correct"),
            new ReasonOption("COMPLETE", "Answers the whole question"),
            new ReasonOption("CLEAR", "Clearer, easier to understand"),
            new ReasonOption("STRUCTURE", "Better organised or formatted"),
            new ReasonOption("CONCISE", "More concise, less filler"),
            new ReasonOption("DETAILED", "More detail and depth"),
            new ReasonOption("EXAMPLES", "Better examples or code"),
            new ReasonOption("FOLLOWED", "Follows my question or instructions better"),
            new ReasonOption("CONTEXT", "Fits my situation or context better"),
            new ReasonOption(OTHER, "Other"));

    public static final List<ReasonOption> BOTH_GOOD = List.of(
            new ReasonOption("SAME_CONTENT", "They say practically the same thing"),
            new ReasonOption("BOTH_CORRECT", "Both are correct and complete"),
            new ReasonOption("STYLE_ONLY", "They differ only in style"),
            new ReasonOption(OTHER, "Other"));

    public static final List<ReasonOption> BOTH_BAD = List.of(
            new ReasonOption("BOTH_WRONG", "Both contain mistakes"),
            new ReasonOption("BOTH_INCOMPLETE", "Both miss part of the question"),
            new ReasonOption("BOTH_TOO_LONG", "Both are too long"),
            new ReasonOption("BOTH_SHALLOW", "Both are too shallow"),
            new ReasonOption("BOTH_UNCLEAR", "Both are hard to follow"),
            new ReasonOption("BOTH_IGNORED", "Both ignore my context or instructions"),
            new ReasonOption(OTHER, "Other"));

    private ReasonCatalog() {
    }

    /** Options per vote choice, as sent to the participant UI. */
    public static Map<String, List<ReasonOption>> byChoice() {
        Map<String, List<ReasonOption>> m = new LinkedHashMap<>();
        for (VoteChoice c : VoteChoice.values()) {
            m.put(c.name(), optionsFor(c));
        }
        return m;
    }

    /** All codes with their label (union of the lists), for the admin dashboard. */
    public static Map<String, String> labels() {
        Map<String, String> m = new LinkedHashMap<>();
        for (List<ReasonOption> l : List.of(PREFERRED, BOTH_GOOD, BOTH_BAD)) {
            l.forEach(o -> m.putIfAbsent(o.code(), o.label()));
        }
        return m;
    }

    public static List<ReasonOption> optionsFor(VoteChoice choice) {
        return switch (choice) {
            case A_BETTER, B_BETTER -> PREFERRED;
            case BOTH_GOOD -> BOTH_GOOD;
            case BOTH_BAD -> BOTH_BAD;
        };
    }

    /**
     * Checks that every tag belongs to the list for this choice and returns them
     * de-duplicated in catalogue order. {@code null} is treated as no tags.
     */
    public static List<String> validate(VoteChoice choice, List<String> tags, int slot) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        List<ReasonOption> allowed = optionsFor(choice);
        Set<String> wanted = new HashSet<>();
        for (String t : tags) {
            String code = t == null ? "" : t.strip();
            if (allowed.stream().noneMatch(o -> o.code().equals(code))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid reason for Model " + slot + ".");
            }
            wanted.add(code);
        }
        return allowed.stream().map(ReasonOption::code).filter(wanted::contains).toList();
    }
}
