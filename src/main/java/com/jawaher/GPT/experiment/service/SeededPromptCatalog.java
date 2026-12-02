package com.jawaher.GPT.experiment.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jawaher.GPT.experiment.ExperimentProperties;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * Fixed ("seeded") prompts that every participant answers in addition to their
 * own questions (supervisor's design). One prompt per task category keeps the
 * categories balanced and makes answers comparable across participants; the two
 * sets are reported separately.
 * <p>
 * Each seeded prompt has a fixed list of clarifying-context options and a
 * designated option that participants are instructed to select, so every
 * participant gives the pipeline exactly the same input. The list is loaded from
 * {@code experiment.seeded-file} (default {@code classpath:seeded-prompts.json})
 * and must be fixed before data collection starts.
 */
@Component
public class SeededPromptCatalog {

    public record SeededPrompt(String id, String category, String prompt,
                               List<String> contextOptions, int requiredContextIndex) {
        public String requiredContext() {
            return contextOptions.get(requiredContextIndex);
        }
    }

    private final List<SeededPrompt> prompts;
    private final Map<String, SeededPrompt> byId = new LinkedHashMap<>();

    public SeededPromptCatalog(ExperimentProperties props, ObjectMapper json) {
        if (!props.isSeededEnabled()) {
            this.prompts = List.of();
            return;
        }
        Resource r = new DefaultResourceLoader().getResource(props.getSeededFile());
        try (InputStream in = r.getInputStream()) {
            List<SeededPrompt> list = json.readValue(in, new TypeReference<List<SeededPrompt>>() { });
            for (SeededPrompt p : list) {
                validate(p);
                if (byId.put(p.id(), p) != null) {
                    throw new IllegalStateException("Duplicate seeded prompt id " + p.id());
                }
            }
            this.prompts = List.copyOf(list);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read seeded prompts from " + props.getSeededFile(), e);
        }
    }

    private static void validate(SeededPrompt p) {
        if (p.id() == null || p.id().isBlank() || p.prompt() == null || p.prompt().isBlank()) {
            throw new IllegalStateException("Seeded prompt needs an id and a prompt");
        }
        if (!ExperimentService.TASK_CATEGORIES.contains(p.category())) {
            throw new IllegalStateException("Seeded prompt " + p.id() + " has unknown category " + p.category());
        }
        if (p.contextOptions() == null || p.contextOptions().isEmpty()
                || p.requiredContextIndex() < 0 || p.requiredContextIndex() >= p.contextOptions().size()) {
            throw new IllegalStateException("Seeded prompt " + p.id() + " needs context options and a valid required index");
        }
    }

    public List<SeededPrompt> all() {
        return prompts;
    }

    public Optional<SeededPrompt> find(String id) {
        return Optional.ofNullable(id == null ? null : byId.get(id));
    }

    /** Per-participant random but stable order, so fatigue does not always hit the same prompt. */
    public List<SeededPrompt> orderFor(UUID participantId) {
        List<SeededPrompt> order = new ArrayList<>(prompts);
        Collections.shuffle(order, new Random(participantId.getMostSignificantBits() ^ participantId.getLeastSignificantBits()));
        return order;
    }
}
