package com.jawaher.GPT.experiment.web;

import com.jawaher.GPT.experiment.domain.VoteChoice;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import com.jawaher.GPT.experiment.service.ReasonCatalog;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Request/response payloads of the experiment API. */
public final class Dtos {

    private Dtos() {
    }

    // ── Participants ────────────────────────────────────────────────────────

    public record RegisterParticipantRequest(
            @Size(max = 80) String alias,
            @Size(max = 60) String background,
            @Min(1) @Max(5) Integer llmFamiliarity,
            boolean consent,
            @Size(max = 100) String accessCode,
            @Pattern(regexp = "NONE|SOME|REGULAR", message = "Invalid programming experience.") String programmingExperience) {
    }

    /**
     * trialsStarted/maxTrials count the participant's own questions; seeded prompts are tracked separately.
     * resumeCode lets the participant continue later (another browser/device, cleared storage).
     */
    public record ParticipantView(UUID participantId, long trialsStarted, long trialsEvaluated, int maxTrials,
                                  int seededDone, int seededTotal, String resumeCode) {
    }

    public record ResumeRequest(@NotBlank @Size(max = 20) String code) {
    }

    // ── Trials ──────────────────────────────────────────────────────────────

    public record ContextOptionsRequest(
            @NotNull UUID participantId,
            @Size(max = 60) String taskCategory,
            /** Ignored for seeded prompts (the fixed prompt text is used). */
            @Size(max = 4000) String prompt,
            /** Id of a fixed prompt, e.g. "S2"; null for the participant's own question. */
            @Size(max = 20) String seededPromptId) {
    }

    /** One fixed prompt as shown to the participant. */
    public record SeededTask(String id, String category, String prompt, int position, int total) {
    }

    /**
     * What the participant should do next: "pending" (answers already generated but not yet rated, returned in
     * pendingTrial), "seeded" (a fixed prompt), "own" (their own question) or "done".
     */
    public record NextTaskView(String kind, SeededTask seeded, ParticipantView progress, TrialView pendingTrial) {
    }

    /** Clarifying context options; the token identifies them when the trial is started. */
    /** requiredIndex: for a fixed prompt, the option every participant is instructed to select; else null. */
    public record ContextOptionsView(String contextToken, List<String> options, Integer requiredIndex) {
    }

    public record StartTrialRequest(
            @NotNull UUID participantId,
            @Size(max = 60) String taskCategory,
            @Size(max = 4000) String prompt,
            /** Token from /api/trials/context-options; null when the step was skipped or disabled. */
            @Size(max = 64) String contextToken,
            /** Index of the selected option; null or negative = "none of these". */
            Integer selectedContextIndex,
            /** Id of a fixed prompt; null for the participant's own question. */
            @Size(max = 20) String seededPromptId) {
    }

    /** One blinded response as shown to the participant. */
    public record BlindResponse(String label, boolean ok, String text) {
    }

    /** One model card: provider identity hidden behind "Model N". */
    public record ModelPair(int slot, String modelLabel, boolean votable, BlindResponse responseA, BlindResponse responseB) {
    }

    public record TrialView(UUID trialId, String prompt, String selectedContext, List<ModelPair> models,
                            boolean anyVotable, long trialsRemaining, boolean seeded) {
    }

    /** reasonTags: codes ticked from ReasonCatalog for this choice; reason: free text (required for "Other"). */
    public record VoteRequest(@Min(1) int slot, @NotNull VoteChoice choice, @Size(max = 5000) String reason,
                              @Size(max = 12) List<String> reasonTags) {
    }

    public record EvaluationRequest(
            @NotNull UUID participantId,
            @NotNull @Valid List<VoteRequest> votes,
            /** 1..N for "Model N", 0 for "none of them". */
            @Min(0) int bestSlot,
            @Size(max = 5000) String bestReason) {
    }

    public record EvaluationResult(UUID trialId, int votesRecorded, long trialsEvaluated, long trialsRemaining) {
    }

    /** reasonOptions: tick-box reasons per vote choice (A_BETTER, B_BETTER, BOTH_GOOD, BOTH_BAD). */
    public record StudyInfo(boolean accessCodeRequired, List<String> taskCategories, int maxPromptChars,
                            int minReasonChars, boolean contextStepEnabled, boolean mockMode,
                            Map<String, List<ReasonCatalog.ReasonOption>> reasonOptions) {
    }
}
