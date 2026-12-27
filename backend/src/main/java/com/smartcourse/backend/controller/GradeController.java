package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.PageResult;
import com.smartcourse.backend.entity.ExamAttempt;
import com.smartcourse.backend.entity.GradeItem;
import com.smartcourse.backend.entity.LearningTask;
import com.smartcourse.backend.entity.StudentProfile;
import com.smartcourse.backend.entity.TeachingClass;
import com.smartcourse.backend.entity.User;
import com.smartcourse.backend.repository.ExamAttemptRepository;
import com.smartcourse.backend.repository.GradeItemRepository;
import com.smartcourse.backend.repository.LearningTaskRepository;
import com.smartcourse.backend.repository.StudentProfileRepository;
import com.smartcourse.backend.repository.TeachingClassRepository;
import com.smartcourse.backend.repository.UserRepository;
import com.smartcourse.backend.service.AiLearningRecommendationService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/grades")
public class GradeController {

    private final GradeItemRepository gradeItemRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final LearningTaskRepository learningTaskRepository;
    private final TeachingClassRepository teachingClassRepository;
    private final UserRepository userRepository;
    private final StudentProfileRepository studentProfileRepository;
    private final AiLearningRecommendationService aiLearningRecommendationService;

    @Autowired
    public GradeController(
            GradeItemRepository gradeItemRepository,
            ExamAttemptRepository examAttemptRepository,
            LearningTaskRepository learningTaskRepository,
            TeachingClassRepository teachingClassRepository,
            UserRepository userRepository,
            StudentProfileRepository studentProfileRepository,
            AiLearningRecommendationService aiLearningRecommendationService
    ) {
        this.gradeItemRepository = gradeItemRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.learningTaskRepository = learningTaskRepository;
        this.teachingClassRepository = teachingClassRepository;
        this.userRepository = userRepository;
        this.studentProfileRepository = studentProfileRepository;
        this.aiLearningRecommendationService = aiLearningRecommendationService;
    }

    public GradeController(
            GradeItemRepository gradeItemRepository,
            ExamAttemptRepository examAttemptRepository,
            LearningTaskRepository learningTaskRepository,
            AiLearningRecommendationService aiLearningRecommendationService
    ) {
        this(
                gradeItemRepository,
                examAttemptRepository,
                learningTaskRepository,
                null,
                null,
                null,
                aiLearningRecommendationService
        );
    }

    @GetMapping
    public ApiResponse<PageResult<GradeItem>> listGrades(
            @RequestParam Long classId,
            @RequestParam Long studentId,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer pageSize
    ) {
        List<GradeItem> records = buildStudentGrades(classId, studentId);
        return ApiResponse.success(new PageResult<>(records, page, pageSize, (long) records.size()));
    }

    @GetMapping("/summary")
    public ApiResponse<Map<String, Object>> summary(@RequestParam Long classId) {
        List<GradeItem> records = buildClassGrades(classId);
        BigDecimal total = records.stream()
                .map(GradeItem::getScore)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal average = records.isEmpty()
                ? BigDecimal.ZERO
                : total.divide(BigDecimal.valueOf(records.size()), 2, RoundingMode.HALF_UP);
        BigDecimal max = records.stream().map(GradeItem::getScore).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        BigDecimal min = records.stream().map(GradeItem::getScore).min(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        return ApiResponse.success(Map.of(
                "averageScore", average,
                "maxScore", max,
                "minScore", min,
                "count", records.size(),
                "passRate", BigDecimal.ZERO,
                "taskCompletionRate", BigDecimal.ZERO,
                "trend", List.of(),
                "distribution", List.of()
        ));
    }

    @GetMapping(value = "/export", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> exportStudentGrades(
            @RequestParam Long classId,
            @RequestParam Long studentId
    ) {
        TeachingClass teachingClass = teachingClassRepository.findById(classId).orElse(null);
        User student = userRepository.findByIdAndDeletedFalse(studentId).orElse(null);
        StudentProfile profile = studentProfileRepository.findByUserIdAndDeletedFalse(studentId).orElse(null);
        List<GradeItem> records = buildStudentGrades(classId, studentId);
        BigDecimal total = records.stream().map(GradeItem::getScore).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal average = records.isEmpty()
                ? BigDecimal.ZERO
                : total.divide(BigDecimal.valueOf(records.size()), 2, RoundingMode.HALF_UP);

        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("学生姓名", student == null ? "" : nullToEmpty(student.getRealName())));
        rows.add(List.of("学号", profile == null ? (student == null ? "" : nullToEmpty(student.getUsername())) : nullToEmpty(profile.getStudentNo())));
        rows.add(List.of("班级", teachingClass == null ? "" : nullToEmpty(teachingClass.getClassName())));
        rows.add(List.of("平均分", average.toPlainString()));
        rows.add(List.of("成绩数量", String.valueOf(records.size())));
        rows.add(List.of());
        rows.add(List.of("任务", "来源", "得分", "满分", "得分率", "权重", "评分时间"));
        for (GradeItem grade : records) {
            rows.add(List.of(
                    nullToEmpty(grade.getTaskTitle()),
                    nullToEmpty(grade.getSourceType()),
                    decimalText(grade.getScore()),
                    decimalText(grade.getTotalScore()),
                    percentText(grade.getScore(), grade.getTotalScore()),
                    decimalText(grade.getWeight()),
                    grade.getGradedAt() == null ? "" : grade.getGradedAt().toString().replace('T', ' ')
            ));
        }
        return csvResponse("student-grades.csv", rows);
    }
    @PostMapping("/student-recommendations")
    public ApiResponse<Map<String, Object>> generateStudentRecommendation(@RequestBody Map<String, Object> body) {
        Long classId = RequestMaps.longValue(body, "classId");
        Long studentId = RequestMaps.longValue(body, "studentId");
        return ApiResponse.success(aiLearningRecommendationService.generateRecommendation(classId, studentId));
    }

    private ResponseEntity<byte[]> csvResponse(String filename, List<List<String>> rows) {
        StringBuilder builder = new StringBuilder("\uFEFF");
        for (List<String> row : rows) {
            builder.append(row.stream().map(this::csvEscape).collect(java.util.stream.Collectors.joining(","))).append("\r\n");
        }
        byte[] body = builder.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename, java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }

    private String csvEscape(String value) {
        String safe = value == null ? "" : value;
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    private String decimalText(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }

    private String percentText(BigDecimal score, BigDecimal totalScore) {
        if (score == null || totalScore == null || totalScore.compareTo(BigDecimal.ZERO) <= 0) {
            return "";
        }
        return score.multiply(BigDecimal.valueOf(100)).divide(totalScore, 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
    private List<GradeItem> buildStudentGrades(Long classId, Long studentId) {
        List<GradeItem> records = new ArrayList<>(gradeItemRepository.findByClassIdAndStudentId(classId, studentId));
        LinkedHashSet<String> existingKeys = gradeKeys(records);
        for (ExamAttempt attempt : examAttemptRepository.findByStudentId(studentId)) {
            syntheticExamGrade(attempt)
                    .filter(grade -> classId.equals(grade.getClassId()))
                    .filter(grade -> existingKeys.add(gradeKey(grade)))
                    .ifPresent(records::add);
        }
        records.forEach(this::attachTaskTitle);
        records.sort(Comparator.comparing(GradeItem::getGradedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return records;
    }

    private List<GradeItem> buildClassGrades(Long classId) {
        List<GradeItem> records = new ArrayList<>(gradeItemRepository.findAll().stream()
                .filter(item -> classId.equals(item.getClassId()))
                .toList());
        LinkedHashSet<String> existingKeys = gradeKeys(records);
        for (ExamAttempt attempt : examAttemptRepository.findAll()) {
            if (!"GRADED".equals(attempt.getStatus())) {
                continue;
            }
            syntheticExamGrade(attempt)
                    .filter(grade -> classId.equals(grade.getClassId()))
                    .filter(grade -> existingKeys.add(gradeKey(grade)))
                    .ifPresent(records::add);
        }
        records.forEach(this::attachTaskTitle);
        return records;
    }

    private Optional<GradeItem> syntheticExamGrade(ExamAttempt attempt) {
        if (attempt.getTaskId() == null || attempt.getStudentId() == null) {
            return Optional.empty();
        }
        if (!"GRADED".equals(attempt.getStatus())) {
            return Optional.empty();
        }
        return learningTaskRepository.findById(attempt.getTaskId()).map(task -> {
            GradeItem grade = new GradeItem();
            grade.setClassId(task.getClassId());
            grade.setStudentId(attempt.getStudentId());
            grade.setTaskId(task.getId());
            grade.setSourceType(task.getTaskType());
            grade.setSourceId(attempt.getId());
            grade.setScore(attempt.getTotalScore() == null ? BigDecimal.ZERO : attempt.getTotalScore());
            grade.setTotalScore(task.getTotalScore() == null ? BigDecimal.ZERO : task.getTotalScore());
            grade.setWeight(BigDecimal.ONE);
            grade.setGradedAt(attempt.getSubmittedAt());
            grade.setTaskTitle(task.getTaskTitle());
            return grade;
        });
    }

    private void attachTaskTitle(GradeItem grade) {
        if (grade.getTaskTitle() != null && !grade.getTaskTitle().isBlank()) {
            return;
        }
        if (grade.getTaskId() == null) {
            return;
        }
        learningTaskRepository.findById(grade.getTaskId())
                .ifPresent(task -> grade.setTaskTitle(task.getTaskTitle()));
    }

    private static LinkedHashSet<String> gradeKeys(List<GradeItem> records) {
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (GradeItem record : records) {
            keys.add(gradeKey(record));
        }
        return keys;
    }

    private static String gradeKey(GradeItem grade) {
        return grade.getTaskId() + ":" + grade.getStudentId();
    }
}
