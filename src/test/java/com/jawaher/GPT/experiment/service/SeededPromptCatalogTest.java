package com.jawaher.GPT.experiment.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jawaher.GPT.experiment.ExperimentProperties;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class SeededPromptCatalogTest {

    private final SeededPromptCatalog catalog = new SeededPromptCatalog(new ExperimentProperties(), new ObjectMapper());

    @Test
    void oneActiveFixedPromptPerCategoryWithValidDesignatedContext() {
        assertThat(catalog.all()).hasSize(10);
        assertThat(catalog.active()).hasSize(5);
        assertThat(catalog.active().stream().map(SeededPromptCatalog.SeededPrompt::category).collect(Collectors.toSet()))
                .containsExactlyInAnyOrder("Factual QA", "Analytical explanation", "Instruction following",
                        "Comparative reasoning", "Coding");
        assertThat(catalog.active().stream().filter(SeededPromptCatalog.SeededPrompt::programmersOnly)
                .map(SeededPromptCatalog.SeededPrompt::category).toList()).containsExactly("Coding");
        catalog.all().forEach(p -> assertThat(p.contextOptions()).contains(p.requiredContext()));
    }

    @Test
    void setIsStablePerParticipantAndDependsOnProgramming() {
        UUID id = UUID.randomUUID();
        assertThat(catalog.setFor(id, true, Set.of())).isEqualTo(catalog.setFor(id, true, Set.of()));
        assertThat(catalog.setFor(id, true, Set.of())).containsExactlyInAnyOrderElementsOf(catalog.active());
        assertThat(catalog.setFor(id, false, Set.of())).hasSize(4)
                .noneMatch(SeededPromptCatalog.SeededPrompt::programmersOnly);
    }

    @Test
    void participantWhoRatedAnOldPromptGetsNoNewOnes() {
        UUID id = UUID.randomUUID();
        assertThat(catalog.setFor(id, true, Set.of("S1", "S3")))
                .extracting(SeededPromptCatalog.SeededPrompt::id).containsExactlyInAnyOrder("S1", "S3");
    }

    @Test
    void disabledCatalogIsEmpty() {
        ExperimentProperties props = new ExperimentProperties();
        props.setSeededEnabled(false);
        assertThat(new SeededPromptCatalog(props, new ObjectMapper()).all()).isEmpty();
    }
}
