package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.entity.*;
import com.smartcourse.backend.repository.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "教师端-工作台")
@RestController
@RequestMapping("/api/teacher/dashboard")
public class TeacherDashboardController {

    private final TeachingClassRepository teachingClassRepository;
    private final ClassStudentRepository classStudentRepository;
    private final LearningTaskRepository learningTaskRepository;
    private final TaskSubmissionRepository taskSubmissionRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final CourseResourceRepository courseResourceRepository;

    public TeacherDashboardController(
            TeachingClassRepository teachingClassRepository,
            ClassStudentRepository classStudentRepository,
            LearningTaskRepository learningTaskRepository,
            TaskSubmissionRepository taskSubmissionRepository,
            ExamAttemptRepository examAttemptRepository,
            CourseResourceRepository courseResourceRepository
    ) {
        this.teachingClassRepository = teachingClassRepository;
        this.classStudentRepository = classStudentRepository;
        this.learningTaskRepository = learningTaskRepository;
        this.taskSubmissionRepository = taskSubmissionRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.courseResourceRepository = courseResourceRepository;
    }

    @Operation(summary = "获取工作台概览数据")
    @GetMapping("/overview")
    public ApiResponse<Map<String, Object>> getOverview(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long teacherId = parseUserId(authorization);
        List<TeachingClass> classes = teachingClassRepository.findByTeacherIdAndDeletedFalse(teacherId).stream()
                .filter(tc -> !"IMPORTED".equals(tc.getClassType()))
                .toList();

        // 统计课程数
        Set<String> courseNames = new HashSet<>();
        int totalStudents = 0;
        int totalTasks = 0;
        int completedTasks = 0;
        int totalTaskAssignments = 0;

        for (TeachingClass tc : classes) {
            Map<String, Object> info = parseCourseInfo(tc.getCourseInfoJson());
            String courseName = String.valueOf(info.getOrDefault("courseName", tc.getClassName()));
            courseNames.add(courseName);

            List<ClassStudent> students = classStudentRepository.findByClassIdAndDeletedFalse(tc.getId());
            int classStudentCount = students.size();
            totalStudents += classStudentCount;

            List<LearningTask> tasks = learningTaskRepository.findByClassIdAndDeletedFalse(tc.getId());
            totalTasks += tasks.size();
            totalTaskAssignments += tasks.size() * classStudentCount;

            for (LearningTask task : tasks) {
                completedTasks += countSubmittedStudents(task);
            }
        }

        // 计算完成率
        double completionRate = totalTaskAssignments == 0 ? 0 : (double) completedTasks / totalTaskAssignments * 100;

        // 构建 KPI 卡片
        List<Map<String, Object>> kpiCards = new ArrayList<>();
        kpiCards.add(Map.of("label", "负责课程", "value", String.valueOf(courseNames.size()), "unit", "门"));
        kpiCards.add(Map.of("label", "教学班级", "value", String.valueOf(classes.size()), "unit", "个"));
        kpiCards.add(Map.of("label", "学生总数", "value", String.valueOf(totalStudents), "unit", "人"));
        kpiCards.add(Map.of("label", "本周任务完成率", "value", String.valueOf(Math.round(completionRate)), "unit", "%"));

        // 获取最近任务
        List<Map<String, Object>> recentTasks = new ArrayList<>();
        List<LearningTask> allTasks = new ArrayList<>();
        for (TeachingClass tc : classes) {
            allTasks.addAll(learningTaskRepository.findByClassIdAndDeletedFalse(tc.getId()));
        }
        allTasks.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MM-dd HH:mm");
        for (LearningTask task : allTasks.subList(0, Math.min(4, allTasks.size()))) {
            int submitted = countSubmittedStudents(task);
            int total = classStudentRepository.findByClassIdAndDeletedFalse(task.getClassId()).size();
            int rate = total == 0 ? 0 : (int) Math.round((double) submitted / total * 100);
            Map<String, Object> taskInfo = new LinkedHashMap<>();
            taskInfo.put("title", task.getTaskTitle());
            taskInfo.put("status", deriveTaskStatusLabel(task));
            taskInfo.put("deadline", task.getDeadlineAt() != null ? task.getDeadlineAt().format(formatter) : "无截止日期");
            taskInfo.put("submitted", submitted);
            taskInfo.put("total", total);
            taskInfo.put("rate", rate);
            recentTasks.add(taskInfo);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("kpiCards", kpiCards);
        result.put("recentTasks", recentTasks);
        result.put("todoCount", 0);
        result.put("warningCount", 0);

        return ApiResponse.success(result);
    }

    private int countSubmittedStudents(LearningTask task) {
        if ("EXAM".equals(task.getTaskType())) {
            return (int) examAttemptRepository.findByTaskIdOrderBySubmittedAtDesc(task.getId()).stream()
                    .filter(attempt -> attempt.getSubmittedAt() != null)
                    .map(ExamAttempt::getStudentId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .count();
        }
        return (int) taskSubmissionRepository.findByTaskIdAndDeletedFalse(task.getId()).stream()
                .filter(submission -> submission.getSubmitAt() != null)
                .filter(submission -> !"MISSING".equals(submission.getStatus()) && !"NOT_SUBMITTED".equals(submission.getStatus()))
                .map(TaskSubmission::getStudentId)
                .filter(Objects::nonNull)
                .distinct()
                .count();
    }

    private String deriveTaskStatusLabel(LearningTask task) {
        if ("GRADED".equals(task.getStatus())) {
            return "已完成";
        }
        if ("READY_TO_PUBLISH".equals(task.getStatus())) {
            return "待发布";
        }
        LocalDateTime now = LocalDateTime.now();
        if (task.getStartAt() != null && now.isBefore(task.getStartAt())) {
            return "待进行";
        }
        if (task.getDeadlineAt() != null && now.isAfter(task.getDeadlineAt())) {
            return isCompletionReviewTask(task) ? "待发布" : "待批改";
        }
        return "进行中";
    }

    private boolean isCompletionReviewTask(LearningTask task) {
        String type = task.getTaskType();
        return "CHECKIN".equals(type) || "READING".equals(type) || "VIDEO".equals(type);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseCourseInfo(String courseInfoJson) {
        if (courseInfoJson == null || courseInfoJson.isBlank()) return Map.of();
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            return mapper.readValue(courseInfoJson, Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Long parseUserId(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer user-")) {
            throw new com.smartcourse.backend.common.BusinessException(401, "未登录或登录已过期");
        }
        return Long.valueOf(authorization.substring("Bearer user-".length()));
    }
}
