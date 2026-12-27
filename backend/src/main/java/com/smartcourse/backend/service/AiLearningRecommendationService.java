package com.smartcourse.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.entity.CourseResource;
import com.smartcourse.backend.entity.GradeItem;
import com.smartcourse.backend.entity.KnowledgeNode;
import com.smartcourse.backend.entity.LearningTask;
import com.smartcourse.backend.entity.StudentProfile;
import com.smartcourse.backend.entity.TaskSubmission;
import com.smartcourse.backend.entity.TeachingClass;
import com.smartcourse.backend.entity.User;
import com.smartcourse.backend.repository.CourseResourceRepository;
import com.smartcourse.backend.repository.GradeItemRepository;
import com.smartcourse.backend.repository.KnowledgeNodeRepository;
import com.smartcourse.backend.repository.LearningTaskRepository;
import com.smartcourse.backend.repository.StudentProfileRepository;
import com.smartcourse.backend.repository.TaskSubmissionRepository;
import com.smartcourse.backend.repository.TeachingClassRepository;
import com.smartcourse.backend.repository.UserRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AiLearningRecommendationService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_CONTEXT_ITEMS = 30;
    private static final String SYSTEM_PROMPT = """
            你是文枢智慧课程平台的个性化学习内容推荐助手。
            请根据学生成绩、任务完成情况、低分任务、薄弱知识点和课程资源，
            生成面向教师查看的个性化学习建议。
            推荐必须基于输入中的真实任务、资源和知识点，不要编造不存在的 resourceId 或 taskId。
            只输出 JSON，不要 Markdown，不要解释，不要代码块。
            JSON 格式：
            {"summary":"一句话概述","priority":"最优先处理建议",
             "weakPoints":["知识点"],
             "resources":[{"resourceId":1,"title":"资源标题","type":"VIDEO","reason":"推荐原因"}],
             "tasks":[{"taskId":1,"title":"任务标题","reason":"建议原因"}],
             "actions":["可执行学习动作"]}
            """;

    private final DifyGatewayService difyGatewayService;
    private final TeachingClassRepository teachingClassRepository;
    private final UserRepository userRepository;
    private final StudentProfileRepository studentProfileRepository;
    private final LearningTaskRepository learningTaskRepository;
    private final TaskSubmissionRepository taskSubmissionRepository;
    private final GradeItemRepository gradeItemRepository;
    private final CourseResourceRepository courseResourceRepository;
    private final KnowledgeNodeRepository knowledgeNodeRepository;

    @Value("${dify.base-url:http://localhost/v1}")
    private String difyBaseUrl;

    @Value("${dify.learning-recommendation-workflow-key:}")
    private String difyLearningRecommendationWorkflowKey;

    public AiLearningRecommendationService(
            DifyGatewayService difyGatewayService,
            TeachingClassRepository teachingClassRepository,
            UserRepository userRepository,
            StudentProfileRepository studentProfileRepository,
            LearningTaskRepository learningTaskRepository,
            TaskSubmissionRepository taskSubmissionRepository,
            GradeItemRepository gradeItemRepository,
            CourseResourceRepository courseResourceRepository,
            KnowledgeNodeRepository knowledgeNodeRepository
    ) {
        this.difyGatewayService = difyGatewayService;
        this.teachingClassRepository = teachingClassRepository;
        this.userRepository = userRepository;
        this.studentProfileRepository = studentProfileRepository;
        this.learningTaskRepository = learningTaskRepository;
        this.taskSubmissionRepository = taskSubmissionRepository;
        this.gradeItemRepository = gradeItemRepository;
        this.courseResourceRepository = courseResourceRepository;
        this.knowledgeNodeRepository = knowledgeNodeRepository;
    }

    public Map<String, Object> generateRecommendation(Long classId, Long studentId) {
        if (classId == null || studentId == null) {
            throw new BusinessException(400, "请选择班级和学生");
        }
        if (difyLearningRecommendationWorkflowKey == null || difyLearningRecommendationWorkflowKey.isBlank()) {
            throw new BusinessException(500, "个性化学习推荐工作流未配置");
        }

        String context = buildRecommendationContext(classId, studentId);
        String raw = difyGatewayService.runWorkflow(
                difyBaseUrl,
                difyLearningRecommendationWorkflowKey,
                Map.of(
                        "system_prompt", SYSTEM_PROMPT,
                        "recommendation_context", context
                )
        );
        return parseRecommendation(raw);
    }

    private String buildRecommendationContext(Long classId, Long studentId) {
        TeachingClass teachingClass = teachingClassRepository.findById(classId)
                .orElseThrow(() -> new BusinessException(404, "班级不存在"));
        User student = userRepository.findByIdAndDeletedFalse(studentId)
                .orElseThrow(() -> new BusinessException(404, "学生不存在"));
        StudentProfile profile = studentProfileRepository.findByUserIdAndDeletedFalse(studentId).orElse(null);
        List<LearningTask> tasks = learningTaskRepository.findByClassIdAndDeletedFalse(classId);
        List<GradeItem> grades = gradeItemRepository.findByClassIdAndStudentId(classId, studentId);
        List<CourseResource> resources = courseResourceRepository.findByClassIdAndDeletedFalse(classId);
        List<KnowledgeNode> knowledgeNodes = knowledgeNodeRepository.findByCourseIdAndDeletedFalse(classId);

        Map<Long, GradeItem> gradeByTask = new LinkedHashMap<>();
        for (GradeItem grade : grades) {
            if (grade.getTaskId() != null) {
                gradeByTask.put(grade.getTaskId(), grade);
            }
        }

        int completedTasks = 0;
        List<Map<String, Object>> taskItems = new ArrayList<>();
        for (LearningTask task : tasks.stream().limit(MAX_CONTEXT_ITEMS).toList()) {
            Optional<TaskSubmission> submission = taskSubmissionRepository.findByTaskIdAndStudentId(task.getId(), studentId)
                    .filter(item -> !Boolean.TRUE.equals(item.getDeleted()));
            if (submission.isPresent()) {
                completedTasks += 1;
            }
            GradeItem grade = gradeByTask.get(task.getId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("taskId", task.getId());
            item.put("title", task.getTaskTitle());
            item.put("type", task.getTaskType());
            item.put("totalScore", task.getTotalScore());
            item.put("submitted", submission.isPresent());
            item.put("score", grade == null ? null : grade.getScore());
            item.put("scoreRate", scoreRate(grade));
            item.put("teacherComment", submission.map(TaskSubmission::getTeacherComment).orElse(""));
            item.put("knowledgeNodeIds", parseLongList(task.getKnowledgeNodeIdsJson()));
            item.put("resourceIds", parseLongList(task.getResourceIdsJson()));
            taskItems.add(item);
        }

        List<Map<String, Object>> resourceItems = resources.stream()
                .limit(MAX_CONTEXT_ITEMS)
                .map(resource -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("resourceId", resource.getId());
                    item.put("title", resource.getResourceTitle());
                    item.put("type", resource.getResourceType());
                    item.put("knowledgeNodeIds", parseLongList(resource.getKnowledgeNodeIdsJson()));
                    item.put("durationSeconds", resource.getDurationSeconds());
                    return item;
                })
                .toList();

        List<Map<String, Object>> knowledgeItems = knowledgeNodes.stream()
                .limit(MAX_CONTEXT_ITEMS)
                .map(node -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("nodeId", node.getId());
                    item.put("name", node.getNodeName());
                    item.put("difficulty", node.getDifficulty());
                    item.put("description", trim(node.getDescription(), 120));
                    return item;
                })
                .toList();

        Map<String, Object> context = new LinkedHashMap<>();
        context.put("course", Map.of(
                "classId", teachingClass.getId(),
                "className", nullToEmpty(teachingClass.getClassName()),
                "courseName", courseNameOf(teachingClass)
        ));
        context.put("student", Map.of(
                "studentId", student.getId(),
                "name", nullToEmpty(student.getRealName()),
                "studentNo", profile == null ? nullToEmpty(student.getUsername()) : nullToEmpty(profile.getStudentNo())
        ));
        context.put("summary", Map.of(
                "averageScore", averageScore(grades),
                "completedTasks", completedTasks,
                "totalTasks", tasks.size(),
                "completionRate", tasks.isEmpty() ? 0 : Math.round(completedTasks * 1000.0 / tasks.size()) / 10.0
        ));
        context.put("tasks", taskItems);
        context.put("resources", resourceItems);
        context.put("knowledgeNodes", knowledgeItems);
        return toJson(context);
    }

    private Map<String, Object> parseRecommendation(String raw) {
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
            JsonNode node = MAPPER.readTree(content);
            return MAPPER.convertValue(node, new TypeReference<>() {
            });
        } catch (JsonProcessingException exception) {
            throw new BusinessException(500, "AI 学习推荐返回内容不是合法 JSON");
        }
    }

    private static double averageScore(List<GradeItem> grades) {
        double total = 0;
        int count = 0;
        for (GradeItem grade : grades) {
            if (grade.getScore() != null) {
                total += grade.getScore().doubleValue();
                count += 1;
            }
        }
        return count == 0 ? 0 : Math.round(total / count * 10) / 10.0;
    }

    private static Double scoreRate(GradeItem grade) {
        if (grade == null || grade.getScore() == null || grade.getTotalScore() == null
                || grade.getTotalScore().compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        return Math.round(grade.getScore().doubleValue() / grade.getTotalScore().doubleValue() * 1000) / 10.0;
    }

    private static List<Long> parseLongList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return MAPPER.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    private static String courseNameOf(TeachingClass teachingClass) {
        String json = teachingClass.getCourseInfoJson();
        if (json == null || json.isBlank()) {
            return nullToEmpty(teachingClass.getClassName());
        }
        try {
            JsonNode root = MAPPER.readTree(json);
            String courseName = root.path("courseName").asText("");
            return courseName.isBlank() ? nullToEmpty(teachingClass.getClassName()) : courseName;
        } catch (JsonProcessingException exception) {
            return nullToEmpty(teachingClass.getClassName());
        }
    }

    private static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new BusinessException(500, "AI 学习推荐上下文序列化失败");
        }
    }

    private static String trim(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        return normalized.length() <= maxLength ? normalized : normalized.substring(0, maxLength) + "...";
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
