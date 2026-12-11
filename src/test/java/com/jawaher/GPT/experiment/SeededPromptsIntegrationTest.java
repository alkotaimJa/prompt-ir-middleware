package com.jawaher.GPT.experiment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jawaher.GPT.experiment.domain.LlmResponse;
import com.jawaher.GPT.experiment.domain.PromptCondition;
import com.jawaher.GPT.experiment.domain.Trial;
import com.jawaher.GPT.experiment.repository.TrialRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Fixed (seeded) prompts: interleaved with own questions, identical input for every
 * participant (prompt, category and designated context), not counted against the
 * own-question limit, and reported separately.
 */
@SpringBootTest(properties = {
        "experiment.mock-llm=true",
        "experiment.admin-token=test-admin",
        "experiment.max-trials-per-participant=1",
        "spring.datasource.url=jdbc:h2:mem:seeded;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
class SeededPromptsIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TrialRepository trials;
    @Autowired TransactionTemplate tx;

    private JsonNode body(org.springframework.test.web.servlet.ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private String register() throws Exception {
        return register("NONE");
    }

    private String register(String programming) throws Exception {
        return body(mvc.perform(post("/api/participants").contentType(MediaType.APPLICATION_JSON)
                .content("{\"consent\":true,\"programmingExperience\":\"" + programming + "\"}")))
                .get("participantId").asText();
    }

    private JsonNode next(String pid) throws Exception {
        return body(mvc.perform(get("/api/participants/" + pid + "/next")).andExpect(status().isOk()));
    }

    private JsonNode options(String pid, String seededId) throws Exception {
        return body(mvc.perform(post("/api/trials/context-options").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("participantId", pid, "seededPromptId", seededId))))
                .andExpect(status().isOk()));
    }

    private org.springframework.test.web.servlet.ResultActions start(String pid, String seededId, String token, int idx) throws Exception {
        Map<String, Object> req = new HashMap<>();
        req.put("participantId", pid);
        req.put("seededPromptId", seededId);
        req.put("prompt", "ignored for seeded prompts");
        if (token != null) {
            req.put("contextToken", token);
            req.put("selectedContextIndex", idx);
        }
        return mvc.perform(post("/api/trials").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(req)));
    }

    private void rateAll(String pid, JsonNode trial) throws Exception {
        StringBuilder votes = new StringBuilder();
        for (JsonNode m : trial.get("models")) {
            if (votes.length() > 0) votes.append(',');
            votes.append("{\"slot\":").append(m.get("slot").asInt()).append(",\"choice\":\"A_BETTER\",\"reason\":\"clearer\"}");
        }
        mvc.perform(post("/api/trials/" + trial.get("trialId").asText() + "/evaluation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"participantId\":\"" + pid + "\",\"votes\":[" + votes + "],\"bestSlot\":1}"))
                .andExpect(status().isOk());
    }

    private long setTotal(String set) throws Exception {
        JsonNode stats = body(mvc.perform(get("/api/admin/stats").header("X-Admin-Token", "test-admin")).andExpect(status().isOk()));
        return stats.get("bySet").get(set).get("total").asLong();
    }

    @Test
    void seededPromptsAreInterleavedFixedAndReportedSeparately() throws Exception {
        // Tests in this class share one database, so statistics are checked as before/after differences.
        long fixedBefore = setTotal("Fixed prompts");
        long ownBefore = setTotal("Own questions");
        String pid = register();

        // 1) The first task is a fixed prompt.
        JsonNode n1 = next(pid);
        assertThat(n1.get("kind").asText()).isEqualTo("seeded");
        assertThat(n1.get("seeded").get("position").asInt()).isEqualTo(1);
        // Non-programmer: the four general fixed questions, not the programming one.
        assertThat(n1.get("seeded").get("total").asInt()).isEqualTo(4);
        String sid = n1.get("seeded").get("id").asText();

        // 2) Fixed context options with a designated choice; a different choice is rejected.
        JsonNode opts = options(pid, sid);
        int required = opts.get("requiredIndex").asInt();
        assertThat(opts.get("options").size()).isEqualTo(3);
        start(pid, sid, opts.get("contextToken").asText(), (required + 1) % 3).andExpect(status().isBadRequest());

        opts = options(pid, sid);
        JsonNode trial = body(start(pid, sid, opts.get("contextToken").asText(), required).andExpect(status().isOk()));
        assertThat(trial.get("seeded").asBoolean()).isTrue();
        String designated = opts.get("options").get(required).asText();
        assertThat(trial.get("selectedContext").asText()).isEqualTo(designated);
        UUID trialId = UUID.fromString(trial.get("trialId").asText());

        tx.executeWithoutResult(s -> {
            Trial t = trials.findById(trialId).orElseThrow();
            assertThat(t.getSeededPromptId()).isEqualTo(sid);
            assertThat(t.getRawPrompt()).isNotEqualTo("ignored for seeded prompts");
            assertThat(t.getSelectedContext()).isEqualTo(designated);
            assertThat(t.getContextGenerator()).isEqualTo("seeded");
            for (LlmResponse r : t.getResponses()) {
                if (r.getCondition() == PromptCondition.RAW) {
                    assertThat(r.getUserPrompt()).isEqualTo(t.getRawPrompt() + "\n\n" + designated);
                }
            }
        });
        rateAll(pid, trial);

        // 3) A fixed prompt cannot be answered twice.
        start(pid, sid, null, -1).andExpect(status().isConflict());

        // 4) Next is the participant's own question.
        JsonNode n2 = next(pid);
        assertThat(n2.get("kind").asText()).isEqualTo("own");
        assertThat(n2.get("progress").get("seededDone").asInt()).isEqualTo(1);
        JsonNode own = body(mvc.perform(post("/api/trials").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("participantId", pid, "prompt", "Explain how DNS works",
                                "taskCategory", "Analytical explanation"))))
                .andExpect(status().isOk()));
        assertThat(own.get("seeded").asBoolean()).isFalse();
        rateAll(pid, own);

        // 5) Own limit (1) reached, but fixed prompts continue; they are not counted against the limit.
        JsonNode n3 = next(pid);
        assertThat(n3.get("kind").asText()).isEqualTo("seeded");
        assertThat(n3.get("seeded").get("position").asInt()).isEqualTo(2);
        assertThat(n3.get("seeded").get("id").asText()).isNotEqualTo(sid);
        assertThat(n3.get("progress").get("trialsStarted").asInt()).isEqualTo(1);

        // Without the context step (no token) the designated context is still applied.
        String sid2 = n3.get("seeded").get("id").asText();
        JsonNode t2 = body(start(pid, sid2, null, -1).andExpect(status().isOk()));
        assertThat(t2.get("selectedContext").asText()).isNotBlank();

        // 6) Statistics and export report the two sets separately.
        assertThat(setTotal("Fixed prompts") - fixedBefore).isEqualTo(3);
        assertThat(setTotal("Own questions") - ownBefore).isEqualTo(3);
        String csv = mvc.perform(get("/api/admin/export/votes.csv").header("X-Admin-Token", "test-admin"))
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).contains("trial_set").contains(",seeded," + sid + ",").contains(",own,,");
    }

    @Test
    void finishedParticipantGetsDone() throws Exception {
        String pid = register();
        for (int i = 0; i < 6; i++) {
            JsonNode n = next(pid);
            if (n.get("kind").asText().equals("done")) break;
            JsonNode trial = n.get("kind").asText().equals("seeded")
                    ? body(start(pid, n.get("seeded").get("id").asText(), null, -1).andExpect(status().isOk()))
                    : body(mvc.perform(post("/api/trials").contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("participantId", pid, "prompt", "What is Kafka?")))));
            rateAll(pid, trial);
        }
        JsonNode last = next(pid);
        assertThat(last.get("kind").asText()).isEqualTo("done");
        assertThat(last.get("progress").get("seededDone").asInt()).isEqualTo(4);
    }

    @Test
    void programmingQuestionOnlyForProgrammers() throws Exception {
        String programmer = register("SOME");
        assertThat(next(programmer).get("progress").get("seededTotal").asInt()).isEqualTo(5);

        String nonProgrammer = register("NONE");
        assertThat(next(nonProgrammer).get("progress").get("seededTotal").asInt()).isEqualTo(4);
        start(nonProgrammer, "S10", null, -1).andExpect(status().isBadRequest());
        // Retired (old) fixed questions are not offered any more.
        start(nonProgrammer, "S1", null, -1).andExpect(status().isBadRequest());
        start(programmer, "S10", null, -1).andExpect(status().isOk());

        mvc.perform(post("/api/participants").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consent\":true,\"programmingExperience\":\"EXPERT\"}"))
                .andExpect(status().isBadRequest());
    }
}
