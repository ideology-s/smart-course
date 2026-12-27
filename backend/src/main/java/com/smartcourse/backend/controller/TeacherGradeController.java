package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.entity.*;
import com.smartcourse.backend.repository.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "教师端-成绩分析")
@RestController
@RequestMapping("/api/teacher/grades")
public class TeacherGradeController {

    private final TeachingClassRepository teachingClassRepository;
    private final ClassStudentRepository classStudentRepository;
    private final UserRepository userRepository;
    private final StudentProfileRepository studentProfileRepository;
    private final LearningTaskRepository learningTaskRepository;
    private final TaskSubmissionRepository taskSubmissionRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final GradeItemRepository gradeItemRepository;
    private final KnowledgeNodeRepository knowledgeNodeRepository;
    private final CourseResourceRepository courseResourceRepository;
    private final VideoLearningLogRepository videoLearningLogRepository;
    private final com.smartcourse.backend.service.AiLearningRecommendationService aiLearningRecommendationService;

    @Autowired
    public TeacherGradeController(
            TeachingClassRepository teachingClassRepository,
            ClassStudentRepository classStudentRepository,
            UserRepository userRepository,
            StudentProfileRepository studentProfileRepository,
            LearningTaskRepository learningTaskRepository,
            TaskSubmissionRepository taskSubmissionRepository,
            ExamAttemptRepository examAttemptRepository,
            GradeItemRepository gradeItemRepository,
            KnowledgeNodeRepository knowledgeNodeRepository,
            CourseResourceRepository courseResourceRepository,
            VideoLearningLogRepository videoLearningLogRepository,
            com.smartcourse.backend.service.AiLearningRecommendationService aiLearningRecommendationService
    ) {
        this.teachingClassRepository = teachingClassRepository;
        this.classStudentRepository = classStudentRepository;
        this.userRepository = userRepository;
        this.studentProfileRepository = studentProfileRepository;
        this.learningTaskRepository = learningTaskRepository;
        this.taskSubmissionRepository = taskSubmissionRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.gradeItemRepository = gradeItemRepository;
        this.knowledgeNodeRepository = knowledgeNodeRepository;
        this.courseResourceRepository = courseResourceRepository;
        this.videoLearningLogRepository = videoLearningLogRepository;
        this.aiLearningRecommendationService = aiLearningRecommendationService;
    }

    public TeacherGradeController(
            TeachingClassRepository teachingClassRepository,
            ClassStudentRepository classStudentRepository,
            UserRepository userRepository,
            StudentProfileRepository studentProfileRepository,
            LearningTaskRepository learningTaskRepository,
            TaskSubmissionRepository taskSubmissionRepository,
            ExamAttemptRepository examAttemptRepository,
            GradeItemRepository gradeItemRepository,
            KnowledgeNodeRepository knowledgeNodeRepository,
            com.smartcourse.backend.service.AiLearningRecommendationService aiLearningRecommendationService
    ) {
        this(
                teachingClassRepository,
                classStudentRepository,
                userRepository,
                studentProfileRepository,
                learningTaskRepository,
                taskSubmissionRepository,
                examAttemptRepository,
                gradeItemRepository,
                knowledgeNodeRepository,
                null,
                null,
                aiLearningRecommendationService
        );
    }

    @Operation(summary = "获取班级成绩统计")
    @GetMapping("/class-stats")
    public ApiResponse<List<Map<String, Object>>> getClassStats(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long teacherId = parseUserId(authorization);
        List<TeachingClass> classes = teachingClassRepository.findByTeacherIdAndDeletedFalse(teacherId).stream()
                .filter(tc -> !"IMPORTED".equals(tc.getClassType()))
                .toList();

        List<Map<String, Object>> result = new ArrayList<>();
        for (TeachingClass tc : classes) {
            List<ClassStudent> students = classStudentRepository.findByClassIdAndDeletedFalse(tc.getId());
            if (students.isEmpty()) continue;

            GradeComputation computation = buildGradeComputation(List.of(tc));
            List<LearningTask> tasks = computation.scoreTasks().stream()
                    .filter(task -> tc.getId().equals(task.getClassId()))
                    .toList();

            int totalSubmissions = 0;
            int completedSubmissions = 0;
            for (LearningTask task : tasks) {
                totalSubmissions += students.size();
                completedSubmissions += (int) students.stream()
                        .filter(student -> isTaskCompleted(task, student.getStudentId()))
                        .count();
            }

            List<StudentGradeSnapshot> snapshots = students.stream()
                    .map(student -> buildStudentGradeSnapshot(computation, tc.getId(), student.getStudentId()))
                    .toList();
            double averageScore = snapshots.isEmpty() ? 0 : snapshots.stream()
                    .mapToDouble(StudentGradeSnapshot::currentScore)
                    .average()
                    .orElse(0);
            long passCount = snapshots.stream().filter(snapshot -> snapshot.currentScore() >= 60).count();
            double passRate = snapshots.isEmpty() ? 0 : (double) passCount / snapshots.size() * 100;
            double completionRate = totalSubmissions == 0 ? 0 : (double) completedSubmissions / totalSubmissions * 100;

            Map<String, Object> stat = new LinkedHashMap<>();
            stat.put("id", tc.getId());
            stat.put("name", tc.getClassName());
            stat.put("courseName", courseNameOf(tc));
            parseCourseInfo(stat, tc.getCourseInfoJson());
            stat.put("studentCount", students.size());
            stat.put("taskCount", tasks.size());
            stat.put("averageScore", round1(averageScore));
            stat.put("currentAverageScore", round1(averageScore));
            stat.put("activeWeight", round1(snapshots.stream().mapToDouble(StudentGradeSnapshot::activeWeight).average().orElse(0)));
            stat.put("completionRate", round1(completionRate));
            stat.put("passRate", round1(passRate));
            result.add(stat);
        }

        return ApiResponse.success(result);
    }

    @Operation(summary = "获取学生成绩详情")
    @GetMapping("/student-stats")
    public ApiResponse<List<Map<String, Object>>> getStudentStats(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(required = false) Long classId
    ) {
        Long teacherId = parseUserId(authorization);
        List<TeachingClass> classes = teachingClassRepository.findByTeacherIdAndDeletedFalse(teacherId).stream()
                .filter(tc -> !"IMPORTED".equals(tc.getClassType()))
                .toList();

        if (classId != null) {
            classes = classes.stream().filter(tc -> tc.getId().equals(classId)).toList();
        }

        GradeComputation computation = buildGradeComputation(classes);
        List<Map<String, Object>> result = new ArrayList<>();
        for (TeachingClass tc : classes) {
            List<ClassStudent> students = classStudentRepository.findByClassIdAndDeletedFalse(tc.getId());
            List<LearningTask> tasks = computation.scoreTasks().stream()
                    .filter(task -> tc.getId().equals(task.getClassId()))
                    .toList();

            for (ClassStudent cs : students) {
                User user = userRepository.findByIdAndDeletedFalse(cs.getStudentId()).orElse(null);
                if (user == null || !"STUDENT".equals(user.getUserType())) continue;

                StudentProfile profile = studentProfileRepository.findByUserIdAndDeletedFalse(user.getId()).orElse(null);
                int completedTasks = 0;
                for (LearningTask task : tasks) {
                    if (isTaskCompleted(task, user.getId())) {
                        completedTasks++;
                    }
                }

                StudentGradeSnapshot snapshot = buildStudentGradeSnapshot(computation, tc.getId(), user.getId());
                double completionRate = tasks.isEmpty() ? 0 : (double) completedTasks / tasks.size() * 100;
                double averageScore = snapshot.currentScore();

                Map<String, Object> studentStat = new LinkedHashMap<>();
                studentStat.put("id", user.getId());
                studentStat.put("name", user.getRealName());
                studentStat.put("studentNo", profile != null ? profile.getStudentNo() : user.getUsername());
                studentStat.put("className", tc.getClassName());
                studentStat.put("averageScore", round1(averageScore));
                studentStat.put("currentScore", round1(snapshot.currentScore()));
                studentStat.put("predictedScore", round1(snapshot.predictedScore()));
                studentStat.put("activeWeight", round1(snapshot.activeWeight()));
                studentStat.put("completionRate", round1(completionRate));
                studentStat.put("completedTasks", completedTasks);
                studentStat.put("totalTasks", tasks.size());
                studentStat.put("componentScores", componentScoresToMaps(snapshot.components()));
                List<Map<String, Object>> taskScoreMaps = buildStudentTaskScoreMaps(computation, user.getId(), tasks);
                List<Map<String, Object>> abilityNodes = buildAbilityNodeMaps(computation, tc.getId(), user.getId(), tasks);
                studentStat.put("taskScores", taskScoreMaps);
                studentStat.put("abilityNodes", abilityNodes);
                List<String> weakPoints = abilityNodes.stream().filter(item -> toDouble(item.get("mastery"), 0) < 70).map(item -> stringValue(item.get("name"))).filter(name -> !name.isBlank()).toList();
                studentStat.put("weakPoints", weakPoints);
                studentStat.put("risk", studentRiskLevel(averageScore, completionRate, weakPoints.size()));
                result.add(studentStat);
            }
        }

        return ApiResponse.success(result);
    }

    @Operation(summary = "导出教师端成绩报表")
    @GetMapping(value = "/export", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> exportTeacherGrades(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam(required = false) String courseName,
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) Long studentId
    ) {
        Long teacherId = parseUserId(authorization);
        Set<String> allowedClassNames = teachingClassRepository.findByTeacherIdAndDeletedFalse(teacherId).stream()
                .filter(tc -> !"IMPORTED".equals(tc.getClassType()))
                .filter(tc -> courseName == null || courseName.isBlank() || normalizeCourseText(courseNameOf(tc)).equals(normalizeCourseText(courseName)))
                .filter(tc -> classId == null || classId.equals(tc.getId()))
                .map(TeachingClass::getClassName)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        List<Map<String, Object>> stats = getStudentStats(authorization, classId).getData().stream()
                .filter(item -> allowedClassNames.isEmpty() || allowedClassNames.contains(stringValue(item.get("className"))))
                .filter(item -> studentId == null || studentId.equals(parseLongSafe(item.get("id"))))
                .toList();

        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("课程", "班级", "姓名", "学号", "当前总评", "预测成绩", "有效权重", "完成率", "完成任务", "任务总数", "风险", "薄弱点", "能力评分", "任务成绩明细"));
        for (Map<String, Object> student : stats) {
            rows.add(List.of(
                    courseNameForClass(teacherId, stringValue(student.get("className"))),
                    stringValue(student.get("className")),
                    stringValue(student.get("name")),
                    stringValue(student.get("studentNo")),
                    stringValue(student.get("currentScore")),
                    stringValue(student.get("predictedScore")),
                    stringValue(student.get("activeWeight")),
                    stringValue(student.get("completionRate")) + "%",
                    stringValue(student.get("completedTasks")),
                    stringValue(student.get("totalTasks")),
                    riskLabel(stringValue(student.get("risk"))),
                    joinValues(student.get("weakPoints")),
                    abilitySummary(student.get("abilityNodes")),
                    taskScoreSummary(student.get("taskScores"))
            ));
        }
        return csvResponse("teacher-grade-report.csv", rows);
    }
    @Operation(summary = "生成学生个性化学习推荐")
    @PostMapping("/student-recommendations")
    public ApiResponse<Map<String, Object>> generateStudentRecommendation(@RequestBody Map<String, Object> body) {
        Long classId = RequestMaps.longValue(body, "classId");
        Long studentId = RequestMaps.longValue(body, "studentId");
        return ApiResponse.success(aiLearningRecommendationService.generateRecommendation(classId, studentId));
    }

    @Operation(summary = "获取班级分析图表数据")
    @GetMapping("/class-analysis")
    public ApiResponse<Map<String, Object>> getClassAnalysis(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam String courseName,
            @RequestParam(required = false) List<Long> classIds
    ) {
        Long teacherId = parseUserId(authorization);
        List<TeachingClass> courseClasses = findTeacherCourseClasses(teacherId, courseName);
        List<TeachingClass> classes = courseClasses.stream()
                .filter(tc -> classIds == null || classIds.isEmpty() || classIds.contains(tc.getId()))
                .toList();
        GradeComputation computation = buildGradeComputation(courseClasses);
        List<Map<String, Object>> configuredSegments = configuredGradeSegments(courseClasses);

        Map<String, double[]> componentAggregates = new LinkedHashMap<>();
        for (ComponentWeight weight : computation.weights()) {
            componentAggregates.put(weight.label(), new double[2]);
        }
        Map<Long, TaskAnalysisAggregate> taskAggregates = new LinkedHashMap<>();
        List<Double> studentScores = new ArrayList<>();

        for (TeachingClass tc : classes) {
            List<ClassStudent> students = classStudentRepository.findByClassIdAndDeletedFalse(tc.getId());
            List<LearningTask> scoreTasks = computation.scoreTasks().stream()
                    .filter(task -> tc.getId().equals(task.getClassId()))
                    .toList();

            for (LearningTask task : scoreTasks) {
                double fullScore = taskFullScore(task);
                TaskAnalysisAggregate aggregate = taskAggregates.computeIfAbsent(task.getId(), key -> new TaskAnalysisAggregate(task));
                aggregate.total += students.size();
                for (ClassStudent student : students) {
                    if (isTaskCompleted(task, student.getStudentId())) {
                        aggregate.submitted += 1;
                    }
                    double taskScore = scoreForAnalysis(computation, task, student.getStudentId());
                    aggregate.scorePercentTotal += fullScore <= 0 ? 0 : clamp(taskScore / fullScore * 100, 0, 100);
                    aggregate.scoreCount += 1;
                }
            }

            for (ClassStudent student : students) {
                StudentGradeSnapshot snapshot = buildStudentGradeSnapshot(computation, tc.getId(), student.getStudentId());
                studentScores.add(snapshot.currentScore());
                for (ComponentScore component : snapshot.components()) {
                    double[] aggregate = componentAggregates.computeIfAbsent(component.label(), key -> new double[2]);
                    aggregate[0] += component.weightedScore();
                    aggregate[1] += 1;
                }
            }
        }

        List<Map<String, Object>> distribution = new ArrayList<>();
        for (Map<String, Object> segment : configuredSegments) {
            int min = toInt(segment.get("min"), 0);
            int max = toInt(segment.get("max"), 100);
            long count = studentScores.stream()
                    .filter(score -> score >= min && score <= max)
                    .count();
            Map<String, Object> item = new LinkedHashMap<>(segment);
            item.put("count", count);
            distribution.add(item);
        }

        List<Map<String, Object>> tasks = new ArrayList<>();
        for (TaskAnalysisAggregate aggregate : taskAggregates.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", aggregate.taskId);
            item.put("title", aggregate.title);
            item.put("submitted", aggregate.submitted);
            item.put("total", aggregate.total);
            item.put("rate", aggregate.total == 0 ? 0 : round1(aggregate.submitted / (double) aggregate.total * 100));
            item.put("averageScore", aggregate.scoreCount == 0 ? 0 : round1(aggregate.scorePercentTotal / aggregate.scoreCount));
            tasks.add(item);
        }

        List<Map<String, Object>> components = new ArrayList<>();
        for (Map.Entry<String, double[]> entry : componentAggregates.entrySet()) {
            double[] values = entry.getValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", entry.getKey());
            item.put("value", values[1] == 0 ? 0 : round1(values[0] / values[1]));
            components.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("weights", gradeWeightsToMaps(computation.weights()));
        result.put("distribution", distribution);
        result.put("tasks", tasks);
        result.put("components", components);
        result.put("activeWeight", round1(studentScores.isEmpty() ? 0 : classes.stream()
                .flatMap(tc -> classStudentRepository.findByClassIdAndDeletedFalse(tc.getId()).stream()
                        .map(student -> buildStudentGradeSnapshot(computation, tc.getId(), student.getStudentId()).activeWeight()))
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0)));
        return ApiResponse.success(result);
    }

    @Operation(summary = "获取课程成绩配置")
    @GetMapping("/course-settings")
    public ApiResponse<Map<String, Object>> getCourseGradeSettings(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam String courseName
    ) {
        Long teacherId = parseUserId(authorization);
        List<TeachingClass> classes = findTeacherCourseClasses(teacherId, courseName);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("weights", configuredGradeWeights(classes));
        result.put("distribution", configuredGradeSegments(classes));
        return ApiResponse.success(result);
    }

    @Operation(summary = "保存课程成绩配置")
    @PutMapping("/course-settings")
    public ApiResponse<Map<String, Object>> updateCourseGradeSettings(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestParam String courseName,
            @RequestBody Map<String, Object> request
    ) {
        Long teacherId = parseUserId(authorization);
        List<TeachingClass> classes = findTeacherCourseClasses(teacherId, courseName);
        if (classes.isEmpty()) {
            throw new com.smartcourse.backend.common.BusinessException(404, "数据不存在");
        }

        List<Map<String, Object>> weights = sanitizeGradeWeights(request.get("weights"));
        List<Map<String, Object>> distribution = sanitizeGradeSegments(request.get("distribution"));
        for (TeachingClass teachingClass : classes) {
            Map<String, Object> info = new LinkedHashMap<>(parseCourseInfoMap(teachingClass.getCourseInfoJson()));
            info.put("gradeWeights", weights);
            info.put("gradeSegments", distribution);
            teachingClass.setCourseInfoJson(RequestMaps.json(info));
            teachingClassRepository.save(teachingClass);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("weights", weights);
        result.put("distribution", distribution);
        return ApiResponse.success(result);
    }
    @Operation(summary = "获取课程成绩统计")
    @GetMapping("/course-stats")
    public ApiResponse<List<Map<String, Object>>> getCourseStats(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long teacherId = parseUserId(authorization);
        List<TeachingClass> classes = teachingClassRepository.findByTeacherIdAndDeletedFalse(teacherId).stream()
                .filter(tc -> !"IMPORTED".equals(tc.getClassType()))
                .toList();

        Map<String, List<TeachingClass>> courseGroups = new LinkedHashMap<>();
        for (TeachingClass tc : classes) {
            courseGroups.computeIfAbsent(courseNameOf(tc), k -> new ArrayList<>()).add(tc);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        int id = 1;
        for (Map.Entry<String, List<TeachingClass>> entry : courseGroups.entrySet()) {
            String courseName = entry.getKey();
            List<TeachingClass> courseClasses = entry.getValue();
            GradeComputation computation = buildGradeComputation(courseClasses);

            int totalStudents = 0;
            int totalTasks = 0;
            List<Double> allScores = new ArrayList<>();

            for (TeachingClass tc : courseClasses) {
                List<ClassStudent> students = classStudentRepository.findByClassIdAndDeletedFalse(tc.getId());
                totalStudents += students.size();
                totalTasks += computation.scoreTasks().stream()
                        .filter(task -> tc.getId().equals(task.getClassId()))
                        .count();

                for (ClassStudent student : students) {
                    allScores.add(buildStudentGradeSnapshot(computation, tc.getId(), student.getStudentId()).currentScore());
                }
            }

            double averageScore = allScores.isEmpty() ? 0 : allScores.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            double highestScore = allScores.isEmpty() ? 0 : allScores.stream().mapToDouble(Double::doubleValue).max().orElse(0);
            double lowestScore = allScores.isEmpty() ? 0 : allScores.stream().mapToDouble(Double::doubleValue).min().orElse(0);

            Map<String, Object> stat = new LinkedHashMap<>();
            stat.put("id", id++);
            stat.put("name", courseName);
            stat.put("code", firstCourseInfoValue(courseClasses, "courseCode", ""));
            stat.put("department", firstCourseInfoValue(courseClasses, "department", ""));
            stat.put("semester", firstCourseSemester(courseClasses));
            stat.put("examType", firstCourseInfoValue(courseClasses, "examType", ""));
            stat.put("updatedAt", latestCourseUpdatedAt(courseClasses));
            stat.put("classCount", courseClasses.size());
            stat.put("studentCount", totalStudents);
            stat.put("taskCount", totalTasks);
            stat.put("averageScore", round1(averageScore));
            stat.put("highestScore", round1(highestScore));
            stat.put("lowestScore", round1(lowestScore));
            result.add(stat);
        }

        return ApiResponse.success(result);
    }

    private GradeComputation buildGradeComputation(List<TeachingClass> classes) {
        Set<Long> classIds = classes.stream().map(TeachingClass::getId).collect(Collectors.toCollection(LinkedHashSet::new));
        List<LearningTask> scoreTasks = classIds.stream()
                .flatMap(classId -> learningTaskRepository.findByClassIdAndDeletedFalse(classId).stream())
                .filter(this::isPublishedScoreTask)
                .toList();
        List<ComponentWeight> weights = effectiveGradeWeights(classes, scoreTasks);
        Set<Long> taskIds = scoreTasks.stream().map(LearningTask::getId).collect(Collectors.toSet());
        Map<Long, Map<Long, Double>> taskScores = new LinkedHashMap<>();
        List<GradeItem> gradeItems = new ArrayList<>();

        for (GradeItem grade : gradeItemRepository.findAll()) {
            if (grade.getTaskId() == null || !taskIds.contains(grade.getTaskId()) || grade.getStudentId() == null) continue;
            gradeItems.add(grade);
            putTaskScore(taskScores, grade.getTaskId(), grade.getStudentId(), grade.getScore());
        }

        return new GradeComputation(weights, scoreTasks, taskScores, gradeItems);
    }

    private List<ComponentWeight> effectiveGradeWeights(List<TeachingClass> classes, List<LearningTask> scoreTasks) {
        List<Map<String, Object>> configured = configuredGradeWeights(classes);
        List<ComponentWeight> weights = new ArrayList<>();
        Set<String> labels = new LinkedHashSet<>();
        for (Map<String, Object> item : configured) {
            String label = stringValue(item.get("label"));
            if (label.isBlank()) continue;
            labels.add(label);
            weights.add(new ComponentWeight(label, toDouble(item.get("value"), 0)));
        }
        List<String> taskLabels = scoreTasks.stream()
                .map(this::taskComponentLabel)
                .filter(label -> !label.isBlank())
                .distinct()
                .toList();
        if (weights.isEmpty() && !taskLabels.isEmpty()) {
            double equalWeight = 100.0 / taskLabels.size();
            for (String label : taskLabels) {
                weights.add(new ComponentWeight(label, round1(equalWeight)));
            }
            return weights;
        }
        for (String label : taskLabels) {
            if (labels.add(label)) {
                weights.add(new ComponentWeight(label, 0));
            }
        }
        return weights;
    }

    private StudentGradeSnapshot buildStudentGradeSnapshot(GradeComputation computation, Long classId, Long studentId) {
        List<ComponentScore> components = new ArrayList<>();
        double totalContribution = 0;
        double activeWeight = 0;
        for (ComponentWeight weight : computation.weights()) {
            List<LearningTask> componentTasks = computation.scoreTasks().stream()
                    .filter(task -> classId.equals(task.getClassId()))
                    .filter(task -> weight.label().equals(taskComponentLabel(task)))
                    .toList();
            double earned = 0;
            double possible = 0;
            for (LearningTask task : componentTasks) {
                double fullScore = taskFullScore(task);
                if (fullScore <= 0) continue;
                earned += clamp(scoreForTask(computation, task.getId(), studentId), 0, fullScore);
                possible += fullScore;
            }
            boolean active = possible > 0;
            double score = active ? earned / possible * 100 : 0;
            double contribution = score * weight.value() / 100;
            if (active && weight.value() > 0) {
                activeWeight += weight.value();
                totalContribution += contribution;
            }
            components.add(new ComponentScore(
                    weight.label(),
                    round1(weight.value()),
                    active,
                    componentTasks.size(),
                    round1(score),
                    round1(contribution),
                    round1(earned),
                    round1(possible)
            ));
        }
        return new StudentGradeSnapshot(round1(totalContribution), round1(totalContribution), round1(activeWeight), components);
    }

    private List<Map<String, Object>> gradeWeightsToMaps(List<ComponentWeight> weights) {
        return weights.stream().map(weight -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", weight.label());
            item.put("value", round1(weight.value()));
            return item;
        }).toList();
    }

    private List<Map<String, Object>> buildStudentTaskScoreMaps(GradeComputation computation, Long studentId, List<LearningTask> tasks) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (LearningTask task : tasks) {
            double fullScore = taskFullScore(task);
            if (fullScore <= 0) continue;
            double score = clamp(scoreForTask(computation, task.getId(), studentId), 0, fullScore);
            double average = averageTaskPercent(computation, task, fullScore);
            GradeItem item = computation.gradeItems().stream()
                    .filter(grade -> task.getId().equals(grade.getTaskId()) && studentId.equals(grade.getStudentId()))
                    .findFirst()
                    .orElse(null);
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", task.getId());
            map.put("title", nullToEmpty(task.getTaskTitle()));
            map.put("type", taskTypeLabel(task.getTaskType()));
            map.put("score", round1(fullScore == 0 ? 0 : score / fullScore * 100));
            map.put("rawScore", round1(score));
            map.put("totalScore", round1(fullScore));
            map.put("average", round1(average));
            map.put("status", "已发布");
            map.put("gradedAt", item != null && item.getGradedAt() != null ? item.getGradedAt().toString() : nullToEmpty(task.getUpdatedAt() == null ? null : task.getUpdatedAt().toString()));
            result.add(map);
        }
        result.sort(Comparator.comparing(item -> stringValue(item.get("gradedAt"))));
        return result;
    }

    private double averageTaskPercent(GradeComputation computation, LearningTask task, double fullScore) {
        Map<Long, Double> scores = computation.taskScores().getOrDefault(task.getId(), Map.of());
        if (scores.isEmpty() || fullScore <= 0) return 0;
        return scores.values().stream().mapToDouble(score -> clamp(score, 0, fullScore) / fullScore * 100).average().orElse(0);
    }

    private List<Map<String, Object>> buildAbilityNodeMaps(GradeComputation computation, Long classId, Long studentId, List<LearningTask> tasks) {
        Map<String, AbilityAggregate> aggregates = new LinkedHashMap<>();
        for (LearningTask task : tasks) {
            if (!classId.equals(task.getClassId())) continue;
            double fullScore = taskFullScore(task);
            if (fullScore <= 0) continue;
            AbilityEvidence evidence = abilityEvidenceForTask(computation, task, studentId, fullScore);
            aggregates.computeIfAbsent(evidence.abilityName(), ignored -> new AbilityAggregate()).add(evidence);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        long id = 1;
        for (Map.Entry<String, AbilityAggregate> entry : aggregates.entrySet()) {
            AbilityAggregate aggregate = entry.getValue();
            double mastery = round1(aggregate.mastery());
            double scoreMastery = round1(aggregate.weightedAverage(AbilityEvidence::scorePercent));
            double behaviorMastery = round1(aggregate.weightedAverage(AbilityEvidence::behaviorScore));
            double timelinessMastery = round1(aggregate.weightedAverage(AbilityEvidence::timelinessScore));
            double trendDelta = round1(aggregate.trendDelta());
            String trend = trendDelta >= 5 ? "up" : trendDelta <= -5 ? "down" : "stable";
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", id++);
            item.put("name", entry.getKey());
            item.put("mastery", mastery);
            item.put("scoreMastery", scoreMastery);
            item.put("behaviorMastery", behaviorMastery);
            item.put("timelinessMastery", timelinessMastery);
            item.put("taskCount", aggregate.count());
            item.put("evidenceWeight", round1(aggregate.totalWeight()));
            item.put("level", abilityLevel(mastery));
            item.put("status", mastery >= 85 ? "strong" : mastery >= 70 ? "stable" : mastery >= 60 ? "watch" : "weak");
            item.put("trend", trend);
            item.put("trendDelta", trendDelta);
            item.put("ruleSummary", "综合分=任务成绩×规则权重 + 学习行为 + 提交及时性；考试/项目权重更高，阅读/视频更重视学习过程");
            item.put("relatedTasks", aggregate.relatedTasks());
            item.put("evidenceDetails", aggregate.evidenceDetails());
            result.add(item);
        }
        result.sort(Comparator.comparingDouble(item -> toDouble(((Map<String, Object>) item).get("mastery"), 0)));
        return result;
    }

    private AbilityEvidence abilityEvidenceForTask(GradeComputation computation, LearningTask task, Long studentId, double fullScore) {
        double rawScore = clamp(scoreForTask(computation, task.getId(), studentId), 0, fullScore);
        double scorePercent = fullScore <= 0 ? 0 : rawScore / fullScore * 100;
        Optional<TaskSubmission> submission = taskSubmissionRepository.findByTaskIdAndStudentId(task.getId(), studentId)
                .filter(item -> !Boolean.TRUE.equals(item.getDeleted()));
        boolean hasGrade = computation.gradeItems().stream()
                .anyMatch(item -> task.getId().equals(item.getTaskId()) && studentId.equals(item.getStudentId()));
        boolean hasExamAttempt = examAttemptRepository.findByTaskIdAndStudentId(task.getId(), studentId).isPresent();
        double completionScore = (hasGrade || submission.isPresent() || hasExamAttempt) ? 100 : 0;
        double videoCompletion = taskVideoCompletion(task, studentId);
        double behaviorScore = Double.isNaN(videoCompletion) ? completionScore : Math.max(completionScore, videoCompletion);
        double timelinessScore = taskTimelinessScore(task, submission.orElse(null), hasGrade || hasExamAttempt);
        AbilityRuleWeights weights = abilityRuleWeightsForTask(task);
        double mastery = clamp(
                scorePercent * weights.scoreWeight()
                        + behaviorScore * weights.behaviorWeight()
                        + timelinessScore * weights.timelinessWeight(),
                0,
                100
        );
        double scoreSizeWeight = clamp(fullScore / 100.0, 0.75, 1.25);
        double evidenceWeight = weights.difficultyWeight() * scoreSizeWeight;
        LocalDateTime evidenceAt = evidenceTime(task, submission.orElse(null), computation.gradeItems().stream()
                .filter(item -> task.getId().equals(item.getTaskId()) && studentId.equals(item.getStudentId()))
                .findFirst()
                .orElse(null));
        String knowledgeSummary = knowledgeSummaryForTask(task);
        String title = nullToEmpty(task.getTaskTitle());
        String related = title + (knowledgeSummary.isBlank() ? "" : "（" + knowledgeSummary + "）");
        String detail = title + "：综合" + round1(mastery) + "%（成绩" + round1(scorePercent)
                + "%、行为" + round1(behaviorScore) + "%、及时" + round1(timelinessScore)
                + "%、权重" + round1(evidenceWeight) + "）";
        return new AbilityEvidence(
                abilityLabelForTask(task),
                related,
                detail,
                mastery,
                scorePercent,
                behaviorScore,
                timelinessScore,
                evidenceWeight,
                evidenceAt
        );
    }

    private AbilityRuleWeights abilityRuleWeightsForTask(LearningTask task) {
        String taskType = nullToEmpty(task.getTaskType()).toUpperCase(Locale.ROOT);
        String text = (nullToEmpty(task.getScoreComponent()) + " " + nullToEmpty(task.getTaskTitle())).toUpperCase(Locale.ROOT);
        if (taskType.contains("EXAM") || taskType.contains("QUIZ") || text.contains("考试") || text.contains("测验")) {
            return new AbilityRuleWeights(0.85, 0.05, 0.10, 1.35);
        }
        if (taskType.contains("HOMEWORK") || text.contains("实验") || text.contains("项目") || text.contains("实践") || text.contains("报告")) {
            return new AbilityRuleWeights(0.75, 0.15, 0.10, 1.15);
        }
        if (taskType.contains("VIDEO") || taskType.contains("READING") || text.contains("视频") || text.contains("阅读") || text.contains("资料")) {
            return new AbilityRuleWeights(0.55, 0.35, 0.10, 0.85);
        }
        if (taskType.contains("CHECK") || taskType.contains("SIGN") || text.contains("签到") || text.contains("平时")) {
            return new AbilityRuleWeights(0.40, 0.40, 0.20, 0.55);
        }
        return new AbilityRuleWeights(0.70, 0.20, 0.10, 1.00);
    }

    private double taskTimelinessScore(LearningTask task, TaskSubmission submission, boolean hasSystemGrade) {
        if (submission == null && !hasSystemGrade) return 0;
        LocalDateTime deadline = task.getDeadlineAt();
        LocalDateTime submittedAt = submission == null ? null : submission.getSubmitAt();
        if (deadline == null || submittedAt == null) return hasSystemGrade || submittedAt != null ? 90 : 0;
        if (!submittedAt.isAfter(deadline)) return 100;
        if (Boolean.TRUE.equals(task.getAllowLateSubmit()) && !submittedAt.isAfter(deadline.plusDays(3))) return 75;
        return 45;
    }

    private double taskVideoCompletion(LearningTask task, Long studentId) {
        List<Long> resourceIds = parseLongIds(task.getResourceIdsJson());
        if (resourceIds.isEmpty()) return Double.NaN;
        double total = 0;
        int count = 0;
        for (Long resourceId : resourceIds) {
            CourseResource resource = courseResourceRepository.findById(resourceId).orElse(null);
            if (resource == null || resource.getDurationSeconds() == null || resource.getDurationSeconds() <= 0) continue;
            int watched = videoLearningLogRepository.findByResourceIdOrVideoId(resourceId, -Math.abs(resourceId)).stream()
                    .filter(log -> studentId.equals(log.getStudentId()))
                    .map(VideoLearningLog::getWatchedSeconds)
                    .filter(Objects::nonNull)
                    .mapToInt(Integer::intValue)
                    .sum();
            total += clamp((double) watched / Math.max(1, resource.getDurationSeconds()) * 100, 0, 100);
            count++;
        }
        return count == 0 ? Double.NaN : total / count;
    }

    private LocalDateTime evidenceTime(LearningTask task, TaskSubmission submission, GradeItem gradeItem) {
        if (gradeItem != null && gradeItem.getGradedAt() != null) return gradeItem.getGradedAt();
        if (submission != null && submission.getSubmitAt() != null) return submission.getSubmitAt();
        if (task.getUpdatedAt() != null) return task.getUpdatedAt();
        if (task.getCreatedAt() != null) return task.getCreatedAt();
        return LocalDateTime.MIN;
    }

    private String studentRiskLevel(double averageScore, double completionRate, int weakAbilityCount) {
        if (averageScore < 60 || completionRate < 55 || weakAbilityCount >= 2) return "risk";
        if (averageScore < 70 || completionRate < 75 || weakAbilityCount >= 1) return "watch";
        return "normal";
    }
    private int abilityLevel(double mastery) {
        if (mastery >= 85) return 4;
        if (mastery >= 70) return 3;
        if (mastery >= 60) return 2;
        return 1;
    }
    private String abilityLabelForTask(LearningTask task) {
        String taskType = nullToEmpty(task.getTaskType()).toUpperCase(Locale.ROOT);
        String component = nullToEmpty(task.getScoreComponent());
        String title = nullToEmpty(task.getTaskTitle());
        String text = component + " " + title;
        if (taskType.contains("EXAM") || taskType.contains("QUIZ") || text.contains("考试") || text.contains("测验") || text.contains("期中") || text.contains("期末")) return "知识理解";
        if (taskType.contains("HOMEWORK") || text.contains("作业") || text.contains("实验") || text.contains("项目") || text.contains("实践") || text.contains("报告")) return "实践应用";
        if (taskType.contains("READING") || taskType.contains("VIDEO") || text.contains("阅读") || text.contains("视频") || text.contains("资料")) return "自主学习";
        if (taskType.contains("CHECK") || taskType.contains("SIGN") || text.contains("签到") || text.contains("平时")) return "学习投入";
        return "综合表现";
    }

    private String knowledgeSummaryForTask(LearningTask task) {
        List<Long> ids = parseLongIds(task.getKnowledgeNodeIdsJson());
        if (ids.isEmpty()) return "";
        return knowledgeNodeRepository.findAllById(ids).stream()
                .filter(node -> !Boolean.TRUE.equals(node.getDeleted()))
                .map(KnowledgeNode::getNodeName)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .limit(3)
                .collect(Collectors.joining("、"));
    }
    private List<Long> parseLongIds(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            Object value = new com.fasterxml.jackson.databind.ObjectMapper().readValue(raw, Object.class);
            if (value instanceof List<?> list) {
                return list.stream().map(this::parseLongSafe).filter(Objects::nonNull).distinct().toList();
            }
        } catch (Exception ignored) {
            return Arrays.stream(raw.split(",")).map(String::trim).map(this::parseLongSafe).filter(Objects::nonNull).distinct().toList();
        }
        return List.of();
    }

    private Long parseLongSafe(Object value) {
        if (value == null) return null;
        if (value instanceof Number number) return number.longValue();
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (Exception ignored) {
            return null;
        }
    }

    private List<Map<String, Object>> componentScoresToMaps(List<ComponentScore> components) {
        return components.stream().map(component -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", component.label());
            item.put("weight", component.weight());
            item.put("active", component.active());
            item.put("taskCount", component.taskCount());
            item.put("score", component.score());
            item.put("weightedScore", component.weightedScore());
            item.put("earned", component.earned());
            item.put("possible", component.possible());
            return item;
        }).toList();
    }

    private boolean isExamTask(LearningTask task) {
        String taskType = task == null || task.getTaskType() == null ? "" : task.getTaskType().toUpperCase();
        String title = task == null || task.getTaskTitle() == null ? "" : task.getTaskTitle();
        return taskType.contains("EXAM") || taskType.contains("QUIZ") || title.contains("测验") || title.contains("考试");
    }

    private boolean isTaskCompleted(LearningTask task, Long studentId) {
        if (task == null || task.getId() == null || studentId == null) return false;
        Optional<TaskSubmission> submission = taskSubmissionRepository.findByTaskIdAndStudentId(task.getId(), studentId)
                .filter(item -> !Boolean.TRUE.equals(item.getDeleted()));
        if (submission.isPresent()) return true;
        return isExamTask(task) && examAttemptRepository.findByTaskIdAndStudentId(task.getId(), studentId)
                .filter(attempt -> attempt.getSubmittedAt() != null || attempt.getTotalScore() != null || "SUBMITTED".equals(attempt.getStatus()) || "GRADED".equals(attempt.getStatus()))
                .isPresent();
    }

    private double scoreForAnalysis(GradeComputation computation, LearningTask task, Long studentId) {
        Map<Long, Double> scoresByStudent = computation.taskScores().get(task.getId());
        if (scoresByStudent != null && scoresByStudent.containsKey(studentId)) {
            return scoresByStudent.get(studentId);
        }
        if (isExamTask(task)) {
            return examAttemptRepository.findByTaskIdAndStudentId(task.getId(), studentId)
                    .map(ExamAttempt::getTotalScore)
                    .map(this::decimalValue)
                    .orElse(0.0);
        }
        return taskSubmissionRepository.findByTaskIdAndStudentId(task.getId(), studentId)
                .filter(item -> !Boolean.TRUE.equals(item.getDeleted()))
                .map(TaskSubmission::getScore)
                .map(this::decimalValue)
                .orElse(0.0);
    }
    private boolean isScoreTask(LearningTask task) {
        return task != null
                && !"DRAFT".equals(task.getStatus())
                && taskFullScore(task) > 0
                && task.getScoreComponent() != null
                && !task.getScoreComponent().isBlank();
    }

    private boolean isPublishedScoreTask(LearningTask task) {
        return isScoreTask(task) && "GRADED".equals(task.getStatus());
    }

    private void putTaskScore(Map<Long, Map<Long, Double>> taskScores, Long taskId, Long studentId, BigDecimal score) {
        taskScores.computeIfAbsent(taskId, ignored -> new LinkedHashMap<>()).put(studentId, decimalValue(score));
    }

    private double scoreForTask(GradeComputation computation, Long taskId, Long studentId) {
        return computation.taskScores().getOrDefault(taskId, Map.of()).getOrDefault(studentId, 0.0);
    }

    private double taskFullScore(LearningTask task) {
        return decimalValue(task == null ? null : task.getTotalScore());
    }

    private double decimalValue(BigDecimal value) {
        return value == null ? 0 : value.doubleValue();
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private record ComponentWeight(String label, double value) {
    }

    private record ComponentScore(
            String label,
            double weight,
            boolean active,
            int taskCount,
            double score,
            double weightedScore,
            double earned,
            double possible
    ) {
    }

    private record StudentGradeSnapshot(
            double currentScore,
            double predictedScore,
            double activeWeight,
            List<ComponentScore> components
    ) {
    }

    private static final class TaskAnalysisAggregate {
        private final Long taskId;
        private final String title;
        private int submitted;
        private int total;
        private double scorePercentTotal;
        private int scoreCount;

        private TaskAnalysisAggregate(LearningTask task) {
            this.taskId = task.getId();
            this.title = task.getTaskTitle() == null || task.getTaskTitle().isBlank() ? "任务 #" + task.getId() : task.getTaskTitle();
        }
    }
    private record GradeComputation(
            List<ComponentWeight> weights,
            List<LearningTask> scoreTasks,
            Map<Long, Map<Long, Double>> taskScores,
            List<GradeItem> gradeItems
    ) {
    }

    private record AbilityRuleWeights(
            double scoreWeight,
            double behaviorWeight,
            double timelinessWeight,
            double difficultyWeight
    ) {
    }

    private record AbilityEvidence(
            String abilityName,
            String relatedTask,
            String detail,
            double mastery,
            double scorePercent,
            double behaviorScore,
            double timelinessScore,
            double weight,
            LocalDateTime evidenceAt
    ) {
    }

    private static class AbilityAggregate {
        private final List<AbilityEvidence> evidences = new ArrayList<>();

        void add(AbilityEvidence evidence) {
            evidences.add(evidence);
        }

        int count() {
            return evidences.size();
        }

        double totalWeight() {
            return evidences.stream().mapToDouble(AbilityEvidence::weight).sum();
        }

        double mastery() {
            return weightedAverage(AbilityEvidence::mastery);
        }

        double weightedAverage(java.util.function.ToDoubleFunction<AbilityEvidence> reader) {
            double totalWeight = totalWeight();
            if (totalWeight <= 0) return 0;
            return evidences.stream().mapToDouble(evidence -> reader.applyAsDouble(evidence) * evidence.weight()).sum() / totalWeight;
        }

        double trendDelta() {
            if (evidences.size() < 2) return 0;
            List<AbilityEvidence> ordered = evidences.stream()
                    .sorted(Comparator.comparing(AbilityEvidence::evidenceAt))
                    .toList();
            int midpoint = Math.max(1, ordered.size() / 2);
            double early = weightedAverage(ordered.subList(0, midpoint));
            double recent = weightedAverage(ordered.subList(midpoint, ordered.size()));
            return recent - early;
        }

        private double weightedAverage(List<AbilityEvidence> source) {
            double totalWeight = source.stream().mapToDouble(AbilityEvidence::weight).sum();
            if (totalWeight <= 0) return 0;
            return source.stream().mapToDouble(evidence -> evidence.mastery() * evidence.weight()).sum() / totalWeight;
        }

        List<String> relatedTasks() {
            return evidences.stream().map(AbilityEvidence::relatedTask).filter(item -> !item.isBlank()).distinct().toList();
        }

        List<String> evidenceDetails() {
            return evidences.stream().map(AbilityEvidence::detail).filter(item -> !item.isBlank()).toList();
        }
    }
    private List<TeachingClass> findTeacherCourseClasses(Long teacherId, String courseName) {
        String targetCourseName = normalizeCourseText(courseName);
        return teachingClassRepository.findByTeacherIdAndDeletedFalse(teacherId).stream()
                .filter(tc -> !"IMPORTED".equals(tc.getClassType()))
                .filter(tc -> normalizeCourseText(courseNameOf(tc)).equals(targetCourseName))
                .toList();
    }

    private String courseNameOf(TeachingClass teachingClass) {
        Map<String, Object> info = parseCourseInfoMap(teachingClass.getCourseInfoJson());
        String courseName = stringValue(info.get("courseName"));
        return courseName.isBlank() ? nullToEmpty(teachingClass.getClassName()) : courseName;
    }

    private String firstCourseInfoValue(List<TeachingClass> classes, String key, String fallback) {
        for (TeachingClass teachingClass : classes) {
            String value = stringValue(parseCourseInfoMap(teachingClass.getCourseInfoJson()).get(key));
            if (!value.isBlank()) return value;
        }
        return fallback;
    }

    private String firstCourseSemester(List<TeachingClass> classes) {
        String infoSemester = firstCourseInfoValue(classes, "semester", "");
        if (!infoSemester.isBlank()) return infoSemester;
        for (TeachingClass teachingClass : classes) {
            String semester = nullToEmpty(teachingClass.getSemester());
            if (!semester.isBlank()) return semester;
        }
        return "";
    }

    private String latestCourseUpdatedAt(List<TeachingClass> classes) {
        LocalDateTime latest = null;
        for (TeachingClass teachingClass : classes) {
            LocalDateTime timestamp = teachingClass.getUpdatedAt() != null
                    ? teachingClass.getUpdatedAt()
                    : teachingClass.getCreatedAt();
            if (timestamp != null && (latest == null || timestamp.isAfter(latest))) {
                latest = timestamp;
            }
        }
        return latest == null ? "" : latest.toString().replace('T', ' ');
    }

    private String normalizeCourseText(String value) {
        return nullToEmpty(value).trim();
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private List<Map<String, Object>> configuredGradeWeights(List<TeachingClass> classes) {
        for (TeachingClass teachingClass : classes) {
            List<Map<String, Object>> configured = mapList(parseCourseInfoMap(teachingClass.getCourseInfoJson()).get("gradeWeights"));
            if (!configured.isEmpty()) return sanitizeGradeWeights(configured);
        }
        return defaultGradeWeights();
    }

    private List<Map<String, Object>> configuredGradeSegments(List<TeachingClass> classes) {
        for (TeachingClass teachingClass : classes) {
            List<Map<String, Object>> configured = mapList(parseCourseInfoMap(teachingClass.getCourseInfoJson()).get("gradeSegments"));
            if (!configured.isEmpty()) return sanitizeGradeSegments(configured);
        }
        return defaultGradeSegments();
    }

    private List<Map<String, Object>> defaultGradeWeights() {
        return List.of();
    }

    private List<Map<String, Object>> defaultGradeSegments() {
        List<Map<String, Object>> items = new ArrayList<>();
        Object[][] values = {{"优秀", 90, 100}, {"良好", 80, 89}, {"中等", 70, 79}, {"及格", 60, 69}, {"不及格", 0, 59}};
        for (Object[] value : values) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", value[0]);
            item.put("min", value[1]);
            item.put("max", value[2]);
            items.add(item);
        }
        return items;
    }

    private List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> next = new LinkedHashMap<>();
                map.forEach((key, val) -> next.put(String.valueOf(key), val));
                result.add(next);
            }
        }
        return result;
    }

    private List<Map<String, Object>> sanitizeGradeWeights(Object raw) {
        List<Map<String, Object>> source = mapList(raw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> item : source) {
            String label = String.valueOf(item.getOrDefault("label", "")).trim();
            if (label.isBlank()) continue;
            Map<String, Object> next = new LinkedHashMap<>();
            next.put("label", label);
            next.put("value", Math.round(Math.max(0, Math.min(100, toDouble(item.get("value"), 0))) * 10) / 10.0);
            result.add(next);
        }
        return result;
    }

    private List<Map<String, Object>> sanitizeGradeSegments(Object raw) {
        List<Map<String, Object>> source = mapList(raw);
        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = 0; i < source.size(); i++) {
            Map<String, Object> item = source.get(i);
            String label = String.valueOf(item.getOrDefault("label", "分段" + (i + 1))).trim();
            int min = Math.max(0, Math.min(100, toInt(item.get("min"), 0)));
            int max = Math.max(0, Math.min(100, toInt(item.get("max"), 100)));
            Map<String, Object> next = new LinkedHashMap<>();
            next.put("label", label.isBlank() ? "分段" + (i + 1) : label);
            next.put("min", Math.min(min, max));
            next.put("max", Math.max(min, max));
            result.add(next);
        }
        return result.isEmpty() ? defaultGradeSegments() : result;
    }

    private int toInt(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private double toDouble(Object value, double fallback) {
        if (value instanceof Number number) return number.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private String taskComponentLabel(LearningTask task) {
        String component = task.getScoreComponent();
        return component == null || component.isBlank() ? taskTypeLabel(task.getTaskType()) : component;
    }
    private void parseCourseInfo(Map<String, Object> target, String courseInfoJson) {
        if (courseInfoJson == null || courseInfoJson.isBlank()) return;
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            Map<String, Object> info = mapper.readValue(courseInfoJson, Map.class);
            if (info.containsKey("courseName")) target.put("courseName", info.get("courseName"));
            if (info.containsKey("courseCode")) target.put("courseCode", info.get("courseCode"));
            if (info.containsKey("department")) target.put("department", info.get("department"));
            if (info.containsKey("semester")) target.put("semester", info.get("semester"));
            if (info.containsKey("examType")) target.put("examType", info.get("examType"));
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseCourseInfoMap(String courseInfoJson) {
        if (courseInfoJson == null || courseInfoJson.isBlank()) return Map.of();
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            return mapper.readValue(courseInfoJson, Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private String taskTypeLabel(String taskType) {
        if ("EXAM".equals(taskType)) return "测验";
        if ("HOMEWORK".equals(taskType)) return "作业";
        if ("VIDEO".equals(taskType)) return "视频学习";
        if ("READING".equals(taskType)) return "阅读学习";
        return "其他";
    }

    private ResponseEntity<byte[]> csvResponse(String filename, List<List<String>> rows) {
        StringBuilder builder = new StringBuilder("\uFEFF");
        for (List<String> row : rows) {
            builder.append(row.stream().map(this::csvEscape).collect(Collectors.joining(","))).append("\r\n");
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

    private String courseNameForClass(Long teacherId, String className) {
        return teachingClassRepository.findByTeacherIdAndDeletedFalse(teacherId).stream()
                .filter(tc -> Objects.equals(tc.getClassName(), className))
                .findFirst()
                .map(this::courseNameOf)
                .orElse("");
    }

    private String riskLabel(String risk) {
        return switch (risk) {
            case "risk" -> "高风险";
            case "watch" -> "需关注";
            default -> "正常";
        };
    }

    private String joinValues(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).filter(item -> !item.isBlank()).distinct().collect(Collectors.joining("、"));
        }
        return stringValue(value);
    }

    private String abilitySummary(Object value) {
        if (!(value instanceof List<?> list)) return "";
        return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> {
                    Map<?, ?> map = (Map<?, ?>) item;
                    return stringValue(map.get("name")) + " " + stringValue(map.get("mastery")) + "分";
                })
                .filter(item -> !item.isBlank())
                .collect(Collectors.joining("；"));
    }

    private String taskScoreSummary(Object value) {
        if (!(value instanceof List<?> list)) return "";
        return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> {
                    Map<?, ?> map = (Map<?, ?>) item;
                    String title = stringValue(map.get("title"));
                    String rawScore = stringValue(map.get("rawScore"));
                    String totalScore = stringValue(map.get("totalScore"));
                    String percent = stringValue(map.get("score"));
                    return title + "：" + rawScore + "/" + totalScore + "（" + percent + "%）";
                })
                .filter(item -> !item.isBlank())
                .collect(Collectors.joining("；"));
    }
    private Long parseUserId(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer user-")) {
            throw new com.smartcourse.backend.common.BusinessException(401, "未登录或登录已过期");
        }
        return Long.valueOf(authorization.substring("Bearer user-".length()));
    }
}







