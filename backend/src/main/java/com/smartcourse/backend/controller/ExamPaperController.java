package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.entity.ExamPaper;
import com.smartcourse.backend.entity.ExamPaperQuestion;
import com.smartcourse.backend.entity.Question;
import com.smartcourse.backend.entity.TeachingClass;
import com.smartcourse.backend.repository.ExamPaperQuestionRepository;
import com.smartcourse.backend.repository.ExamPaperRepository;
import com.smartcourse.backend.repository.QuestionRepository;
import com.smartcourse.backend.repository.TeachingClassRepository;
import com.smartcourse.backend.service.AiPaperGenerateService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ExamPaperController {

    private final ExamPaperRepository examPaperRepository;
    private final ExamPaperQuestionRepository examPaperQuestionRepository;
    private final QuestionRepository questionRepository;
    private final TeachingClassRepository teachingClassRepository;
    private final AiPaperGenerateService aiPaperGenerateService;

    @Autowired
    public ExamPaperController(
            ExamPaperRepository examPaperRepository,
            ExamPaperQuestionRepository examPaperQuestionRepository,
            QuestionRepository questionRepository,
            TeachingClassRepository teachingClassRepository,
            AiPaperGenerateService aiPaperGenerateService
    ) {
        this.examPaperRepository = examPaperRepository;
        this.examPaperQuestionRepository = examPaperQuestionRepository;
        this.questionRepository = questionRepository;
        this.teachingClassRepository = teachingClassRepository;
        this.aiPaperGenerateService = aiPaperGenerateService;
    }

    public ExamPaperController(
            ExamPaperRepository examPaperRepository,
            ExamPaperQuestionRepository examPaperQuestionRepository,
            QuestionRepository questionRepository,
            AiPaperGenerateService aiPaperGenerateService
    ) {
        this(
                examPaperRepository,
                examPaperQuestionRepository,
                questionRepository,
                null,
                aiPaperGenerateService
        );
    }

    public ApiResponse<List<Map<String, Object>>> listPapers(Long classId) {
        List<ExamPaper> papers;
        if (classId != null) {
            papers = examPaperRepository.findByClassIdAndDeletedFalse(classId);
        } else {
            papers = examPaperRepository.findAll().stream()
                    .filter(p -> !Boolean.TRUE.equals(p.getDeleted()))
                    .collect(Collectors.toList());
        }
        return ApiResponse.success(toPaperList(papers));
    }

    public ApiResponse<ExamPaper> createPaper(Map<String, Object> body) {
        return ApiResponse.success(savePaper(body, RequestMaps.longValue(body, "createdBy"), false));
    }

    public ApiResponse<Void> deletePaper(Long id) {
        ExamPaper paper = examPaperRepository.findById(id)
                .orElseThrow(() -> new BusinessException(404, "试卷不存在"));
        paper.setDeleted(true);
        examPaperRepository.save(paper);
        return ApiResponse.success();
    }

    @GetMapping("/papers")
    public ApiResponse<List<Map<String, Object>>> listPapers(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(required = false) Long classId
    ) {
        Long teacherId = parseUserId(authorization);
        Set<Long> teacherClassIds = teacherClassIds(teacherId);
        List<ExamPaper> papers = examPaperRepository.findAll().stream()
                .filter(p -> !Boolean.TRUE.equals(p.getDeleted()))
                .filter(p -> isTeacherPaper(p, teacherId, teacherClassIds))
                .filter(p -> classId == null || classId.equals(p.getClassId()))
                .collect(Collectors.toList());

        return ApiResponse.success(toPaperList(papers));
    }

    private List<Map<String, Object>> toPaperList(List<ExamPaper> papers) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (ExamPaper paper : papers) {
            List<ExamPaperQuestion> relations = examPaperQuestionRepository
                    .findByPaperIdOrderBySortOrderAsc(paper.getId());

            BigDecimal questionTotalScore = BigDecimal.ZERO;
            List<Map<String, Object>> questions = new ArrayList<>();
            for (ExamPaperQuestion rel : relations) {
                Question question = questionRepository.findById(rel.getQuestionId()).orElse(null);
                if (question != null && !Boolean.TRUE.equals(question.getDeleted())) {
                    LinkedHashMap<String, Object> qm = new LinkedHashMap<>();
                    qm.put("id", question.getId());
                    qm.put("stem", question.getStem());
                    qm.put("questionType", question.getQuestionType());
                    qm.put("difficulty", question.getDifficulty());
                    qm.put("score", question.getScore());
                    qm.put("questionScore", rel.getQuestionScore());
                    qm.put("sortOrder", rel.getSortOrder());
                    qm.put("optionsJson", question.getOptionsJson());
                    qm.put("answerJson", question.getAnswerJson());
                    qm.put("analysis", question.getAnalysis());
                    questions.add(qm);
                    if (rel.getQuestionScore() != null) {
                        questionTotalScore = questionTotalScore.add(rel.getQuestionScore());
                    }
                }
            }

            LinkedHashMap<String, Object> pm = new LinkedHashMap<>();
            pm.put("id", paper.getId());
            pm.put("classId", paper.getClassId());
            pm.put("paperTitle", paper.getPaperTitle());
            pm.put("generateType", paper.getGenerateType());
            pm.put("totalScore", questionTotalScore.compareTo(BigDecimal.ZERO) > 0 ? questionTotalScore : paper.getTotalScore());
            pm.put("durationMinutes", paper.getDurationMinutes());
            pm.put("ruleJson", paper.getRuleJson());
            pm.put("createdBy", paper.getCreatedBy());
            pm.put("createdAt", paper.getCreatedAt());
            pm.put("updatedAt", paper.getUpdatedAt());
            pm.put("questions", questions);
            result.add(pm);
        }

        return result;
    }

    @PostMapping("/papers")
    public ApiResponse<ExamPaper> createPaper(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody Map<String, Object> body
    ) {
        Long teacherId = parseUserId(authorization);
        Long classId = RequestMaps.longValue(body, "classId");
        ensureTeacherClass(classId, teacherId);
        return ApiResponse.success(savePaper(body, teacherId, true));
    }

    private ExamPaper savePaper(Map<String, Object> body, Long createdBy, boolean validateQuestions) {
        Long classId = RequestMaps.longValue(body, "classId");
        String paperTitle = RequestMaps.string(body, "paperTitle");
        BigDecimal totalScore = RequestMaps.decimal(body, "totalScore");
        Integer durationMinutes = RequestMaps.intValue(body, "durationMinutes");
        String generateType = RequestMaps.string(body, "generateType");
        if (generateType == null) {
            generateType = "MANUAL";
        }

        // noinspection unchecked
        List<Map<String, Object>> questionItems = (List<Map<String, Object>>) body.get("questions");

        ExamPaper paper = new ExamPaper();
        paper.setClassId(classId);
        paper.setPaperTitle(paperTitle != null ? paperTitle : "未命名试卷");
        paper.setGenerateType(generateType);
        paper.setTotalScore(totalScore != null ? totalScore : BigDecimal.ZERO);
        paper.setDurationMinutes(durationMinutes);
        paper.setCreatedBy(createdBy);
        ExamPaper savedPaper = examPaperRepository.save(paper);

        if (questionItems != null) {
            Set<Long> teacherClassIds = validateQuestions ? teacherClassIds(createdBy) : Set.of();
            int sortOrder = 1;
            for (Map<String, Object> item : questionItems) {
                Long questionId = RequestMaps.longValue(item, "id");
                if (questionId == null) continue;
                if (validateQuestions) {
                    ensureTeacherQuestion(questionId, createdBy, teacherClassIds);
                }

                BigDecimal questionScore = RequestMaps.decimal(item, "questionScore");
                if (questionScore == null) {
                    questionScore = RequestMaps.decimal(item, "score");
                }
                if (questionScore == null) {
                    questionScore = BigDecimal.valueOf(5);
                }

                ExamPaperQuestion relation = new ExamPaperQuestion();
                relation.setPaperId(savedPaper.getId());
                relation.setQuestionId(questionId);
                relation.setQuestionScore(questionScore);
                relation.setSortOrder(sortOrder++);
                examPaperQuestionRepository.save(relation);
            }
        }

        return savedPaper;
    }

    @PostMapping("/papers/ai-generate")
    public ApiResponse<ExamPaper> generateAiPaper(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody Map<String, Object> body
    ) {
        Long teacherId = parseUserId(authorization);
        Long classId = RequestMaps.longValue(body, "classId");
        ensureTeacherClass(classId, teacherId);
        Map<String, Object> request = new LinkedHashMap<>(body);
        request.put("createdBy", teacherId);
        return ApiResponse.success(aiPaperGenerateService.generatePaper(request));
    }

    @DeleteMapping("/papers/{id}")
    public ApiResponse<Void> deletePaper(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long id
    ) {
        Long teacherId = parseUserId(authorization);
        Set<Long> teacherClassIds = teacherClassIds(teacherId);
        ExamPaper paper = examPaperRepository.findById(id)
                .filter(item -> !Boolean.TRUE.equals(item.getDeleted()))
                .filter(item -> isTeacherPaper(item, teacherId, teacherClassIds))
                .orElseThrow(() -> new BusinessException(404, "试卷不存在"));
        paper.setDeleted(true);
        examPaperRepository.save(paper);
        return ApiResponse.success();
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

    private void ensureTeacherQuestion(Long questionId, Long teacherId, Set<Long> teacherClassIds) {
        questionRepository.findById(questionId)
                .filter(question -> !Boolean.TRUE.equals(question.getDeleted()))
                .filter(question -> question.getClassId() == null
                        ? teacherId.equals(question.getCreatedBy())
                        : teacherClassIds.contains(question.getClassId()))
                .orElseThrow(() -> new BusinessException(5001, "题目不存在"));
    }

    private boolean isTeacherPaper(ExamPaper paper, Long teacherId, Set<Long> teacherClassIds) {
        if (teachingClassRepository == null) {
            return true;
        }
        if (paper.getClassId() != null) {
            return teacherClassIds.contains(paper.getClassId());
        }
        return teacherId.equals(paper.getCreatedBy());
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
