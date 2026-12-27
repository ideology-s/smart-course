package com.smartcourse.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.PageResult;
import com.smartcourse.backend.entity.ExamAttempt;
import com.smartcourse.backend.entity.GradeItem;
import com.smartcourse.backend.entity.LearningTask;
import com.smartcourse.backend.repository.ExamAttemptRepository;
import com.smartcourse.backend.repository.GradeItemRepository;
import com.smartcourse.backend.repository.LearningTaskRepository;
import com.smartcourse.backend.service.AiLearningRecommendationService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class GradeControllerTest {

    @Test
    void listGradesIncludesExamAttemptsWithoutPersistedGradeItems() {
        GradeItemRepository gradeItemRepository = mock(GradeItemRepository.class);
        ExamAttemptRepository examAttemptRepository = mock(ExamAttemptRepository.class);
        LearningTaskRepository learningTaskRepository = mock(LearningTaskRepository.class);
        AiLearningRecommendationService aiLearningRecommendationService = mock(AiLearningRecommendationService.class);
        GradeController controller = new GradeController(
                gradeItemRepository,
                examAttemptRepository,
                learningTaskRepository,
                aiLearningRecommendationService
        );

        LearningTask task = new LearningTask();
        task.setId(15L);
        task.setClassId(3L);
        task.setTaskType("EXAM");
        task.setTotalScore(new BigDecimal("100"));

        ExamAttempt attempt = new ExamAttempt();
        attempt.setId(101L);
        attempt.setTaskId(15L);
        attempt.setStudentId(8L);
        attempt.setTotalScore(new BigDecimal("86"));
        attempt.setSubmittedAt(LocalDateTime.of(2026, 7, 1, 22, 0));

        when(gradeItemRepository.findByClassIdAndStudentId(3L, 8L)).thenReturn(List.of());
        when(examAttemptRepository.findByStudentId(8L)).thenReturn(List.of(attempt));
        when(learningTaskRepository.findById(15L)).thenReturn(Optional.of(task));

        ApiResponse<PageResult<GradeItem>> response = controller.listGrades(3L, 8L, 1, 50);

        assertThat(response.getData().getRecords()).hasSize(1);
        GradeItem grade = response.getData().getRecords().get(0);
        assertThat(grade.getTaskId()).isEqualTo(15L);
        assertThat(grade.getSourceType()).isEqualTo("EXAM");
        assertThat(grade.getSourceId()).isEqualTo(101L);
        assertThat(grade.getScore()).isEqualByComparingTo("86");
        assertThat(grade.getTotalScore()).isEqualByComparingTo("100");
    }

    @Test
    void summaryIncludesSyntheticExamGrades() {
        GradeItemRepository gradeItemRepository = mock(GradeItemRepository.class);
        ExamAttemptRepository examAttemptRepository = mock(ExamAttemptRepository.class);
        LearningTaskRepository learningTaskRepository = mock(LearningTaskRepository.class);
        AiLearningRecommendationService aiLearningRecommendationService = mock(AiLearningRecommendationService.class);
        GradeController controller = new GradeController(
                gradeItemRepository,
                examAttemptRepository,
                learningTaskRepository,
                aiLearningRecommendationService
        );

        LearningTask task = new LearningTask();
        task.setId(15L);
        task.setClassId(3L);
        task.setTaskType("EXAM");
        task.setTotalScore(new BigDecimal("100"));

        ExamAttempt attempt = new ExamAttempt();
        attempt.setId(101L);
        attempt.setTaskId(15L);
        attempt.setStudentId(8L);
        attempt.setTotalScore(new BigDecimal("86"));
        attempt.setSubmittedAt(LocalDateTime.of(2026, 7, 1, 22, 0));

        when(gradeItemRepository.findAll()).thenReturn(List.of());
        when(examAttemptRepository.findAll()).thenReturn(List.of(attempt));
        when(learningTaskRepository.findById(15L)).thenReturn(Optional.of(task));

        ApiResponse<Map<String, Object>> response = controller.summary(3L);

        assertThat(response.getData())
                .containsEntry("count", 1)
                .containsEntry("averageScore", new BigDecimal("86.00"))
                .containsEntry("maxScore", new BigDecimal("86"))
                .containsEntry("minScore", new BigDecimal("86"));
    }

    @Test
    void generateStudentRecommendationDelegatesToAiLearningRecommendationService() {
        GradeItemRepository gradeItemRepository = mock(GradeItemRepository.class);
        ExamAttemptRepository examAttemptRepository = mock(ExamAttemptRepository.class);
        LearningTaskRepository learningTaskRepository = mock(LearningTaskRepository.class);
        AiLearningRecommendationService aiLearningRecommendationService = mock(AiLearningRecommendationService.class);
        GradeController controller = new GradeController(
                gradeItemRepository,
                examAttemptRepository,
                learningTaskRepository,
                aiLearningRecommendationService
        );
        Map<String, Object> recommendation = Map.of(
                "summary", "函数基础需要加强",
                "priority", "先补函数参数与返回值",
                "weakPoints", List.of("参数与返回值")
        );
        when(aiLearningRecommendationService.generateRecommendation(3L, 8L)).thenReturn(recommendation);

        ApiResponse<Map<String, Object>> response = controller.generateStudentRecommendation(Map.of(
                "classId", 3L,
                "studentId", 8L
        ));

        assertThat(response.getData()).isEqualTo(recommendation);
    }
}
