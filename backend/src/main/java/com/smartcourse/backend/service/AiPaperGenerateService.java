package com.smartcourse.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.entity.ExamPaper;
import com.smartcourse.backend.entity.ExamPaperQuestion;
import com.smartcourse.backend.entity.Question;
import com.smartcourse.backend.entity.QuestionKnowledge;
import com.smartcourse.backend.repository.ExamPaperQuestionRepository;
import com.smartcourse.backend.repository.ExamPaperRepository;
import com.smartcourse.backend.repository.QuestionKnowledgeRepository;
import com.smartcourse.backend.repository.QuestionRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AiPaperGenerateService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_CANDIDATE_QUESTIONS = 120;
    private static final String SYSTEM_PROMPT = """
            你是智能组卷助手。请根据教师设置的课程、题型数量、难度比例、知识点范围，
            从候选题库中选择最合适的题目组成一张试卷。
            只允许选择候选题库中存在的 questionId，不能编造题目 ID，不能生成新题。
            优先保证题型数量匹配、知识点覆盖均衡、难度分布合理，并避免重复题目。
            只输出 JSON，不要 Markdown，不要解释，不要代码块。
            JSON 格式：
            {"paperTitle":"试卷标题","durationMinutes":60,"totalScore":100,
             "questions":[{"questionId":1,"questionScore":5,"reason":"选择理由"}]}
            """;

    private final DifyGatewayService difyGatewayService;
    private final QuestionRepository questionRepository;
    private final QuestionKnowledgeRepository questionKnowledgeRepository;
    private final ExamPaperRepository examPaperRepository;
    private final ExamPaperQuestionRepository examPaperQuestionRepository;

    @Value("${dify.base-url:http://localhost/v1}")
    private String difyBaseUrl;

    @Value("${dify.paper-generate-workflow-key:}")
    private String difyPaperGenerateWorkflowKey;

    public AiPaperGenerateService(
            DifyGatewayService difyGatewayService,
            QuestionRepository questionRepository,
            QuestionKnowledgeRepository questionKnowledgeRepository,
            ExamPaperRepository examPaperRepository,
            ExamPaperQuestionRepository examPaperQuestionRepository
    ) {
        this.difyGatewayService = difyGatewayService;
        this.questionRepository = questionRepository;
        this.questionKnowledgeRepository = questionKnowledgeRepository;
        this.examPaperRepository = examPaperRepository;
        this.examPaperQuestionRepository = examPaperQuestionRepository;
    }

    @Transactional
    public ExamPaper generatePaper(Map<String, Object> request) {
        if (difyPaperGenerateWorkflowKey == null || difyPaperGenerateWorkflowKey.isBlank()) {
            throw new BusinessException(500, "AI 组卷工作流未配置");
        }

        Long classId = longValue(request.get("classId"));
        Long createdBy = longValue(request.get("createdBy"));
        if (classId == null) {
            throw new BusinessException(400, "请选择课程");
        }
        if (createdBy == null) {
            throw new BusinessException(400, "缺少创建人信息");
        }

        List<Question> candidates = loadCandidateQuestions(classId, longList(request.get("knowledgeNodeIds")));
        if (candidates.isEmpty()) {
            throw new BusinessException(400, "当前课程题库中暂无可用于 AI 组卷的题目");
        }

        String rawResult = difyGatewayService.runWorkflow(
                difyBaseUrl,
                difyPaperGenerateWorkflowKey,
                Map.of(
                        "system_prompt", SYSTEM_PROMPT,
                        "paper_context", buildPaperContext(request, candidates)
                )
        );

        JsonNode result = parseJson(rawResult);
        List<SelectedQuestion> selectedQuestions = parseSelectedQuestions(result, candidates);
        if (selectedQuestions.isEmpty()) {
            throw new BusinessException(500, "AI 未返回可用题目，请调整组卷条件后重试");
        }

        ExamPaper paper = new ExamPaper();
        paper.setClassId(classId);
        paper.setPaperTitle(text(result.path("paperTitle").asText(null), text(request.get("paperTitle"), "AI 智能组卷")));
        paper.setGenerateType("AI");
        paper.setDurationMinutes(result.path("durationMinutes").isNumber()
                ? result.path("durationMinutes").asInt()
                : intValue(request.get("durationMinutes"), 60));
        paper.setCreatedBy(createdBy);
        paper.setTotalScore(selectedQuestions.stream()
                .map(SelectedQuestion::questionScore)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        paper.setRuleJson(toJson(Map.of(
                "request", request,
                "aiResult", result
        )));
        ExamPaper savedPaper = examPaperRepository.save(paper);

        int sortOrder = 1;
        for (SelectedQuestion selectedQuestion : selectedQuestions) {
            ExamPaperQuestion relation = new ExamPaperQuestion();
            relation.setPaperId(savedPaper.getId());
            relation.setQuestionId(selectedQuestion.questionId());
            relation.setQuestionScore(selectedQuestion.questionScore());
            relation.setSortOrder(sortOrder++);
            examPaperQuestionRepository.save(relation);
        }

        return savedPaper;
    }

    private List<Question> loadCandidateQuestions(Long classId, List<Long> knowledgeNodeIds) {
        List<Question> questions = new ArrayList<>(questionRepository.findByClassIdAndDeletedFalse(classId));
        if (!knowledgeNodeIds.isEmpty()) {
            Set<Long> allowedQuestionIds = new HashSet<>();
            for (Long nodeId : knowledgeNodeIds) {
                questionKnowledgeRepository.findByNodeId(nodeId).stream()
                        .map(QuestionKnowledge::getQuestionId)
                        .forEach(allowedQuestionIds::add);
            }
            questions.removeIf(question -> !allowedQuestionIds.contains(question.getId()));
        }
        questions.sort((left, right) -> Long.compare(left.getId(), right.getId()));
        return questions.stream().limit(MAX_CANDIDATE_QUESTIONS).toList();
    }

    private String buildPaperContext(Map<String, Object> request, List<Question> candidates) {
        List<Map<String, Object>> candidateItems = candidates.stream()
                .map(question -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("questionId", question.getId());
                    item.put("type", question.getQuestionType());
                    item.put("difficulty", question.getDifficulty());
                    item.put("score", question.getScore());
                    item.put("stem", trim(question.getStem(), 240));
                    item.put("analysis", trim(question.getAnalysis(), 120));
                    return item;
                })
                .toList();

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("paperTitle", request.get("paperTitle"));
        context.put("classId", request.get("classId"));
        context.put("durationMinutes", request.get("durationMinutes"));
        context.put("totalScore", request.get("totalScore"));
        context.put("questionTypeCounts", request.get("questionTypeCounts"));
        context.put("difficultyRatios", request.get("difficultyRatios"));
        context.put("knowledgeNodeIds", request.get("knowledgeNodeIds"));
        context.put("candidateQuestions", candidateItems);
        return toJson(context);
    }

    private List<SelectedQuestion> parseSelectedQuestions(JsonNode result, List<Question> candidates) {
        Map<Long, Question> candidateById = new LinkedHashMap<>();
        for (Question candidate : candidates) {
            candidateById.put(candidate.getId(), candidate);
        }

        List<SelectedQuestion> selected = new ArrayList<>();
        Set<Long> seenIds = new LinkedHashSet<>();
        JsonNode questions = result.path("questions");
        if (!questions.isArray()) {
            return selected;
        }

        for (JsonNode node : questions) {
            Long questionId = node.path("questionId").canConvertToLong() ? node.path("questionId").asLong() : null;
            if (questionId == null || seenIds.contains(questionId) || !candidateById.containsKey(questionId)) {
                continue;
            }
            Question candidate = candidateById.get(questionId);
            BigDecimal score = node.path("questionScore").isNumber()
                    ? node.path("questionScore").decimalValue()
                    : candidate.getScore();
            if (score == null || score.compareTo(BigDecimal.ZERO) <= 0) {
                score = BigDecimal.valueOf(5);
            }
            selected.add(new SelectedQuestion(questionId, score));
            seenIds.add(questionId);
        }
        return selected;
    }

    private JsonNode parseJson(String raw) {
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
            throw new BusinessException(500, "AI 组卷返回内容不是合法 JSON");
        }
    }

    private static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new BusinessException(500, "AI 组卷上下文序列化失败");
        }
    }

    private static String trim(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength) + "...";
    }

    private static String text(Object value, String fallback) {
        String text = value == null ? "" : String.valueOf(value).trim();
        return text.isBlank() ? fallback : text;
    }

    private static Long longValue(Object value) {
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        return value instanceof Number number ? number.longValue() : Long.valueOf(String.valueOf(value));
    }

    private static Integer intValue(Object value, int fallback) {
        if (value == null || String.valueOf(value).isBlank()) {
            return fallback;
        }
        return value instanceof Number number ? number.intValue() : Integer.valueOf(String.valueOf(value));
    }

    @SuppressWarnings("unchecked")
    private static List<Long> longList(Object value) {
        if (!(value instanceof List<?> values)) {
            return List.of();
        }
        return values.stream()
                .map(AiPaperGenerateService::longValue)
                .filter(item -> item != null)
                .toList();
    }

    private record SelectedQuestion(Long questionId, BigDecimal questionScore) {
    }
}
