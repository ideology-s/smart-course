package com.smartcourse.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.smartcourse.backend.entity.ExamPaper;
import com.smartcourse.backend.entity.ExamPaperQuestion;
import com.smartcourse.backend.entity.Question;
import com.smartcourse.backend.repository.ExamPaperQuestionRepository;
import com.smartcourse.backend.repository.ExamPaperRepository;
import com.smartcourse.backend.repository.QuestionKnowledgeRepository;
import com.smartcourse.backend.repository.QuestionRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class AiPaperGenerateServiceTest {

    @Test
    void generatePaperUsesDifyWorkflowAndPersistsSelectedQuestions() {
        DifyGatewayService difyGatewayService = mock(DifyGatewayService.class);
        QuestionRepository questionRepository = mock(QuestionRepository.class);
        QuestionKnowledgeRepository questionKnowledgeRepository = mock(QuestionKnowledgeRepository.class);
        ExamPaperRepository examPaperRepository = mock(ExamPaperRepository.class);
        ExamPaperQuestionRepository examPaperQuestionRepository = mock(ExamPaperQuestionRepository.class);
        AiPaperGenerateService service = new AiPaperGenerateService(
                TestAiRouter.router(difyGatewayService),
                questionRepository,
                questionKnowledgeRepository,
                examPaperRepository,
                examPaperQuestionRepository
        );
        TestAiRouter.set(service, "dify.base-url", "http://localhost/v1");
        ReflectionTestUtils.setField(service,"transactions",new org.springframework.transaction.support.TransactionTemplate(
                mock(org.springframework.transaction.PlatformTransactionManager.class)));
        ReflectionTestUtils.setField(service, "bindings", mock(KnowledgeBindingService.class));
        ReflectionTestUtils.setField(service, "entityManager", mock(jakarta.persistence.EntityManager.class));
        PaperKnowledgeService paperKnowledge = mock(PaperKnowledgeService.class);
        when(paperKnowledge.snapshots(List.of(11L, 12L))).thenReturn(Map.of(11L, List.of(5L), 12L, List.of(6L)));
        ReflectionTestUtils.setField(service, "paperKnowledge", paperKnowledge);
        TestAiRouter.set(service, "dify.paper-generate-workflow-key", "app-paper-key");

        Question single = question(11L, "SINGLE", "EASY", "Python 中定义函数的关键字是？", "5");
        Question fill = question(12L, "FILL", "MEDIUM", "Python 列表下标从几开始？", "5");
        when(questionRepository.findByClassIdAndDeletedFalse(3L)).thenReturn(List.of(single, fill));
        when(difyGatewayService.runWorkflow(
                eq("http://localhost/v1"),
                eq("app-paper-key"),
                org.mockito.ArgumentMatchers.argThat(inputs ->
                        String.valueOf(inputs.get("system_prompt")).contains("你是智能组卷助手")
                                && String.valueOf(inputs.get("paper_context")).contains("\"questionId\":11")
                                && String.valueOf(inputs.get("paper_context")).contains("\"single\":1")
                )
        )).thenReturn("""
                {
                  "paperTitle": "Python 基础 AI 测试卷",
                  "durationMinutes": 45,
                  "questions": [
                    {"questionId": 11, "questionScore": 5, "reason": "覆盖函数基础"},
                    {"questionId": 12, "questionScore": 5, "reason": "覆盖列表基础"}
                  ]
                }
                """);
        when(examPaperRepository.save(any(ExamPaper.class))).thenAnswer(invocation -> {
            ExamPaper paper = invocation.getArgument(0);
            paper.setId(99L);
            return paper;
        });

        ExamPaper paper = service.generatePaper(Map.of(
                "classId", 3,
                "paperTitle", "Python 基础测试",
                "durationMinutes", 60,
                "createdBy", 8,
                "questionTypeCounts", Map.of("single", 1, "fill", 1),
                "difficultyRatios", Map.of("easy", 0.5, "medium", 0.5, "hard", 0)
        ));

        assertThat(paper.getId()).isEqualTo(99L);
        assertThat(paper.getPaperTitle()).isEqualTo("Python 基础 AI 测试卷");
        assertThat(paper.getGenerateType()).isEqualTo("AI");
        assertThat(paper.getTotalScore()).isEqualByComparingTo("10");
        ArgumentCaptor<ExamPaperQuestion> relationCaptor = ArgumentCaptor.forClass(ExamPaperQuestion.class);
        verify(examPaperQuestionRepository, org.mockito.Mockito.times(2)).save(relationCaptor.capture());
        assertThat(relationCaptor.getAllValues())
                .extracting(ExamPaperQuestion::getQuestionId)
                .containsExactly(11L, 12L);
        assertThat(relationCaptor.getAllValues()).extracting(ExamPaperQuestion::getKnowledgeNodeIdsJson)
                .containsExactly("[5]", "[6]");
    }

    private static Question question(Long id, String type, String difficulty, String stem, String score) {
        Question question = new Question();
        question.setId(id);
        question.setClassId(3L);
        question.setQuestionType(type);
        question.setDifficulty(difficulty);
        question.setStem(stem);
        question.setScore(new BigDecimal(score));
        question.setOptionsJson("[]");
        question.setAnswerJson("\"A\"");
        question.setAnalysis("解析");
        question.setStatus("ACTIVE");
        question.setCreatedBy(8L);
        return question;
    }
}
