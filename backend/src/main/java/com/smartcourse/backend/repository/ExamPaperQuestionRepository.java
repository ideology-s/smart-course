package com.smartcourse.backend.repository;

import com.smartcourse.backend.entity.ExamPaperQuestion;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExamPaperQuestionRepository extends JpaRepository<ExamPaperQuestion, Long> {
    List<ExamPaperQuestion> findByPaperIdOrderBySortOrderAsc(Long paperId);

    List<ExamPaperQuestion> findByQuestionId(Long questionId);
}
