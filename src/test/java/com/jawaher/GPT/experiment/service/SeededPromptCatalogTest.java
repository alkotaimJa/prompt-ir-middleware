package com.jawaher.GPT.experiment.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jawaher.GPT.experiment.ExperimentProperties;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class SeededPromptCatalogTest {

    private final SeededPromptCatalog catalog = new SeededPromptCatalog(new ExperimentProperties(), new ObjectMapper());

    @Test
    void oneFixedPromptPerCategoryWithValidDesignatedContext() {
        assertThat(catalog.all()).hasSize(5);
        assertThat(catalog.all().stream().map(SeededPromptCatalog.SeededPrompt::category).collect(Collectors.toSet()))
                .containsExactlyInAnyOrder("Factual QA", "Analytical explanation", "Instruction following",
                        "Comparative reasoning", "Coding");
        catalog.all().forEach(p -> assertThat(p.contextOptions()).contains(p.requiredContext()));
    }

    @Test
    void orderIsStablePerParticipant() {
        UUID id = UUID.randomUUID();
        assertThat(catalog.orderFor(id)).isEqualTo(catalog.orderFor(id));
        assertThat(catalog.orderFor(id)).containsExactlyInAnyOrderElementsOf(catalog.all());
    }

    @Test
    void disabledCatalogIsEmpty() {
        ExperimentProperties props = new ExperimentProperties();
        props.setSeededEnabled(false);
        assertThat(new SeededPromptCatalog(props, new ObjectMapper()).all()).isEmpty();
    }
}
