package com.jawaher.GPT.experiment.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * An anonymous study participant. No personally identifying data is required;
 * {@code alias} is optional and free text.
 */
@Entity
@Table(name = "participants")
public class Participant {

    @Id
    private UUID id;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(length = 80)
    private String alias;

    /** e.g. student, software developer, researcher, other. */
    @Column(length = 60)
    private String background;

    /** Self-rated familiarity with LLM tools, 1 (none) – 5 (expert). */
    private Integer llmFamiliarity;

    @Column(nullable = false)
    private boolean consentGiven;

    /** Self-reported programming experience: NONE, SOME or REGULAR; null for participants registered before it was asked. */
    @Column(length = 12)
    private String programmingExperience;

    /** Short code (e.g. K7PM-Q3XD) to continue the study later; null for participants created before it existed. */
    @Column(length = 12, unique = true)
    private String resumeCode;

    protected Participant() {
    }

    public Participant(String alias, String background, Integer llmFamiliarity, boolean consentGiven) {
        this.id = UUID.randomUUID();
        this.createdAt = Instant.now();
        this.alias = alias;
        this.background = background;
        this.llmFamiliarity = llmFamiliarity;
        this.consentGiven = consentGiven;
    }

    public UUID getId() { return id; }
    public Instant getCreatedAt() { return createdAt; }
    public String getAlias() { return alias; }
    public String getBackground() { return background; }
    public Integer getLlmFamiliarity() { return llmFamiliarity; }
    public boolean isConsentGiven() { return consentGiven; }
    public String getResumeCode() { return resumeCode; }
    public String getProgrammingExperience() { return programmingExperience; }

    public void setProgrammingExperience(String programmingExperience) { this.programmingExperience = programmingExperience; }

    /** Some or regular programming experience: may be given the programming fixed question. */
    public boolean isProgrammer() {
        return "SOME".equals(programmingExperience) || "REGULAR".equals(programmingExperience);
    }

    public void setResumeCode(String resumeCode) { this.resumeCode = resumeCode; }
}
