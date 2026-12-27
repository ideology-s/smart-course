package com.smartcourse.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.dto.AiCourseCatalogDraft;
import com.smartcourse.backend.entity.TeachingClass;
import com.smartcourse.backend.repository.TeachingClassRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AiCourseCatalogService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String DEFAULT_ERROR_MESSAGE = "AI 大纲识别失败，请重试";

    private final AiChatService aiChatService;
    private final TeachingClassRepository teachingClassRepository;

    public AiCourseCatalogService(
            AiChatService aiChatService,
            TeachingClassRepository teachingClassRepository
    ) {
        this.aiChatService = aiChatService;
        this.teachingClassRepository = teachingClassRepository;
    }

    public AiCourseCatalogDraft generateDraft(Long courseId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "请先上传大纲文件");
        }

        TeachingClass teachingClass = teachingClassRepository.findById(courseId)
                .orElseThrow(() -> new BusinessException(404, "课程不存在"));

        String outlineText = extractOutlineText(file);
        if (outlineText.isBlank()) {
            throw new BusinessException(400, "未识别到可用的大纲内容，请更换文件后重试");
        }

        String context = buildContext(teachingClass, file.getOriginalFilename(), outlineText);
        String raw = aiChatService.generateCourseCatalogDraft(context);
        return parseDraft(raw);
    }

    private String buildContext(TeachingClass teachingClass, String originalFilename, String outlineText) {
        StringBuilder builder = new StringBuilder();
        builder.append("课程名称: ").append(resolveCourseName(teachingClass)).append('\n');
        builder.append("班级名称: ").append(nullToEmpty(teachingClass.getClassName())).append('\n');
        builder.append("学期: ").append(nullToEmpty(teachingClass.getSemester())).append('\n');
        builder.append("文件名: ").append(nullToEmpty(originalFilename)).append('\n');
        builder.append("\n以下是课程大纲文本，请按章节结构提取目录：\n");
        builder.append(outlineText);
        return builder.toString();
    }

    private String extractOutlineText(MultipartFile file) {
        try {
            String filename = nullToEmpty(file.getOriginalFilename()).toLowerCase();
            if (filename.endsWith(".docx")) {
                return normalizeText(extractDocxText(file));
            }
            return normalizeText(new String(file.getBytes(), StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new BusinessException(500, "读取大纲文件失败");
        }
    }

    private String extractDocxText(MultipartFile file) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (ZipInputStream zip = new ZipInputStream(file.getInputStream(), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (!"word/document.xml".equals(entry.getName())) {
                    continue;
                }
                String xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                builder.append(xml
                        .replaceAll("</w:p>", "\n")
                        .replaceAll("<[^>]+>", "")
                        .replace("&lt;", "<")
                        .replace("&gt;", ">")
                        .replace("&amp;", "&")
                        .replace("&quot;", "\"")
                        .replace("&apos;", "'"));
                break;
            }
        }
        return builder.toString();
    }

    private String normalizeText(String value) {
        String text = trimToEmpty(value)
                .replace('\u0000', ' ')
                .replaceAll("[\\p{Cntrl}&&[^\r\n\t]]", " ")
                .replaceAll("[ \t]{2,}", " ")
                .replaceAll("\n{3,}", "\n\n")
                .trim();
        return text.length() > 12000 ? text.substring(0, 12000) : text;
    }

    private AiCourseCatalogDraft parseDraft(String raw) {
        try {
            JsonNode root = MAPPER.readTree(stripCodeFence(raw));
            JsonNode nodesNode = root.path("nodes");
            if (!nodesNode.isArray() || nodesNode.isEmpty()) {
                throw new BusinessException(500, DEFAULT_ERROR_MESSAGE);
            }

            Map<String, AiCourseCatalogDraft.Node> nodesByCode = new LinkedHashMap<>();
            for (JsonNode node : nodesNode) {
                String code = node.path("code").asText("").trim();
                if (code.isBlank()) {
                    throw new BusinessException(500, DEFAULT_ERROR_MESSAGE);
                }

                List<String> knowledgePoints = new ArrayList<>();
                JsonNode pointsNode = node.path("knowledgePoints");
                if (pointsNode.isArray()) {
                    for (JsonNode point : pointsNode) {
                        String value = point.asText("").trim();
                        if (!value.isBlank() && !knowledgePoints.contains(value)) {
                            knowledgePoints.add(value);
                        }
                    }
                }

                nodesByCode.put(code, new AiCourseCatalogDraft.Node(
                        defaultIfBlank(node.path("title").asText(""), code),
                        normalizeNodeType(node.path("nodeType").asText("")),
                        code,
                        trimToNull(node.path("parentCode").asText("")),
                        knowledgePoints
                ));
            }

            return new AiCourseCatalogDraft(new ArrayList<>(nodesByCode.values()));
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(500, DEFAULT_ERROR_MESSAGE);
        }
    }

    private String resolveCourseName(TeachingClass teachingClass) {
        String courseInfoJson = teachingClass.getCourseInfoJson();
        if (courseInfoJson == null || courseInfoJson.isBlank()) {
            return nullToEmpty(teachingClass.getClassName());
        }
        try {
            JsonNode root = MAPPER.readTree(courseInfoJson);
            String courseName = root.path("courseName").asText("");
            if (courseName.isBlank()) {
                courseName = root.path("name").asText("");
            }
            return courseName.isBlank() ? nullToEmpty(teachingClass.getClassName()) : courseName;
        } catch (Exception ex) {
            return nullToEmpty(teachingClass.getClassName());
        }
    }

    private String normalizeNodeType(String nodeType) {
        return "节".equals(nodeType) ? "节" : "章";
    }

    private String stripCodeFence(String raw) {
        String trimmed = trimToEmpty(raw);
        if (trimmed.startsWith("```")) {
            int firstLineBreak = trimmed.indexOf('\n');
            int lastFence = trimmed.lastIndexOf("```");
            if (firstLineBreak >= 0 && lastFence > firstLineBreak) {
                return trimmed.substring(firstLineBreak + 1, lastFence).trim();
            }
        }
        return trimmed;
    }

    private String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private String trimToNull(String value) {
        String trimmed = trimToEmpty(value);
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String defaultIfBlank(String value, String fallback) {
        String trimmed = trimToEmpty(value);
        return trimmed.isEmpty() ? fallback : trimmed;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
