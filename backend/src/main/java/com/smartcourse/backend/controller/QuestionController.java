package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.common.PageResult;
import com.smartcourse.backend.dto.ApiRequests.CreateQuestionRequest;
import com.smartcourse.backend.dto.ApiRequests.GeneratePaperRequest;
import com.smartcourse.backend.dto.ApiRequests.SubmitExamRequest;
import com.smartcourse.backend.dto.ApiRequests.UpdateQuestionRequest;
import java.util.LinkedHashMap;
import com.smartcourse.backend.entity.ExamAttempt;
import com.smartcourse.backend.entity.ExamPaper;
import com.smartcourse.backend.entity.ExamPaperQuestion;
import com.smartcourse.backend.entity.LearningTask;
import com.smartcourse.backend.entity.Question;
import com.smartcourse.backend.entity.QuestionKnowledge;
import com.smartcourse.backend.entity.TeachingClass;
import com.smartcourse.backend.repository.ExamAttemptRepository;
import com.smartcourse.backend.repository.ExamPaperQuestionRepository;
import com.smartcourse.backend.repository.ExamPaperRepository;
import com.smartcourse.backend.repository.LearningTaskRepository;
import com.smartcourse.backend.repository.QuestionKnowledgeRepository;
import com.smartcourse.backend.repository.QuestionRepository;
import com.smartcourse.backend.repository.TeachingClassRepository;
import com.smartcourse.backend.service.AiExamGradingService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class QuestionController {

    private final QuestionRepository questionRepository;
    private final QuestionKnowledgeRepository questionKnowledgeRepository;
    private final ExamPaperRepository examPaperRepository;
    private final ExamPaperQuestionRepository examPaperQuestionRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final LearningTaskRepository learningTaskRepository;
    private final TeachingClassRepository teachingClassRepository;
    private final AiExamGradingService aiExamGradingService;

    @Autowired
    public QuestionController(
            QuestionRepository questionRepository,
            QuestionKnowledgeRepository questionKnowledgeRepository,
            ExamPaperRepository examPaperRepository,
            ExamPaperQuestionRepository examPaperQuestionRepository,
            ExamAttemptRepository examAttemptRepository,
            LearningTaskRepository learningTaskRepository,
            TeachingClassRepository teachingClassRepository,
            AiExamGradingService aiExamGradingService
    ) {
        this.questionRepository = questionRepository;
        this.questionKnowledgeRepository = questionKnowledgeRepository;
        this.examPaperRepository = examPaperRepository;
        this.examPaperQuestionRepository = examPaperQuestionRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.learningTaskRepository = learningTaskRepository;
        this.teachingClassRepository = teachingClassRepository;
        this.aiExamGradingService = aiExamGradingService;
    }

    public QuestionController(
            QuestionRepository questionRepository,
            QuestionKnowledgeRepository questionKnowledgeRepository,
            ExamPaperRepository examPaperRepository,
            ExamPaperQuestionRepository examPaperQuestionRepository,
            ExamAttemptRepository examAttemptRepository,
            LearningTaskRepository learningTaskRepository,
            AiExamGradingService aiExamGradingService
    ) {
        this(
                questionRepository,
                questionKnowledgeRepository,
                examPaperRepository,
                examPaperQuestionRepository,
                examAttemptRepository,
                learningTaskRepository,
                null,
                aiExamGradingService
        );
    }

    public ApiResponse<Question> createQuestion(CreateQuestionRequest request) {
        return createQuestion("Bearer user-" + request.createdBy(), request);
    }

    public ApiResponse<PageResult<Map<String, Object>>> listQuestions(
            Integer page,
            Integer pageSize,
            Long classId,
            String questionType,
            String difficulty
    ) {
        return listQuestions("Bearer user-0", page, pageSize, classId, questionType, difficulty);
    }

    public ApiResponse<ExamPaper> generatePaper(GeneratePaperRequest request) {
        return generatePaper("Bearer user-" + request.createdBy(), request);
    }

    public ApiResponse<Question> getQuestion(Long questionId) {
        return getQuestion("Bearer user-0", questionId);
    }

    public ApiResponse<Question> updateQuestion(Long questionId, UpdateQuestionRequest request) {
        return updateQuestion("Bearer user-0", questionId, request);
    }

    public ApiResponse<Void> deleteQuestion(Long questionId) {
        return deleteQuestion("Bearer user-0", questionId);
    }

    @PostMapping("/questions")
    public ApiResponse<Question> createQuestion(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody CreateQuestionRequest request
    ) {
        Long teacherId = parseUserId(authorization);
        ensureTeacherClass(request.classId(), teacherId);
        Question question = new Question();
        question.setClassId(request.classId());
        question.setCatalogNodeId(request.catalogNodeId());
        question.setQuestionType(request.questionType());
        question.setStem(request.stem());
        question.setOptionsJson(RequestMaps.json(request.options()));
        question.setAnswerJson(RequestMaps.json(request.answer()));
        question.setAnalysis(request.analysis());
        question.setDifficulty(request.difficulty());
        question.setScore(request.score());
        question.setCodingLanguage(request.codingLanguage());
        question.setJudgeConfigJson(request.testCases());
        question.setStatus("PUBLISHED");
        question.setCreatedBy(teacherId);
        Question saved = questionRepository.save(question);

        if (request.knowledgeNodeIds() != null) {
            for (Long id : request.knowledgeNodeIds()) {
                QuestionKnowledge relation = new QuestionKnowledge();
                relation.setQuestionId(saved.getId());
                relation.setNodeId(id);
                relation.setRelevance(BigDecimal.ONE);
                relation.setCreatedAt(LocalDateTime.now());
                questionKnowledgeRepository.save(relation);
            }
        }
        return ApiResponse.success(saved);
    }

    @GetMapping("/questions")
    public ApiResponse<PageResult<Map<String, Object>>> listQuestions(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize,
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) String questionType,
            @RequestParam(required = false) String difficulty
    ) {
        Long teacherId = parseUserId(authorization);
        Set<Long> teacherClassIds = teacherClassIds(teacherId);
        List<Map<String, Object>> records = questionRepository.findAll().stream()
                .filter(q -> !Boolean.TRUE.equals(q.getDeleted()))
                .filter(q -> isTeacherQuestion(q, teacherId, teacherClassIds))
                .filter(q -> classId == null || classId.equals(q.getClassId()))
                .filter(q -> questionType == null || questionType.isBlank() || questionType.equalsIgnoreCase(q.getQuestionType()))
                .filter(q -> difficulty == null || difficulty.isBlank() || difficulty.equalsIgnoreCase(q.getDifficulty()))
                .sorted((a, b) -> Long.compare(b.getId(), a.getId()))
                .map(this::toQuestionListItem)
                .toList();
        return ApiResponse.success(new PageResult<>(records, page, pageSize, (long) records.size()));
    }

    private Map<String, Object> toQuestionListItem(Question question) {
        LinkedHashMap<String, Object> item = new LinkedHashMap<>();
        item.put("id", question.getId());
        item.put("classId", question.getClassId());
        item.put("catalogNodeId", question.getCatalogNodeId());
        item.put("questionType", question.getQuestionType());
        item.put("stem", question.getStem());
        item.put("optionsJson", question.getOptionsJson());
        item.put("answerJson", question.getAnswerJson());
        item.put("analysis", question.getAnalysis());
        item.put("difficulty", question.getDifficulty());
        item.put("score", question.getScore());
        item.put("codingLanguage", question.getCodingLanguage());
        item.put("judgeConfigJson", question.getJudgeConfigJson());
        item.put("status", question.getStatus());
        item.put("createdBy", question.getCreatedBy());
        item.put("createdAt", question.getCreatedAt());
        item.put("updatedAt", question.getUpdatedAt());
        item.put("usageCount", calculateQuestionUsageCount(question.getId()));
        item.put("successRate", calculateQuestionSuccessRate(question.getId()));
        return item;
    }

    private int calculateQuestionUsageCount(Long questionId) {
        if (questionId == null) {
            return 0;
        }
        int count = 0;
        for (ExamPaperQuestion relation : examPaperQuestionRepository.findByQuestionId(questionId)) {
            if (relation.getPaperId() == null) {
                continue;
            }
            count += (int) learningTaskRepository.findByPaperIdAndDeletedFalse(relation.getPaperId()).stream()
                    .filter(this::isPublishedTask)
                    .count();
        }
        return count;
    }

    private boolean isPublishedTask(LearningTask task) {
        if (task == null || Boolean.TRUE.equals(task.getDeleted())) {
            return false;
        }
        String status = task.getStatus();
        return status != null && !status.isBlank() && !"DRAFT".equalsIgnoreCase(status);
    }

    private int calculateQuestionSuccessRate(Long questionId) {
        if (questionId == null) {
            return 0;
        }
        int answered = 0;
        int correct = 0;
        for (ExamAttempt attempt : examAttemptRepository.findAll()) {
            if (attempt.getAnswerJson() == null || attempt.getAnswerJson().isBlank()) {
                continue;
            }
            for (Map<String, Object> answer : parseAttemptAnswerItems(attempt.getAnswerJson())) {
                Long answerQuestionId = longValue(answer.get("questionId"));
                if (!questionId.equals(answerQuestionId)) {
                    continue;
                }
                answered++;
                if (isAnswerCorrect(answer)) {
                    correct++;
                }
            }
        }
        return answered == 0 ? 0 : Math.round(correct * 100f / answered);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> parseAttemptAnswerItems(String answerJson) {
        try {
            Object value = new com.fasterxml.jackson.databind.ObjectMapper().readValue(answerJson, Object.class);
            if (value instanceof List<?> list) {
                return list.stream()
                        .filter(Map.class::isInstance)
                        .map(item -> (Map<String, Object>) item)
                        .toList();
            }
        } catch (Exception ignored) {
        }
        return List.of();
    }

    private boolean isAnswerCorrect(Map<String, Object> answer) {
        Object correct = answer.get("correct");
        if (correct instanceof Boolean value) {
            return value;
        }
        BigDecimal score = decimalValue(answer.get("score"));
        BigDecimal maxScore = decimalValue(answer.get("maxScore"));
        return score != null && maxScore != null && maxScore.compareTo(BigDecimal.ZERO) > 0 && score.compareTo(maxScore) >= 0;
    }

    private Long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private BigDecimal decimalValue(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text);
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    @PostMapping("/exam-papers/generate")
    public ApiResponse<ExamPaper> generatePaper(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody GeneratePaperRequest request
    ) {
        Long teacherId = parseUserId(authorization);
        ensureTeacherClass(request.classId(), teacherId);
        Set<Long> teacherClassIds = teacherClassIds(teacherId);
        List<Question> questions = questionRepository.findAll().stream()
                .filter(question -> !Boolean.TRUE.equals(question.getDeleted()))
                .filter(question -> isTeacherQuestion(question, teacherId, teacherClassIds))
                .filter(question -> request.classId() == null || request.classId().equals(question.getClassId()))
                .collect(Collectors.toCollection(ArrayList::new));
        if (questions.isEmpty()) {
            throw new BusinessException(5003, "满足条件的题目不足");
        }

        ExamPaper paper = new ExamPaper();
        paper.setClassId(request.classId());
        paper.setPaperTitle(request.paperTitle());
        paper.setGenerateType(request.generateType());
        paper.setTotalScore(request.totalScore());
        paper.setDurationMinutes(request.durationMinutes());
        LinkedHashMap<String, Object> rule = new LinkedHashMap<>();
        if (request.singleCount() != null) rule.put("singleCount", request.singleCount());
        if (request.multipleCount() != null) rule.put("multipleCount", request.multipleCount());
        if (request.fillCount() != null) rule.put("fillCount", request.fillCount());
        if (request.shortCount() != null) rule.put("shortCount", request.shortCount());
        if (request.codingCount() != null) rule.put("codingCount", request.codingCount());
        if (request.knowledgeNodeIds() != null) rule.put("knowledgeNodeIds", request.knowledgeNodeIds());
        if (request.easyRatio() != null) rule.put("easyRatio", request.easyRatio());
        if (request.mediumRatio() != null) rule.put("mediumRatio", request.mediumRatio());
        if (request.hardRatio() != null) rule.put("hardRatio", request.hardRatio());
        paper.setRuleJson(RequestMaps.json(rule));
        paper.setCreatedBy(teacherId);
        ExamPaper savedPaper = examPaperRepository.save(paper);

        int sort = 1;
        for (Question question : questions.subList(0, Math.min(questions.size(), 10))) {
            ExamPaperQuestion paperQuestion = new ExamPaperQuestion();
            paperQuestion.setPaperId(savedPaper.getId());
            paperQuestion.setQuestionId(question.getId());
            paperQuestion.setQuestionScore(question.getScore());
            paperQuestion.setSortOrder(sort++);
            examPaperQuestionRepository.save(paperQuestion);
        }
        return ApiResponse.success(savedPaper);
    }

    @PostMapping("/exam-papers/{paperId}/attempts")
    public ApiResponse<ExamAttempt> submitExam(@PathVariable Long paperId, @RequestBody SubmitExamRequest request) {
        examPaperRepository.findById(paperId)
                .orElseThrow(() -> new BusinessException(404, "数据不存在"));
        Long taskId = request.taskId();
        Long studentId = request.studentId();
        examAttemptRepository.findByTaskIdAndStudentId(taskId, studentId)
                .ifPresent(existing -> {
                    throw new BusinessException(5004, "测验已提交");
                });

        BigDecimal objectiveScore = gradeObjectiveAnswers(paperId, request.answers());
        List<Map<String, Object>> answerResults = buildAnswerResults(paperId, request.answers());

        ExamAttempt attempt = new ExamAttempt();
        attempt.setPaperId(paperId);
        attempt.setTaskId(taskId);
        attempt.setStudentId(studentId);
        attempt.setAnswerJson(RequestMaps.json(answerResults));
        attempt.setStartedAt(LocalDateTime.now());
        attempt.setSubmittedAt(LocalDateTime.now());
        attempt.setObjectiveScore(objectiveScore);
        attempt.setSubjectiveScore(BigDecimal.ZERO);
        attempt.setTotalScore(objectiveScore);
        attempt.setStatus("SUBMITTED");
        ExamAttempt saved = examAttemptRepository.save(attempt);
        updateExamTaskReviewStatus(taskId);

        return ApiResponse.success(saved);
    }

    @PutMapping("/exam-attempts/{attemptId}/grade")
    public ApiResponse<ExamAttempt> gradeExamAttempt(@PathVariable Long attemptId, @RequestBody Map<String, Object> body) {
        ExamAttempt attempt = examAttemptRepository.findById(attemptId)
                .orElseThrow(() -> new BusinessException(4003, "提交记录不存在"));
        BigDecimal objectiveScore = RequestMaps.decimal(body, "objectiveScore");
        BigDecimal subjectiveScore = RequestMaps.decimal(body, "subjectiveScore");
        BigDecimal totalScore = RequestMaps.decimal(body, "totalScore");
        if (objectiveScore != null) {
            attempt.setObjectiveScore(objectiveScore);
        }
        if (subjectiveScore != null) {
            attempt.setSubjectiveScore(subjectiveScore);
        }
        if (totalScore != null) {
            attempt.setTotalScore(totalScore);
        } else {
            BigDecimal objective = attempt.getObjectiveScore() == null ? BigDecimal.ZERO : attempt.getObjectiveScore();
            BigDecimal subjective = attempt.getSubjectiveScore() == null ? BigDecimal.ZERO : attempt.getSubjectiveScore();
            attempt.setTotalScore(objective.add(subjective));
        }
        Object answers = body.get("answers");
        if (answers != null) {
            attempt.setAnswerJson(RequestMaps.json(answers));
        }
        attempt.setStatus("GRADED");
        ExamAttempt saved = examAttemptRepository.save(attempt);
        updateExamTaskReviewStatus(saved.getTaskId());
        return ApiResponse.success(saved);
    }

    @PostMapping("/exam-attempts/{attemptId}/ai-grade")
    public ApiResponse<Map<String, Object>> aiGradeExamAttempt(@PathVariable Long attemptId) {
        return ApiResponse.success(aiExamGradingService.generateSuggestions(attemptId));
    }

    private void updateExamTaskReviewStatus(Long taskId) {
        learningTaskRepository.findById(taskId).ifPresent(task -> {
            if ("GRADED".equals(task.getStatus())) {
                return;
            }
            if (task.getDeadlineAt() == null || LocalDateTime.now().isBefore(task.getDeadlineAt())) {
                task.setStatus("PUBLISHED");
                learningTaskRepository.save(task);
                return;
            }
            boolean hasPendingAttempt = examAttemptRepository.findByTaskIdOrderBySubmittedAtDesc(taskId).stream()
                    .anyMatch(attempt -> attempt.getStudentId() != null && !"GRADED".equals(attempt.getStatus()));
            task.setStatus(hasPendingAttempt ? "PUBLISHED" : "READY_TO_PUBLISH");
            learningTaskRepository.save(task);
        });
    }

    private List<Map<String, Object>> buildAnswerResults(Long paperId, List<com.smartcourse.backend.dto.ApiRequests.ExamAnswer> answers) {
        java.util.Map<Long, String> rawAnswerMap = new java.util.HashMap<>();
        if (answers != null) {
            for (com.smartcourse.backend.dto.ApiRequests.ExamAnswer answer : answers) {
                rawAnswerMap.put(answer.questionId(), answer.answer() == null ? "" : answer.answer());
            }
        }
        List<Map<String, Object>> results = new ArrayList<>();
        for (ExamPaperQuestion paperQuestion : examPaperQuestionRepository.findByPaperIdOrderBySortOrderAsc(paperId)) {
            Question question = questionRepository.findById(paperQuestion.getQuestionId()).orElse(null);
            if (question == null) {
                continue;
            }
            String type = question.getQuestionType();
            String studentAnswer = rawAnswerMap.getOrDefault(question.getId(), "");
            boolean objective = "SINGLE".equalsIgnoreCase(type) || "MULTIPLE".equalsIgnoreCase(type) || "FILL".equalsIgnoreCase(type);
            boolean correct = objective && !studentAnswer.isBlank() && isObjectiveAnswerCorrect(type, question.getAnswerJson(), normalize(studentAnswer));
            BigDecimal maxScore = paperQuestion.getQuestionScore() == null ? BigDecimal.ZERO : paperQuestion.getQuestionScore();

            LinkedHashMap<String, Object> item = new LinkedHashMap<>();
            item.put("questionId", question.getId());
            item.put("answer", studentAnswer);
            item.put("maxScore", maxScore);
            item.put("objective", objective);
            if (objective) {
                item.put("correct", correct);
                item.put("score", correct ? maxScore : BigDecimal.ZERO);
            }
            results.add(item);
        }
        return results;
    }

    private BigDecimal calculatePaperTotalScore(Long paperId) {
        if (paperId == null) {
            return BigDecimal.ZERO;
        }
        return examPaperQuestionRepository.findByPaperIdOrderBySortOrderAsc(paperId).stream()
                .map(ExamPaperQuestion::getQuestionScore)
                .filter(score -> score != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal gradeObjectiveAnswers(Long paperId, List<com.smartcourse.backend.dto.ApiRequests.ExamAnswer> answers) {
        if (answers == null || answers.isEmpty()) {
            return BigDecimal.ZERO;
        }
        java.util.Map<Long, String> studentAnswerMap = new java.util.HashMap<>();
        for (com.smartcourse.backend.dto.ApiRequests.ExamAnswer answer : answers) {
            studentAnswerMap.put(answer.questionId(), normalize(answer.answer()));
        }

        List<ExamPaperQuestion> paperQuestions = examPaperQuestionRepository.findByPaperIdOrderBySortOrderAsc(paperId);
        BigDecimal total = BigDecimal.ZERO;
        for (ExamPaperQuestion paperQuestion : paperQuestions) {
            Question question = questionRepository.findById(paperQuestion.getQuestionId()).orElse(null);
            if (question == null) {
                continue;
            }
            String type = question.getQuestionType();
            if (!"SINGLE".equalsIgnoreCase(type) && !"MULTIPLE".equalsIgnoreCase(type) && !"FILL".equalsIgnoreCase(type)) {
                continue;
            }
            String studentAnswer = studentAnswerMap.getOrDefault(question.getId(), "");
            if (studentAnswer.isEmpty()) {
                continue;
            }
            if (isObjectiveAnswerCorrect(type, question.getAnswerJson(), studentAnswer)) {
                total = total.add(paperQuestion.getQuestionScore() == null ? BigDecimal.ZERO : paperQuestion.getQuestionScore());
            }
        }
        return total;
    }

    private boolean isObjectiveAnswerCorrect(String type, String answerJson, String normalizedStudent) {
        java.util.List<String> accepted = parseAcceptedAnswers(answerJson);
        if (accepted.isEmpty()) {
            return false;
        }
        if ("MULTIPLE".equalsIgnoreCase(type)) {
            String studentSorted = normalizedStudent.replaceAll("[^a-z0-9]", "");
            char[] sorted = studentSorted.toCharArray();
            java.util.Arrays.sort(sorted);
            String studentSortedStr = new String(sorted);
            for (String option : accepted) {
                String optionSorted = normalize(option).replaceAll("[^a-z0-9]", "");
                char[] optionChars = optionSorted.toCharArray();
                java.util.Arrays.sort(optionChars);
                if (studentSortedStr.equals(new String(optionChars))) {
                    return true;
                }
            }
            return false;
        }
        if ("FILL".equalsIgnoreCase(type)) {
            for (String option : accepted) {
                if (normalize(option).equals(normalizedStudent)) {
                    return true;
                }
            }
            return false;
        }
        for (String option : accepted) {
            if (normalize(option).equals(normalizedStudent)) {
                return true;
            }
        }
        return false;
    }

    private java.util.List<String> parseAcceptedAnswers(String answerJson) {
        java.util.List<String> accepted = new java.util.ArrayList<>();
        if (answerJson == null || answerJson.isBlank()) {
            return accepted;
        }
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            Object parsed = mapper.readValue(answerJson, Object.class);
            collectAnswers(parsed, accepted);
        } catch (Exception ignore) {
            accepted.add(answerJson);
        }
        return accepted;
    }

    private void collectAnswers(Object value, java.util.List<String> sink) {
        if (value == null) {
            return;
        }
        if (value instanceof java.util.List<?> list) {
            for (Object item : list) {
                collectAnswers(item, sink);
            }
        } else if (value instanceof java.util.Map<?, ?> map) {
            Object answer = map.get("answer");
            if (answer != null) {
                sink.add(String.valueOf(answer));
            } else {
                for (Object item : map.values()) {
                    collectAnswers(item, sink);
                }
            }
        } else {
            sink.add(String.valueOf(value));
        }
    }

    private String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").toLowerCase();
    }

    @GetMapping("/questions/{questionId}")
    public ApiResponse<Question> getQuestion(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long questionId
    ) {
        Long teacherId = parseUserId(authorization);
        Question question = findTeacherQuestion(questionId, teacherId);
        return ApiResponse.success(question);
    }

    @PutMapping("/questions/{questionId}")
    public ApiResponse<Question> updateQuestion(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long questionId,
            @RequestBody UpdateQuestionRequest request
    ) {
        Long teacherId = parseUserId(authorization);
        Question question = findTeacherQuestion(questionId, teacherId);
        question.setCatalogNodeId(request.catalogNodeId());
        if (request.questionType() != null) {
            question.setQuestionType(request.questionType());
        }
        if (request.stem() != null) {
            question.setStem(request.stem());
        }
        if (request.options() != null) {
            question.setOptionsJson(RequestMaps.json(request.options()));
        }
        if (request.answer() != null) {
            question.setAnswerJson(RequestMaps.json(request.answer()));
        }
        if (request.analysis() != null) {
            question.setAnalysis(request.analysis());
        }
        if (request.difficulty() != null) {
            question.setDifficulty(request.difficulty());
        }
        if (request.score() != null) {
            question.setScore(request.score());
        }
        if (request.codingLanguage() != null) {
            question.setCodingLanguage(request.codingLanguage());
        }
        if (request.testCases() != null) {
            question.setJudgeConfigJson(request.testCases());
        }
        Question saved = questionRepository.save(question);

        if (request.knowledgeNodeIds() != null) {
            questionKnowledgeRepository.deleteByQuestionId(questionId);
            for (Long id : request.knowledgeNodeIds()) {
                QuestionKnowledge relation = new QuestionKnowledge();
                relation.setQuestionId(saved.getId());
                relation.setNodeId(id);
                relation.setRelevance(BigDecimal.ONE);
                relation.setCreatedAt(LocalDateTime.now());
                questionKnowledgeRepository.save(relation);
            }
        }
        return ApiResponse.success(saved);
    }

    @DeleteMapping("/questions/{questionId}")
    public ApiResponse<Void> deleteQuestion(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long questionId
    ) {
        Long teacherId = parseUserId(authorization);
        Question question = findTeacherQuestion(questionId, teacherId);
        question.setDeleted(true);
        questionRepository.save(question);
        return ApiResponse.success();
    }

    private Question findTeacherQuestion(Long questionId, Long teacherId) {
        Set<Long> teacherClassIds = teacherClassIds(teacherId);
        return questionRepository.findById(questionId)
                .filter(question -> !Boolean.TRUE.equals(question.getDeleted()))
                .filter(question -> isTeacherQuestion(question, teacherId, teacherClassIds))
                .orElseThrow(() -> new BusinessException(5001, "题目不存在"));
    }

    private boolean isTeacherQuestion(Question question, Long teacherId, Set<Long> teacherClassIds) {
        if (teachingClassRepository == null) {
            return true;
        }
        if (question.getClassId() != null) {
            return teacherClassIds.contains(question.getClassId());
        }
        return teacherId.equals(question.getCreatedBy());
    }

    private void ensureTeacherClass(Long classId, Long teacherId) {
        if (classId == null) {
            return;
        }
        if (teachingClassRepository == null) {
            return;
        }
        teachingClassRepository.findById(classId)
                .filter(teachingClass -> !Boolean.TRUE.equals(teachingClass.getDeleted()))
                .filter(teachingClass -> teacherId.equals(teachingClass.getTeacherId()))
                .orElseThrow(() -> new BusinessException(404, "班级不存在"));
    }

    private Set<Long> teacherClassIds(Long teacherId) {
        if (teachingClassRepository == null) {
            return Set.of();
        }
        return teachingClassRepository.findByTeacherIdAndDeletedFalse(teacherId).stream()
                .filter(teachingClass -> !"IMPORTED".equals(teachingClass.getClassType()))
                .map(TeachingClass::getId)
                .collect(Collectors.toSet());
    }

    private Long parseUserId(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer user-")) {
            throw new BusinessException(401, "未登录或登录已过期");
        }
        return Long.valueOf(authorization.substring("Bearer user-".length()));
    }
}
