package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.common.PageResult;
import com.smartcourse.backend.dto.ApiRequests.CreateTaskRequest;
import com.smartcourse.backend.dto.ApiRequests.GradeSubmissionRequest;
import com.smartcourse.backend.dto.ApiRequests.SubmitTaskRequest;
import com.smartcourse.backend.dto.ApiRequests.UpdateTaskRequest;
import com.smartcourse.backend.entity.ClassStudent;
import com.smartcourse.backend.entity.ExamAttempt;
import com.smartcourse.backend.entity.ExamPaper;
import com.smartcourse.backend.entity.ExamPaperQuestion;
import com.smartcourse.backend.entity.GradeItem;
import com.smartcourse.backend.entity.Question;
import com.smartcourse.backend.entity.LearningTask;
import com.smartcourse.backend.entity.TaskSubmission;
import com.smartcourse.backend.entity.TeachingClass;
import com.smartcourse.backend.repository.ClassStudentRepository;
import com.smartcourse.backend.repository.ExamAttemptRepository;
import com.smartcourse.backend.repository.ExamPaperQuestionRepository;
import com.smartcourse.backend.repository.ExamPaperRepository;
import com.smartcourse.backend.repository.GradeItemRepository;
import com.smartcourse.backend.repository.LearningTaskRepository;
import com.smartcourse.backend.repository.QuestionRepository;
import com.smartcourse.backend.repository.TaskSubmissionRepository;
import com.smartcourse.backend.repository.TeachingClassRepository;
import com.smartcourse.backend.service.AiHomeworkGradingService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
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
public class TaskController {

    private final LearningTaskRepository learningTaskRepository;
    private final TaskSubmissionRepository taskSubmissionRepository;
    private final GradeItemRepository gradeItemRepository;
    private final ClassStudentRepository classStudentRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final ExamPaperRepository examPaperRepository;
    private final ExamPaperQuestionRepository examPaperQuestionRepository;
    private final QuestionRepository questionRepository;
    private final TeachingClassRepository teachingClassRepository;
    private final AiHomeworkGradingService aiHomeworkGradingService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public TaskController(
            LearningTaskRepository learningTaskRepository,
            TaskSubmissionRepository taskSubmissionRepository,
            GradeItemRepository gradeItemRepository,
            ClassStudentRepository classStudentRepository,
            ExamAttemptRepository examAttemptRepository,
            ExamPaperRepository examPaperRepository,
            ExamPaperQuestionRepository examPaperQuestionRepository,
            QuestionRepository questionRepository,
            TeachingClassRepository teachingClassRepository,
            AiHomeworkGradingService aiHomeworkGradingService
    ) {
        this.learningTaskRepository = learningTaskRepository;
        this.taskSubmissionRepository = taskSubmissionRepository;
        this.gradeItemRepository = gradeItemRepository;
        this.classStudentRepository = classStudentRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.examPaperRepository = examPaperRepository;
        this.examPaperQuestionRepository = examPaperQuestionRepository;
        this.questionRepository = questionRepository;
        this.teachingClassRepository = teachingClassRepository;
        this.aiHomeworkGradingService = aiHomeworkGradingService;
    }

    public ApiResponse<LearningTask> createTask(CreateTaskRequest request) {
        return ApiResponse.success(saveTask(request, request.creatorId()));
    }

    public ApiResponse<PageResult<LearningTask>> listTasks(
            Long classId,
            String taskType,
            String status,
            String keyword,
            Integer page,
            Integer pageSize
    ) {
        String safeKeyword = keyword == null ? "" : keyword.trim();
        List<LearningTask> records = learningTaskRepository.findAll().stream()
                .filter(task -> !Boolean.TRUE.equals(task.getDeleted()))
                .map(this::syncTaskStatus)
                .filter(task -> classId == null || classId.equals(task.getClassId()))
                .filter(task -> taskType == null || taskType.isBlank() || taskType.equals(task.getTaskType()))
                .filter(task -> status == null || status.isBlank() || status.equals(task.getStatus()))
                .filter(task -> safeKeyword.isBlank()
                        || task.getTaskTitle().contains(safeKeyword)
                        || (task.getDescription() != null && task.getDescription().contains(safeKeyword)))
                .toList();
        return ApiResponse.success(new PageResult<>(records, page, pageSize, (long) records.size()));
    }

    public ApiResponse<LearningTask> updateTask(Long taskId, UpdateTaskRequest request) {
        LearningTask task = learningTaskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        applyTaskUpdate(task, request);
        return ApiResponse.success(learningTaskRepository.save(task));
    }

    public ApiResponse<Void> deleteTask(Long taskId) {
        LearningTask task = learningTaskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        task.setDeleted(true);
        learningTaskRepository.save(task);
        gradeItemRepository.deleteAll(gradeItemRepository.findByTaskId(taskId));
        return ApiResponse.success();
    }

    @PostMapping("/tasks")
    public ApiResponse<LearningTask> createTask(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody CreateTaskRequest request
    ) {
        Long teacherId = parseUserId(authorization);
        ensureTeacherClass(request.classId(), teacherId);
        return ApiResponse.success(saveTask(request, teacherId));
    }

    private LearningTask saveTask(CreateTaskRequest request, Long creatorId) {
        LearningTask task = new LearningTask();
        task.setClassId(request.classId());
        task.setCatalogNodeId(request.catalogNodeId());
        task.setPaperId(request.paperId());
        task.setCreatorId(creatorId);
        task.setTaskTitle(request.taskTitle());
        task.setTaskType(request.taskType());
        task.setDescription(request.description());
        task.setResourceIdsJson(RequestMaps.json(request.resourceIds()));
        task.setKnowledgeNodeIdsJson(RequestMaps.json(request.knowledgeNodeIds()));
        task.setStartAt(request.startAt());
        task.setDeadlineAt(request.deadlineAt());
        task.setSubmitMethod(request.submitMethod());
        task.setTotalScore(request.totalScore());
        task.setScoreComponent(request.scoreComponent());
        task.setAllowLateSubmit(Boolean.TRUE.equals(request.allowLateSubmit()));
        task.setStatus(request.status());
        return learningTaskRepository.save(task);
    }

    @GetMapping("/tasks")
    public ApiResponse<PageResult<LearningTask>> listTasks(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) String taskType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize
    ) {
        Long teacherId = parseUserId(authorization);
        Set<Long> teacherClassIds = teacherClassIds(teacherId);
        String safeKeyword = keyword == null ? "" : keyword.trim();
        List<LearningTask> records = learningTaskRepository.findAll().stream()
                .filter(task -> !Boolean.TRUE.equals(task.getDeleted()))
                .map(this::syncTaskStatus)
                .filter(task -> teacherClassIds.contains(task.getClassId()))
                .filter(task -> classId == null || classId.equals(task.getClassId()))
                .filter(task -> taskType == null || taskType.isBlank() || taskType.equals(task.getTaskType()))
                .filter(task -> status == null || status.isBlank() || status.equals(task.getStatus()))
                .filter(task -> safeKeyword.isBlank()
                        || task.getTaskTitle().contains(safeKeyword)
                        || (task.getDescription() != null && task.getDescription().contains(safeKeyword)))
                .toList();
        return ApiResponse.success(new PageResult<>(records, page, pageSize, (long) records.size()));
    }

    @PostMapping("/tasks/{taskId}/submissions")
    public ApiResponse<TaskSubmission> submitTask(@PathVariable Long taskId, @RequestBody SubmitTaskRequest request) {
        LearningTask task = learningTaskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        TaskSubmission submission = taskSubmissionRepository.findByTaskIdAndStudentId(taskId, request.studentId())
                .filter(item -> !Boolean.TRUE.equals(item.getDeleted()))
                .orElseGet(TaskSubmission::new);
        submission.setTaskId(taskId);
        submission.setStudentId(request.studentId());
        submission.setSubmitText(request.submitText());
        submission.setSubmitFileUrl(request.submitFileUrl());
        submission.setSubmitFileName(request.submitFileName());
        submission.setSubmitAt(LocalDateTime.now());
        if (isCompletionReviewTask(task)) {
            applyCompletionFullScore(task, submission);
        } else {
            submission.setStatus(isLate(task) ? "LATE" : "SUBMITTED");
        }
        TaskSubmission saved = taskSubmissionRepository.save(submission);
        updateTaskReviewStatus(task);
        return ApiResponse.success(saved);
    }


    @GetMapping("/tasks/{taskId}/submissions")
    public ApiResponse<List<TaskSubmission>> listSubmissions(@PathVariable Long taskId) {
        LearningTask task = learningTaskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        syncTaskStatus(task);
        return ApiResponse.success(taskSubmissionRepository.findByTaskIdAndDeletedFalse(taskId));
    }

    @GetMapping("/tasks/{taskId}/exam-attempts")
    public ApiResponse<List<ExamAttempt>> listExamAttempts(@PathVariable Long taskId) {
        learningTaskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        return ApiResponse.success(examAttemptRepository.findByTaskIdOrderBySubmittedAtDesc(taskId));
    }
    @PutMapping("/submissions/{submissionId}/grade")
    public ApiResponse<TaskSubmission> gradeSubmission(
            @PathVariable Long submissionId,
            @RequestBody GradeSubmissionRequest request
    ) {
        TaskSubmission submission = taskSubmissionRepository.findById(submissionId)
                .orElseThrow(() -> new BusinessException(4003, "提交记录不存在"));
        submission.setScore(request.score());
        submission.setTeacherComment(request.teacherComment());
        submission.setGradedBy(request.gradedBy());
        submission.setGradedAt(LocalDateTime.now());
        submission.setStatus("GRADED");
        TaskSubmission saved = taskSubmissionRepository.save(submission);

        LearningTask task = learningTaskRepository.findById(saved.getTaskId())
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        updateTaskReviewStatus(task);

        return ApiResponse.success(saved);
    }

    @PostMapping("/submissions/{submissionId}/ai-grade")
    public ApiResponse<Map<String, Object>> aiGradeHomeworkSubmission(@PathVariable Long submissionId) {
        return ApiResponse.success(aiHomeworkGradingService.generateSuggestion(submissionId));
    }

    @PostMapping("/tasks/{taskId}/missing-grade")
    public ApiResponse<TaskSubmission> gradeMissingSubmission(
            @PathVariable Long taskId,
            @RequestBody Map<String, Object> body
    ) {
        LearningTask task = learningTaskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        Long studentId = RequestMaps.longValue(body, "studentId");
        if (studentId == null) {
            throw new BusinessException(4002, "学生 ID 不能为空");
        }
        BigDecimal score = RequestMaps.decimal(body, "score");
        Long gradedBy = RequestMaps.longValue(body, "gradedBy");
        TaskSubmission submission = taskSubmissionRepository.findByTaskIdAndStudentId(taskId, studentId)
                .orElseGet(TaskSubmission::new);
        submission.setTaskId(taskId);
        submission.setStudentId(studentId);
        submission.setSubmitText(null);
        submission.setSubmitFileUrl(null);
        submission.setSubmitFileName(null);
        submission.setSubmitAt(null);
        submission.setScore(score == null ? BigDecimal.ZERO : score);
        submission.setTeacherComment("未提交，按教师设置记分");
        submission.setGradedBy(gradedBy);
        submission.setGradedAt(LocalDateTime.now());
        submission.setStatus("GRADED");
        TaskSubmission saved = taskSubmissionRepository.save(submission);
        updateTaskReviewStatus(task);
        return ApiResponse.success(saved);
    }

    @PostMapping("/tasks/{taskId}/publish-grades")
    public ApiResponse<LearningTask> publishTaskGrades(@PathVariable Long taskId) {
        LearningTask task = learningTaskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        LocalDateTime now = LocalDateTime.now();
        Set<Long> publishedStudentIds = new HashSet<>();

        for (TaskSubmission submission : taskSubmissionRepository.findByTaskIdAndDeletedFalse(taskId)) {
            if (!"GRADED".equals(submission.getStatus())) {
                continue;
            }
            upsertGradeItem(task, submission.getStudentId(), submission.getId(), submission.getScore(), now);
            publishedStudentIds.add(submission.getStudentId());
        }

        for (ExamAttempt attempt : examAttemptRepository.findByTaskIdOrderBySubmittedAtDesc(taskId)) {
            if (!"GRADED".equals(attempt.getStatus())) {
                continue;
            }
            upsertGradeItem(task, attempt.getStudentId(), attempt.getId(), attempt.getTotalScore(), now);
            publishedStudentIds.add(attempt.getStudentId());
        }

        for (ClassStudent student : classStudentRepository.findByClassIdAndDeletedFalse(task.getClassId())) {
            if (!publishedStudentIds.contains(student.getStudentId())) {
                upsertGradeItem(task, student.getStudentId(), null, BigDecimal.ZERO, now);
            }
        }

        task.setStatus("GRADED");
        return ApiResponse.success(learningTaskRepository.save(task));
    }

    private void upsertGradeItem(LearningTask task, Long studentId, Long sourceId, BigDecimal score, LocalDateTime gradedAt) {
        GradeItem gradeItem = gradeItemRepository.findByTaskIdAndStudentId(task.getId(), studentId)
                .orElseGet(GradeItem::new);
        gradeItem.setClassId(task.getClassId());
        gradeItem.setStudentId(studentId);
        gradeItem.setTaskId(task.getId());
        gradeItem.setSourceType(task.getTaskType());
        gradeItem.setSourceId(sourceId);
        gradeItem.setScore(score == null ? BigDecimal.ZERO : score);
        gradeItem.setTotalScore(task.getTotalScore() == null ? BigDecimal.ZERO : task.getTotalScore());
        gradeItem.setWeight(BigDecimal.ONE);
        gradeItem.setGradedAt(gradedAt == null ? LocalDateTime.now() : gradedAt);
        gradeItemRepository.save(gradeItem);
    }

    private LearningTask syncTaskStatus(LearningTask task) {
        updateTaskReviewStatus(task);
        return task;
    }

    private void updateTaskReviewStatus(LearningTask task) {
        if ("GRADED".equals(task.getStatus())) {
            return;
        }
        LocalDateTime deadline = task.getDeadlineAt();
        if (deadline == null || LocalDateTime.now().isBefore(deadline)) {
            task.setStatus("PUBLISHED");
            learningTaskRepository.save(task);
            return;
        }
        if (isCompletionReviewTask(task)) {
            ensureCompletionGrades(task);
            task.setStatus("READY_TO_PUBLISH");
            learningTaskRepository.save(task);
            return;
        }
        List<TaskSubmission> submissions = taskSubmissionRepository.findByTaskIdAndDeletedFalse(task.getId());
        List<ExamAttempt> attempts = examAttemptRepository.findByTaskIdOrderBySubmittedAtDesc(task.getId());
        boolean hasPendingSubmission = submissions.stream()
                .anyMatch(item -> item.getStudentId() != null && !"GRADED".equals(item.getStatus()));
        boolean hasPendingAttempt = attempts.stream()
                .anyMatch(item -> item.getStudentId() != null && !"GRADED".equals(item.getStatus()));
        task.setStatus(hasPendingSubmission || hasPendingAttempt ? "PUBLISHED" : "READY_TO_PUBLISH");
        learningTaskRepository.save(task);
    }

    private boolean isCompletionReviewTask(LearningTask task) {
        String type = task.getTaskType();
        return "CHECKIN".equals(type) || "READING".equals(type) || "VIDEO".equals(type);
    }

    private void applyCompletionFullScore(LearningTask task, TaskSubmission submission) {
        BigDecimal fullScore = task.getTotalScore() == null ? BigDecimal.ZERO : task.getTotalScore();
        submission.setScore(fullScore);
        submission.setTeacherComment("系统按完成情况自动给满分");
        submission.setGradedAt(LocalDateTime.now());
        submission.setStatus("GRADED");
    }

    private void ensureCompletionGrades(LearningTask task) {
        BigDecimal fullScore = task.getTotalScore() == null ? BigDecimal.ZERO : task.getTotalScore();
        LocalDateTime now = LocalDateTime.now();
        Map<Long, TaskSubmission> submissionByStudent = taskSubmissionRepository.findByTaskIdAndDeletedFalse(task.getId()).stream()
                .filter(item -> item.getStudentId() != null)
                .collect(Collectors.toMap(TaskSubmission::getStudentId, item -> item, (a, b) -> a));

        for (TaskSubmission submission : submissionByStudent.values()) {
            if ("GRADED".equals(submission.getStatus())) {
                continue;
            }
            boolean completed = submission.getSubmitAt() != null
                    && !"MISSING".equals(submission.getStatus())
                    && !"NOT_SUBMITTED".equals(submission.getStatus());
            submission.setScore(completed ? fullScore : BigDecimal.ZERO);
            submission.setTeacherComment(completed ? "系统按完成情况自动给满分" : "未完成，系统自动记 0 分");
            submission.setGradedAt(now);
            submission.setStatus("GRADED");
            taskSubmissionRepository.save(submission);
        }

        for (ClassStudent student : classStudentRepository.findByClassIdAndDeletedFalse(task.getClassId())) {
            if (submissionByStudent.containsKey(student.getStudentId())) {
                continue;
            }
            TaskSubmission missing = new TaskSubmission();
            missing.setTaskId(task.getId());
            missing.setStudentId(student.getStudentId());
            missing.setSubmitText(null);
            missing.setSubmitFileUrl(null);
            missing.setSubmitFileName(null);
            missing.setSubmitAt(null);
            missing.setScore(BigDecimal.ZERO);
            missing.setTeacherComment("未完成，系统自动记 0 分");
            missing.setGradedAt(now);
            missing.setStatus("GRADED");
            taskSubmissionRepository.save(missing);
        }
    }

    private boolean isLate(LearningTask task) {
        return task.getDeadlineAt() != null && LocalDateTime.now().isAfter(task.getDeadlineAt());
    }

    @GetMapping("/tasks/{taskId}")
    public ApiResponse<LearningTask> getTask(@PathVariable Long taskId) {
        LearningTask task = learningTaskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        syncTaskStatus(task);
        return ApiResponse.success(task);
    }


    @GetMapping("/tasks/{taskId}/exam-paper")
    public ApiResponse<Map<String, Object>> getTaskExamPaper(@PathVariable Long taskId) {
        LearningTask task = learningTaskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        ExamPaper paper = task.getPaperId() != null
                ? examPaperRepository.findById(task.getPaperId())
                        .filter(item -> !Boolean.TRUE.equals(item.getDeleted()))
                        .orElseThrow(() -> new BusinessException(5003, "当前任务关联的试卷不存在或已删除"))
                : examPaperRepository.findFirstByClassIdAndDeletedFalseOrderByCreatedAtDesc(task.getClassId())
                        .orElseThrow(() -> new BusinessException(5003, "当前任务暂无关联试卷"));

        List<Map<String, Object>> questions = examPaperQuestionRepository.findByPaperIdOrderBySortOrderAsc(paper.getId())
                .stream()
                .map(paperQuestion -> {
                    Question question = questionRepository.findById(paperQuestion.getQuestionId())
                            .orElseThrow(() -> new BusinessException(5001, "题目不存在"));
                    LinkedHashMap<String, Object> item = new LinkedHashMap<>();
                    item.put("id", question.getId());
                    item.put("questionType", question.getQuestionType());
                    item.put("stem", question.getStem());
                    item.put("optionsJson", question.getOptionsJson());
                    item.put("answerJson", question.getAnswerJson());
                    item.put("analysis", question.getAnalysis());
                    item.put("difficulty", question.getDifficulty());
                    item.put("score", question.getScore());
                    item.put("questionScore", paperQuestion.getQuestionScore());
                    item.put("sortOrder", paperQuestion.getSortOrder());
                    return item;
                })
                .collect(Collectors.toList());

        java.math.BigDecimal paperTotalScore = examPaperQuestionRepository.findByPaperIdOrderBySortOrderAsc(paper.getId()).stream()
                .map(ExamPaperQuestion::getQuestionScore)
                .filter(score -> score != null)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);

        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("id", paper.getId());
        result.put("classId", paper.getClassId());
        result.put("taskId", task.getId());
        result.put("taskTitle", task.getTaskTitle());
        result.put("catalogNodeId", task.getCatalogNodeId());
        teachingClassRepository.findById(task.getClassId())
                .filter(item -> !Boolean.TRUE.equals(item.getDeleted()))
                .ifPresent(teachingClass -> {
                    Map<String, Object> courseInfo = parseCourseInfo(teachingClass);
                    result.put("className", teachingClass.getClassName());
                    result.put("courseName", courseInfo.getOrDefault("courseName", teachingClass.getClassName()));
                    result.put("chapterName", resolveChapterName(courseInfo, task.getCatalogNodeId()));
                });
        result.put("paperTitle", paper.getPaperTitle());
        result.put("generateType", paper.getGenerateType());
        result.put("totalScore", paperTotalScore.compareTo(java.math.BigDecimal.ZERO) > 0 ? paperTotalScore : paper.getTotalScore());
        result.put("durationMinutes", paper.getDurationMinutes());
        result.put("questions", questions);
        return ApiResponse.success(result);
    }

    private Map<String, Object> parseCourseInfo(TeachingClass teachingClass) {
        String courseInfoJson = teachingClass.getCourseInfoJson();
        if (courseInfoJson == null || courseInfoJson.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(courseInfoJson, Map.class);
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    private String resolveChapterName(Map<String, Object> courseInfo, Long catalogNodeId) {
        if (catalogNodeId == null) {
            return "整门课程";
        }
        Object catalogNodes = courseInfo.get("catalogNodes");
        if (!(catalogNodes instanceof List<?> nodes)) {
            return "整门课程";
        }
        for (Object node : nodes) {
            if (!(node instanceof Map<?, ?> item)) {
                continue;
            }
            Object id = item.get("id");
            boolean matched = id instanceof Number number
                    ? catalogNodeId.equals(number.longValue())
                    : catalogNodeId.toString().equals(String.valueOf(id));
            if (matched) {
                Object title = item.get("title");
                return title == null || String.valueOf(title).isBlank() ? "整门课程" : String.valueOf(title);
            }
        }
        return "整门课程";
    }

    @PutMapping("/tasks/{taskId}")
    public ApiResponse<LearningTask> updateTask(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long taskId,
            @RequestBody UpdateTaskRequest request
    ) {
        Long teacherId = parseUserId(authorization);
        LearningTask task = findTeacherTask(taskId, teacherId);
        applyTaskUpdate(task, request);
        return ApiResponse.success(learningTaskRepository.save(task));
    }

    private void applyTaskUpdate(LearningTask task, UpdateTaskRequest request) {
        task.setCatalogNodeId(request.catalogNodeId());
        task.setPaperId(request.paperId());
        if (request.taskTitle() != null) {
            task.setTaskTitle(request.taskTitle());
        }
        if (request.taskType() != null) {
            task.setTaskType(request.taskType());
        }
        if (request.description() != null) {
            task.setDescription(request.description());
        }
        if (request.resourceIds() != null) {
            task.setResourceIdsJson(RequestMaps.json(request.resourceIds()));
        }
        if (request.knowledgeNodeIds() != null) {
            task.setKnowledgeNodeIdsJson(RequestMaps.json(request.knowledgeNodeIds()));
        }
        if (request.startAt() != null) {
            task.setStartAt(request.startAt());
        }
        if (request.deadlineAt() != null) {
            task.setDeadlineAt(request.deadlineAt());
        }
        if (request.submitMethod() != null) {
            task.setSubmitMethod(request.submitMethod());
        }
        if (request.totalScore() != null) {
            task.setTotalScore(request.totalScore());
        }
        if (request.scoreComponent() != null) {
            task.setScoreComponent(request.scoreComponent());
        }
        if (request.allowLateSubmit() != null) {
            task.setAllowLateSubmit(request.allowLateSubmit());
        }
        if (request.status() != null) {
            task.setStatus(request.status());
        }
    }

    @DeleteMapping("/tasks/{taskId}")
    public ApiResponse<Void> deleteTask(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long taskId
    ) {
        Long teacherId = parseUserId(authorization);
        LearningTask task = findTeacherTask(taskId, teacherId);
        task.setDeleted(true);
        learningTaskRepository.save(task);
        gradeItemRepository.deleteAll(gradeItemRepository.findByTaskId(taskId));
        return ApiResponse.success();
    }

    private LearningTask findTeacherTask(Long taskId, Long teacherId) {
        Set<Long> teacherClassIds = teacherClassIds(teacherId);
        return learningTaskRepository.findById(taskId)
                .filter(task -> !Boolean.TRUE.equals(task.getDeleted()))
                .filter(task -> teacherClassIds.contains(task.getClassId()))
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
    }

    private void ensureTeacherClass(Long classId, Long teacherId) {
        if (classId == null) {
            throw new BusinessException(400, "班级不能为空");
        }
        teachingClassRepository.findById(classId)
                .filter(teachingClass -> !Boolean.TRUE.equals(teachingClass.getDeleted()))
                .filter(teachingClass -> teacherId.equals(teachingClass.getTeacherId()))
                .orElseThrow(() -> new BusinessException(404, "班级不存在"));
    }

    private Set<Long> teacherClassIds(Long teacherId) {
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
