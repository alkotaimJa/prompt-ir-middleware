package com.jawaher.GPT.experiment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jawaher.GPT.experiment.domain.Trial;
import com.jawaher.GPT.experiment.domain.Vote;
import com.jawaher.GPT.experiment.repository.TrialRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Resume codes (progress kept on the server), re-showing unrated answers, and
 * tick-box reasons.
 */
@SpringBootTest(properties = {
        "experiment.mock-llm=true",
        "experiment.admin-token=test-admin",
        "experiment.seeded-enabled=false",
        "experiment.context-step-enabled=false",
        "spring.datasource.url=jdbc:h2:mem:resume;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
class ResumeAndReasonsIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TrialRepository trials;
    @Autowired TransactionTemplate tx;

    private JsonNode register() throws Exception {
        String body = mvc.perform(post("/api/participants").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"consent\":true}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private JsonNode startTrial(String pid) throws Exception {
        String body = mvc.perform(post("/api/trials").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "participantId", pid, "taskCategory", "Factual QA", "prompt", "What is REST?"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    @Test
    void registrationReturnsResumeCode_andCodeResumesTheSameParticipant() throws Exception {
        JsonNode p = register();
        String pid = p.get("participantId").asText();
        String code = p.get("resumeCode").asText();
        assertThat(code).matches("[A-Z2-9]{4}-[A-Z2-9]{4}");

        // Lower case and without the dash, as people tend to type it.
        mvc.perform(post("/api/participants/resume").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code.toLowerCase().replace("-", "") + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.participantId").value(pid))
                .andExpect(jsonPath("$.resumeCode").value(code));

        mvc.perform(post("/api/participants/resume").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"AAAA-AAAA\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void unratedTrialIsShownAgainInsteadOfANewTask() throws Exception {
        String pid = register().get("participantId").asText();
        JsonNode trial = startTrial(pid);

        // The participant closes the browser before voting and comes back.
        mvc.perform(get("/api/participants/" + pid + "/next"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("pending"))
                .andExpect(jsonPath("$.pendingTrial.trialId").value(trial.get("trialId").asText()))
                .andExpect(jsonPath("$.pendingTrial.models.length()").value(3));
    }

    @Test
    void tickedReasonsAreValidatedAndStored() throws Exception {
        String pid = register().get("participantId").asText();
        JsonNode trial = startTrial(pid);
        UUID trialId = UUID.fromString(trial.get("trialId").asText());

        // No tick and no text: rejected.
        String noReason = """
                {"participantId":"%s","bestSlot":0,
                 "votes":[{"slot":1,"choice":"A_BETTER","reasonTags":[]},
                          {"slot":2,"choice":"A_BETTER","reasonTags":["CLEAR"]},
                          {"slot":3,"choice":"BOTH_BAD","reasonTags":["BOTH_WRONG"]}]}""".formatted(pid);
        mvc.perform(post("/api/trials/" + trialId + "/evaluation").contentType(MediaType.APPLICATION_JSON).content(noReason))
                .andExpect(status().isBadRequest());

        // A reason from the wrong list ("both" reason for "A is better"): rejected.
        String wrongList = noReason.replace("\"reasonTags\":[]", "\"reasonTags\":[\"BOTH_WRONG\"]");
        mvc.perform(post("/api/trials/" + trialId + "/evaluation").contentType(MediaType.APPLICATION_JSON).content(wrongList))
                .andExpect(status().isBadRequest());

        // "Other" without text: rejected.
        String otherNoText = noReason.replace("\"reasonTags\":[]", "\"reasonTags\":[\"OTHER\"]");
        mvc.perform(post("/api/trials/" + trialId + "/evaluation").contentType(MediaType.APPLICATION_JSON).content(otherNoText))
                .andExpect(status().isBadRequest());

        String ok = """
                {"participantId":"%s","bestSlot":0,
                 "votes":[{"slot":1,"choice":"A_BETTER","reasonTags":["CONCISE","STRUCTURE","CONCISE"]},
                          {"slot":2,"choice":"B_BETTER","reasonTags":["OTHER"],"reason":"friendlier tone"},
                          {"slot":3,"choice":"BOTH_BAD","reasonTags":["BOTH_WRONG"]}]}""".formatted(pid);
        mvc.perform(post("/api/trials/" + trialId + "/evaluation").contentType(MediaType.APPLICATION_JSON).content(ok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.votesRecorded").value(3));

        tx.executeWithoutResult(s -> {
            Trial t = trials.findById(trialId).orElseThrow();
            String[] order = t.getProviderDisplayOrder().split(",");
            Vote first = t.getVotes().stream().filter(v -> v.getProvider().equals(order[0])).findFirst().orElseThrow();
            Vote second = t.getVotes().stream().filter(v -> v.getProvider().equals(order[1])).findFirst().orElseThrow();
            // De-duplicated, in catalogue order.
            assertThat(first.getReasonTags()).isEqualTo("STRUCTURE,CONCISE");
            assertThat(first.getReason()).isNull();
            assertThat(second.getReasonTags()).isEqualTo("OTHER");
            assertThat(second.getReason()).isEqualTo("friendlier tone");
        });

        // After voting, the trial is no longer pending.
        mvc.perform(get("/api/participants/" + pid + "/next"))
                .andExpect(jsonPath("$.kind").value("own"));

        // Study info carries the options; admin stats count the ticks; CSV has the column.
        mvc.perform(get("/api/study"))
                .andExpect(jsonPath("$.reasonOptions.A_BETTER[0].code").value("ACCURATE"))
                .andExpect(jsonPath("$.reasonOptions.BOTH_BAD.length()").value(7));
        String stats = mvc.perform(get("/api/admin/stats").header("X-Admin-Token", "test-admin"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode concise = null;
        for (JsonNode n : json.readTree(stats).get("reasonTags")) {
            if (n.get("code").asText().equals("CONCISE")) {
                concise = n;
            }
        }
        assertThat(concise).isNotNull();
        assertThat(concise.get("total").asLong()).isEqualTo(1);
        mvc.perform(get("/api/admin/export/votes.csv").header("X-Admin-Token", "test-admin"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("STRUCTURE;CONCISE")));
    }
}
