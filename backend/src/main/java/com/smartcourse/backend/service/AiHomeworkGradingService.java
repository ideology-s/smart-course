package com.smartcourse.backend.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.entity.LearningTask;
import com.smartcourse.backend.entity.TaskSubmission;
import com.smartcourse.backend.repository.LearningTaskRepository;
import com.smartcourse.backend.repository.TaskSubmissionRepository;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AiHomeworkGradingService {

    private static final Logger log = LoggerFactory.getLogger(AiHomeworkGradingService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SYSTEM_PROMPT = """
            你是文枢智慧课程平台的作业批改助手。
            请根据作业题目、作业要求、满分、学生文字作答、附件信息和已提取正文，生成建议分与批改依据。
            只能基于输入材料评分，不能编造附件中未提供的内容；如果只有附件名/地址而没有可读正文，请明确说明需要教师复核附件。
            不要超过满分，不要给负分；只输出 JSON，不要 Markdown，不要解释，不要代码块。
            JSON 格式：
            {"score":80,"comment":"总体评语","analysis":"评分依据","improvements":["改进建议"]}
            """;

    private final DifyGatewayService difyGatewayService;
    private final TaskSubmissionRepository taskSubmissionRepository;
    private final LearningTaskRepository learningTaskRepository;

    @Value("${dify.base-url:http://localhost/v1}")
    private String difyBaseUrl;

    @Value("${dify.homework-grading-workflow-key:}")
    private String difyHomeworkGradingWorkflowKey;

    @Value("${smart-course.public-base-url:http://host.docker.internal:8080}")
    private String publicBaseUrl;

    @Value("${file.upload-dir:uploads}")
    private String uploadDir;

    public AiHomeworkGradingService(
            DifyGatewayService difyGatewayService,
            TaskSubmissionRepository taskSubmissionRepository,
            LearningTaskRepository learningTaskRepository
    ) {
        this.difyGatewayService = difyGatewayService;
        this.taskSubmissionRepository = taskSubmissionRepository;
        this.learningTaskRepository = learningTaskRepository;
    }

    public Map<String, Object> generateSuggestion(Long submissionId) {
        if (difyHomeworkGradingWorkflowKey == null || difyHomeworkGradingWorkflowKey.isBlank()) {
            throw new BusinessException(500, "AI 作业批改工作流未配置");
        }
        TaskSubmission submission = taskSubmissionRepository.findById(submissionId)
                .orElseThrow(() -> new BusinessException(404, "提交记录不存在"));
        LearningTask task = learningTaskRepository.findById(submission.getTaskId())
                .orElseThrow(() -> new BusinessException(404, "任务不存在"));
        if (!"HOMEWORK".equalsIgnoreCase(task.getTaskType())) {
            throw new BusinessException(400, "当前任务不是作业类型");
        }

        String raw = difyGatewayService.runWorkflow(difyBaseUrl, difyHomeworkGradingWorkflowKey, buildWorkflowInputs(task, submission));
        return parseSuggestion(raw, task.getTotalScore());
    }

    private Map<String, Object> buildWorkflowInputs(LearningTask task, TaskSubmission submission) {
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("system_prompt", SYSTEM_PROMPT);
        inputs.put("homework_context", buildHomeworkContext(task, submission));
        String fileName = submission.getSubmitFileName();
        String fileUrl = submission.getSubmitFileUrl();
        String attachmentMode = "NONE";
        Path imagePath = resolveLocalAttachmentPath(fileName, fileUrl, AttachmentKind.IMAGE);
        if (imagePath != null) {
            String uploadFileId = difyGatewayService.uploadFile(
                    difyBaseUrl,
                    difyHomeworkGradingWorkflowKey,
                    imagePath,
                    fileName,
                    "smart-course-teacher"
            );
            inputs.put("homework_file", Map.of(
                    "type", "image",
                    "transfer_method", "local_file",
                    "upload_file_id", uploadFileId
            ));
            attachmentMode = "homework_file";
        }
        Path documentPath = resolveLocalAttachmentPath(fileName, fileUrl, AttachmentKind.DOCUMENT);
        if (documentPath != null) {
            String uploadFileId = difyGatewayService.uploadFile(
                    difyBaseUrl,
                    difyHomeworkGradingWorkflowKey,
                    documentPath,
                    fileName,
                    "smart-course-teacher"
            );
            inputs.put("homework_file_word", Map.of(
                    "type", "document",
                    "transfer_method", "local_file",
                    "upload_file_id", uploadFileId
            ));
            attachmentMode = "homework_file_word";
            log.info("AI homework grading submission {} attachment sent to Dify as {}", submission.getId(), attachmentMode);
            return inputs;
        }
        if (isDocumentFile(fileName, fileUrl)) {
            throw new BusinessException(500, "作业附件是 Word/PDF 文档，但后端未找到本地文件，无法传给 Dify 的 homework_file_word 变量。请确认后端已重启，且 file.upload-dir 指向实际 uploads 目录。");
        }
        String imageUrl = resolveImageUrl(fileName, fileUrl);
        if (imagePath == null && !imageUrl.isBlank()) {
            inputs.put("homework_file", Map.of(
                    "type", "image",
                    "transfer_method", "remote_url",
                    "url", imageUrl
            ));
            attachmentMode = "homework_file(remote_url)";
        }
        log.info("AI homework grading submission {} attachment sent to Dify as {}", submission.getId(), attachmentMode);
        return inputs;
    }

    private String buildHomeworkContext(LearningTask task, TaskSubmission submission) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("taskId", task.getId());
        context.put("submissionId", submission.getId());
        context.put("studentId", submission.getStudentId());
        context.put("taskTitle", task.getTaskTitle());
        context.put("requirement", stripMeta(task.getDescription()));
        context.put("submitMethod", task.getSubmitMethod());
        context.put("totalScore", task.getTotalScore() == null ? BigDecimal.ZERO : task.getTotalScore());
        context.put("submitText", trim(submission.getSubmitText(), 4000));
        context.put("attachmentName", nullToEmpty(submission.getSubmitFileName()));
        context.put("attachmentUrl", nullToEmpty(submission.getSubmitFileUrl()));
        context.put("attachmentExtractedText", trim(extractTextFromExtraJson(submission.getSubmitExtraJson()), 4000));
        context.put("submittedAt", submission.getSubmitAt() == null ? "" : submission.getSubmitAt().toString());
        return toJson(context);
    }

    private String resolveImageUrl(String fileName, String fileUrl) {
        if (!isImageFile(fileName, fileUrl)) {
            return "";
        }
        String rawUrl = nullToEmpty(fileUrl).trim();
        if (rawUrl.isBlank()) {
            return "";
        }
        if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
            return replaceLocalhostWithPublicBase(rawUrl);
        }
        String base = publicBaseUrl == null || publicBaseUrl.isBlank() ? "http://host.docker.internal:8080" : publicBaseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String path = rawUrl.startsWith("/") ? rawUrl : "/" + rawUrl;
        return base + path;
    }

    private Path resolveLocalAttachmentPath(String fileName, String fileUrl, AttachmentKind kind) {
        if (!kind.matches(fileName, fileUrl)) {
            return null;
        }
        String rawUrl = nullToEmpty(fileUrl).trim();
        if (rawUrl.isBlank()) {
            return null;
        }
        String pathPart = rawUrl;
        if (pathPart.startsWith("http://") || pathPart.startsWith("https://")) {
            try {
                pathPart = URI.create(pathPart).getPath();
            } catch (IllegalArgumentException exception) {
                return null;
            }
        }
        if (!pathPart.startsWith("/uploads/")) {
            return null;
        }
        String relativePath = pathPart.substring("/uploads/".length()).replace("/", java.io.File.separator);
        Path basePath = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path filePath = basePath.resolve(relativePath).normalize();
        if (!filePath.startsWith(basePath) || !Files.exists(filePath)) {
            return null;
        }
        return filePath;
    }

    private String replaceLocalhostWithPublicBase(String rawUrl) {
        try {
            URI uri = URI.create(rawUrl);
            String host = uri.getHost();
            if (!"localhost".equalsIgnoreCase(host) && !"127.0.0.1".equals(host)) {
                return rawUrl;
            }
            String base = publicBaseUrl == null || publicBaseUrl.isBlank() ? "http://host.docker.internal:8080" : publicBaseUrl.trim();
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
            return base + path + query;
        } catch (IllegalArgumentException exception) {
            return rawUrl;
        }
    }

    private Map<String, Object> parseSuggestion(String raw, BigDecimal maxScore) {
        JsonNode root = parseJson(raw);
        BigDecimal score = clampScore(scoreValue(root.path("score")), maxScore);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("score", score);
        result.put("maxScore", maxScore == null ? BigDecimal.ZERO : maxScore);
        result.put("comment", root.path("comment").asText(root.path("reason").asText("")));
        result.put("analysis", root.path("analysis").asText(""));
        if (root.has("improvements")) {
            result.put("improvements", MAPPER.convertValue(root.path("improvements"), Object.class));
        }
        return result;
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
            throw new BusinessException(500, "AI 作业批改返回内容不是合法 JSON");
        }
    }

    private static BigDecimal scoreValue(JsonNode score) {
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
        if (safeMax.compareTo(BigDecimal.ZERO) > 0 && safeScore.compareTo(safeMax) > 0) {
            return safeMax;
        }
        return safeScore;
    }

    private static String extractTextFromExtraJson(String json) {
        if (json == null || json.isBlank()) {
            return "";
        }
        try {
            JsonNode root = MAPPER.readTree(json);
            for (String field : java.util.List.of("text", "content", "extractedText", "ocrText")) {
                String value = root.path(field).asText("");
                if (!value.isBlank()) {
                    return value;
                }
            }
        } catch (JsonProcessingException ignored) {
        }
        return "";
    }

    private static boolean isImageFile(String fileName, String fileUrl) {
        String value = (nullToEmpty(fileName) + " " + nullToEmpty(fileUrl)).toLowerCase();
        return value.matches(".*\\.(png|jpe?g|gif|webp|bmp)(\\?.*)?$");
    }

    private static boolean isDocumentFile(String fileName, String fileUrl) {
        String value = (nullToEmpty(fileName) + " " + nullToEmpty(fileUrl)).toLowerCase();
        return value.matches(".*\\.(docx?|pdf|txt|md)(\\?.*)?$");
    }

    private static String stripMeta(String value) {
        return nullToEmpty(value).replaceAll("(?s)<!--TASK_META:.*?-->", "").trim();
    }

    private static String trim(String value, int maxLength) {
        String text = nullToEmpty(value).replaceAll("\\s+", " ").trim();
        return text.length() <= maxLength ? text : text.substring(0, maxLength) + "...";
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new BusinessException(500, "AI 作业批改上下文序列化失败");
        }
    }

    private enum AttachmentKind {
        IMAGE {
            @Override
            boolean matches(String fileName, String fileUrl) {
                return isImageFile(fileName, fileUrl);
            }
        },
        DOCUMENT {
            @Override
            boolean matches(String fileName, String fileUrl) {
                return isDocumentFile(fileName, fileUrl);
            }
        };

        abstract boolean matches(String fileName, String fileUrl);
    }
}
