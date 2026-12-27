package com.smartcourse.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.entity.ExamAttempt;
import com.smartcourse.backend.entity.ExamPaper;
import com.smartcourse.backend.entity.ExamPaperQuestion;
import com.smartcourse.backend.entity.Question;
import com.smartcourse.backend.repository.ExamAttemptRepository;
import com.smartcourse.backend.repository.ExamPaperQuestionRepository;
import com.smartcourse.backend.repository.ExamPaperRepository;
import com.smartcourse.backend.repository.QuestionRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AiExamGradingService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SYSTEM_PROMPT = """
            你是文枢智慧课程平台的主观题批改助手。
            请严格依据题目、参考答案、答案解析、学生答案和满分，给出每道主观题的建议分与批改依据。
            不要超过题目满分，不要给负分；如果学生答案为空，建议分应为 0。
            只输出 JSON，不要 Markdown，不要解释，不要代码块。
            JSON 格式：
            {"questions":[{"questionId":1,"score":4,"comment":"扣分原因与建议","analysis":"评分依据"}],
             "overallComment":"整体批改说明"}
            """;

    private final DifyGatewayService difyGatewayService;
    private final ExamAttemptRepository examAttemptRepository;
    private final ExamPaperRepository examPaperRepository;
    private final ExamPaperQuestionRepository examPaperQuestionRepository;
    private final QuestionRepository questionRepository;

    @Value("${dify.base-url:http://localhost/v1}")
    private String difyBaseUrl;

    @Value("${dify.exam-grading-workflow-key:}")
    private String difyExamGradingWorkflowKey;

    public AiExamGradingService(
            DifyGatewayService difyGatewayService,
            ExamAttemptRepository examAttemptRepository,
            ExamPaperRepository examPaperRepository,
            ExamPaperQuestionRepository examPaperQuestionRepository,
            QuestionRepository questionRepository
    ) {
        this.difyGatewayService = difyGatewayService;
        this.examAttemptRepository = examAttemptRepository;
        this.examPaperRepository = examPaperRepository;
        this.examPaperQuestionRepository = examPaperQuestionRepository;
        this.questionRepository = questionRepository;
    }

    public Map<String, Object> generateSuggestions(Long attemptId) {
        if (difyExamGradingWorkflowKey == null || difyExamGradingWorkflowKey.isBlank()) {
            throw new BusinessException(500, "AI 主观题批改工作流未配置");
        }
        ExamAttempt attempt = examAttemptRepository.findById(attemptId)
                .orElseThrow(() -> new BusinessException(404, "提交记录不存在"));

        List<SubjectiveQuestionContext> subjectiveQuestions = loadSubjectiveQuestions(attempt);
        if (subjectiveQuestions.isEmpty()) {
            throw new BusinessException(400, "当前试卷没有需要 AI 批改的主观题");
        }

        String raw = difyGatewayService.runWorkflow(
                difyBaseUrl,
                difyExamGradingWorkflowKey,
                Map.of(
                        "system_prompt", SYSTEM_PROMPT,
                        "grading_context", buildGradingContext(attempt, subjectiveQuestions)
                )
        );
        return parseSuggestions(raw, subjectiveQuestions);
    }

    private List<SubjectiveQuestionContext> loadSubjectiveQuestions(ExamAttempt attempt) {
        Map<Long, String> answerByQuestionId = parseAnswerMap(attempt.getAnswerJson());
        List<SubjectiveQuestionContext> questions = new ArrayList<>();
        for (ExamPaperQuestion relation : examPaperQuestionRepository.findByPaperIdOrderBySortOrderAsc(attempt.getPaperId())) {
            Question question = questionRepository.findById(relation.getQuestionId()).orElse(null);
            if (question == null || isObjectiveQuestion(question.getQuestionType())) {
                continue;
            }
            BigDecimal maxScore = relation.getQuestionScore() == null ? BigDecimal.ZERO : relation.getQuestionScore();
            questions.add(new SubjectiveQuestionContext(
                    question.getId(),
                    question.getQuestionType(),
                    stripHtml(question.getStem()),
                    textFromJson(question.getAnswerJson()),
                    stripHtml(question.getAnalysis()),
                    answerByQuestionId.getOrDefault(question.getId(), ""),
                    maxScore
            ));
        }
        return questions;
    }

    private String buildGradingContext(ExamAttempt attempt, List<SubjectiveQuestionContext> questions) {
        ExamPaper paper = examPaperRepository.findById(attempt.getPaperId()).orElse(null);
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("paperTitle", paper == null ? "" : paper.getPaperTitle());
        context.put("attemptId", attempt.getId());
        context.put("taskId", attempt.getTaskId());
        context.put("studentId", attempt.getStudentId());
        context.put("questions", questions.stream().map(question -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("questionId", question.questionId());
            item.put("questionType", question.questionType());
            item.put("stem", trim(question.stem(), 500));
            item.put("referenceAnswer", trim(question.referenceAnswer(), 800));
            item.put("analysis", trim(question.analysis(), 500));
            item.put("studentAnswer", trim(question.studentAnswer(), 1200));
            item.put("maxScore", question.maxScore());
            return item;
        }).toList());
        return toJson(context);
    }

    private Map<String, Object> parseSuggestions(String raw, List<SubjectiveQuestionContext> contextQuestions) {
        JsonNode root = parseJson(raw);
        Map<Long, BigDecimal> maxScoreByQuestionId = new LinkedHashMap<>();
        for (SubjectiveQuestionContext question : contextQuestions) {
            maxScoreByQuestionId.put(question.questionId(), question.maxScore());
        }

        List<Map<String, Object>> questionResults = new ArrayList<>();
        JsonNode questions = root.path("questions");
        if (questions.isArray()) {
            for (JsonNode item : questions) {
                Long questionId = item.path("questionId").canConvertToLong() ? item.path("questionId").asLong() : null;
                if (questionId == null || !maxScoreByQuestionId.containsKey(questionId)) {
                    continue;
                }
                BigDecimal maxScore = maxScoreByQuestionId.get(questionId);
                BigDecimal score = clampScore(scoreValue(item), maxScore);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("questionId", questionId);
                result.put("score", score);
                result.put("maxScore", maxScore);
                result.put("comment", text(item.path("comment").asText(""), item.path("reason").asText("")));
                result.put("analysis", item.path("analysis").asText(""));
                questionResults.add(result);
            }
        }
        if (questionResults.isEmpty()) {
            throw new BusinessException(500, "AI 主观题批改未返回可用评分");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("questions", questionResults);
        result.put("overallComment", root.path("overallComment").asText(""));
        return result;
    }

    private static boolean isObjectiveQuestion(String type) {
        return "SINGLE".equalsIgnoreCase(type) || "MULTIPLE".equalsIgnoreCase(type) || "FILL".equalsIgnoreCase(type);
    }

    @SuppressWarnings("unchecked")
    private static Map<Long, String> parseAnswerMap(String answerJson) {
        if (answerJson == null || answerJson.isBlank()) {
            return Map.of();
        }
        try {
            List<Map<String, Object>> answers = MAPPER.readValue(answerJson, new TypeReference<>() {
            });
            Map<Long, String> result = new LinkedHashMap<>();
            for (Map<String, Object> answer : answers) {
                Object questionId = answer.get("questionId");
                if (questionId == null) {
                    continue;
                }
                Long id = questionId instanceof Number number ? number.longValue() : Long.valueOf(String.valueOf(questionId));
                result.put(id, String.valueOf(answer.getOrDefault("answer", "")));
            }
            return result;
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private static JsonNode parseJson(String raw) {
        String content = raw == null ? "" : raw.trim();
        if (content.startsWith("```")) {
            content = content.replaceFirst("^```(?:json)?", "").replaceFirst("```$", "").trim();
        }
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start >= 0 && end > start) {
            content = content.substring(start, end + 1);
        }
        try {
            return MAPPER.readTree(content);
        } catch (JsonProcessingException exception) {
            throw new BusinessException(500, "AI 主观题批改返回内容不是合法 JSON");
        }
    }

    private static BigDecimal scoreValue(JsonNode node) {
        JsonNode score = node.path("score");
        if (score.isNumber()) {
            return score.decimalValue();
        }
        if (score.isTextual() && !score.asText().isBlank()) {
            try {
                return new BigDecimal(score.asText());
            } catch (NumberFormatException ignored) {
            }
        }
        return BigDecimal.ZERO;
    }

    private static BigDecimal clampScore(BigDecimal score, BigDecimal maxScore) {
        BigDecimal safeScore = score == null ? BigDecimal.ZERO : score;
        BigDecimal safeMax = maxScore == null ? BigDecimal.ZERO : maxScore;
        if (safeScore.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (safeScore.compareTo(safeMax) > 0) {
            return safeMax;
        }
        return safeScore;
    }

    private static String textFromJson(String json) {
        if (json == null || json.isBlank()) {
            return "";
        }
        try {
            JsonNode node = MAPPER.readTree(json);
            if (node.isTextual()) {
                return node.asText();
            }
            if (node.isArray()) {
                List<String> values = new ArrayList<>();
                node.forEach(item -> values.add(item.isTextual() ? item.asText() : item.toString()));
                return String.join("；", values);
            }
            return node.toString();
        } catch (JsonProcessingException exception) {
            return json;
        }
    }

    private static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new BusinessException(500, "AI 主观题批改上下文序列化失败");
        }
    }

    private static String stripHtml(String value) {
        return value == null ? "" : value.replaceAll("<[^>]*>", "").replace("&nbsp;", " ").trim();
    }

    private static String trim(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength) + "...";
    }

    private static String text(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private record SubjectiveQuestionContext(
            Long questionId,
            String questionType,
            String stem,
            String referenceAnswer,
            String analysis,
            String studentAnswer,
            BigDecimal maxScore
    ) {
    }
}
