package com.jawaher.GPT.experiment.repository;

import com.jawaher.GPT.experiment.domain.Trial;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface TrialRepository extends JpaRepository<Trial, UUID> {

    long countByParticipantId(UUID participantId);

    long countByParticipantIdAndUsableTrue(UUID participantId);

    /** Own (non-seeded) usable questions: these count against the per-participant limit. */
    long countByParticipantIdAndUsableTrueAndSeededPromptIdIsNull(UUID participantId);

    @Query("select distinct t.seededPromptId from Trial t where t.participant.id = :pid "
            + "and t.seededPromptId is not null and t.evaluatedAt is not null")
    List<String> findEvaluatedSeededIds(@org.springframework.data.repository.query.Param("pid") UUID participantId);

    long countByParticipantIdAndEvaluatedAtIsNotNull(UUID participantId);

    /** A trial whose answers were generated but not yet voted on (participant left before voting). */
    java.util.Optional<Trial> findFirstByParticipantIdAndUsableTrueAndEvaluatedAtIsNullOrderByCreatedAtDesc(UUID participantId);

    long countByEvaluatedAtIsNotNull();

    @EntityGraph(attributePaths = {"participant"})
    @Query("select t from Trial t order by t.createdAt asc")
    List<Trial> findAllWithParticipant();
}
