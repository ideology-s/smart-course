package com.smartcourse.backend.repository;

import com.smartcourse.backend.entity.Question;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QuestionRepository extends JpaRepository<Question, Long> {
    List<Question> findByQuestionTypeAndDifficultyAndDeletedFalse(String questionType, String difficulty);

    List<Question> findByDeletedFalse();

    List<Question> findByClassIdAndDeletedFalse(Long classId);

    List<Question> findByClassIdAndQuestionTypeAndDeletedFalse(Long classId, String questionType);

    Optional<Question> findByIdAndDeletedFalse(Long id);
}
