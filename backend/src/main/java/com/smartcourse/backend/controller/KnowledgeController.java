package com.smartcourse.backend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.dto.ApiRequests.CreateKnowledgeEdgeRequest;
import com.smartcourse.backend.dto.ApiRequests.CreateKnowledgeNodeRequest;
import com.smartcourse.backend.dto.ApiRequests.UpdateKnowledgeEdgeRequest;
import com.smartcourse.backend.dto.ApiRequests.UpdateKnowledgeNodeRequest;
import com.smartcourse.backend.entity.KnowledgeEdge;
import com.smartcourse.backend.entity.KnowledgeNode;
import com.smartcourse.backend.entity.TeachingClass;
import com.smartcourse.backend.repository.KnowledgeEdgeRepository;
import com.smartcourse.backend.repository.KnowledgeNodeRepository;
import com.smartcourse.backend.repository.TeachingClassRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
@RequestMapping("/api/knowledge")
public class KnowledgeController {

    private final KnowledgeNodeRepository knowledgeNodeRepository;
    private final KnowledgeEdgeRepository knowledgeEdgeRepository;
    private final TeachingClassRepository teachingClassRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public KnowledgeController(
            KnowledgeNodeRepository knowledgeNodeRepository,
            KnowledgeEdgeRepository knowledgeEdgeRepository,
            TeachingClassRepository teachingClassRepository
    ) {
        this.knowledgeNodeRepository = knowledgeNodeRepository;
        this.knowledgeEdgeRepository = knowledgeEdgeRepository;
        this.teachingClassRepository = teachingClassRepository;
    }

    @PostMapping("/nodes")
    public ApiResponse<KnowledgeNode> createNode(@RequestBody CreateKnowledgeNodeRequest request) {
        KnowledgeNode node = new KnowledgeNode();
        node.setCourseId(request.courseId());
        node.setCatalogNodeId(request.catalogNodeId());
        node.setNodeName(request.nodeName());
        node.setNodeCode(request.nodeCode());
        node.setDescription(request.description());
        node.setDifficulty(request.difficulty());
        node.setLevel(request.level());
        node.setParentId(request.parentId());
        node.setSourceType("MANUAL");
        node.setStatus("CONFIRMED");
        return ApiResponse.success(knowledgeNodeRepository.save(node));
    }

    @PostMapping("/edges")
    public ApiResponse<KnowledgeEdge> createEdge(@RequestBody CreateKnowledgeEdgeRequest request) {
        KnowledgeEdge edge = new KnowledgeEdge();
        edge.setSourceNodeId(request.sourceNodeId());
        edge.setTargetNodeId(request.targetNodeId());
        edge.setRelationType(request.relationType());
        BigDecimal weight = request.weight();
        edge.setWeight(weight == null ? BigDecimal.ONE : weight);
        edge.setSourceType("MANUAL");
        return ApiResponse.success(knowledgeEdgeRepository.save(edge));
    }

    @GetMapping("/graph")
    public ApiResponse<Map<String, Object>> graph(@RequestParam(required = false) Long courseId) {
        List<KnowledgeNode> nodes = courseId == null
                ? knowledgeNodeRepository.findByDeletedFalse()
                : knowledgeNodeRepository.findByCourseIdAndDeletedFalse(courseId);
        Set<Long> nodeIds = nodes.stream().map(KnowledgeNode::getId).collect(Collectors.toSet());
        return ApiResponse.success(Map.of(
                "nodes", nodes,
                "edges", knowledgeEdgeRepository.findByDeletedFalse().stream()
                        .filter(edge -> nodeIds.contains(edge.getSourceNodeId()) && nodeIds.contains(edge.getTargetNodeId()))
                        .toList()
        ));
    }

    @PutMapping("/nodes/{nodeId}")
    public ApiResponse<KnowledgeNode> updateNode(@PathVariable Long nodeId, @RequestBody UpdateKnowledgeNodeRequest request) {
        KnowledgeNode node = knowledgeNodeRepository.findById(nodeId)
                .orElseThrow(() -> new BusinessException(6001, "知识点不存在"));
        if (request.courseId() != null) {
            node.setCourseId(request.courseId());
        }
        if (request.catalogNodeId() != null) {
            node.setCatalogNodeId(request.catalogNodeId());
        }
        if (request.nodeName() != null) {
            node.setNodeName(request.nodeName());
        }
        if (request.nodeCode() != null) {
            node.setNodeCode(request.nodeCode());
        }
        if (request.description() != null) {
            node.setDescription(request.description());
        }
        if (request.difficulty() != null) {
            node.setDifficulty(request.difficulty());
        }
        if (request.level() != null) {
            node.setLevel(request.level());
        }
        if (request.parentId() != null) {
            if (request.parentId().equals(nodeId)) {
                throw new BusinessException(400, "不能将自己设为父节点");
            }
            node.setParentId(request.parentId());
        }
        return ApiResponse.success(knowledgeNodeRepository.save(node));
    }

    @DeleteMapping("/nodes/{nodeId}")
    public ApiResponse<Void> deleteNode(@PathVariable Long nodeId) {
        KnowledgeNode node = knowledgeNodeRepository.findById(nodeId)
                .orElseThrow(() -> new BusinessException(6001, "知识点不存在"));
        node.setDeleted(true);
        knowledgeNodeRepository.save(node);
        return ApiResponse.success();
    }

    @PutMapping("/edges/{edgeId}")
    public ApiResponse<KnowledgeEdge> updateEdge(@PathVariable Long edgeId, @RequestBody UpdateKnowledgeEdgeRequest request) {
        KnowledgeEdge edge = knowledgeEdgeRepository.findById(edgeId)
                .orElseThrow(() -> new BusinessException(6001, "关系不存在"));
        if (request.relationType() != null) {
            edge.setRelationType(request.relationType());
        }
        if (request.weight() != null) {
            edge.setWeight(request.weight());
        }
        return ApiResponse.success(knowledgeEdgeRepository.save(edge));
    }

    @DeleteMapping("/edges/{edgeId}")
    public ApiResponse<Void> deleteEdge(@PathVariable Long edgeId) {
        KnowledgeEdge edge = knowledgeEdgeRepository.findById(edgeId)
                .orElseThrow(() -> new BusinessException(6001, "关系不存在"));
        edge.setDeleted(true);
        knowledgeEdgeRepository.save(edge);
        return ApiResponse.success();
    }

    @GetMapping("/courses")
    public ApiResponse<List<Map<String, Object>>> getTeacherCourses(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long teacherId = parseUserId(authorization);
        List<TeachingClass> classes = teachingClassRepository.findByTeacherIdAndDeletedFalse(teacherId);

        Set<String> seenCourses = new HashSet<>();
        List<Map<String, Object>> courses = new ArrayList<>();

        for (TeachingClass tc : classes) {
            Map<String, Object> courseInfo = parseCourseInfo(tc.getCourseInfoJson());
            String courseName = String.valueOf(courseInfo.getOrDefault("courseName", tc.getClassName()));

            if (!seenCourses.contains(courseName)) {
                seenCourses.add(courseName);
                Map<String, Object> course = new LinkedHashMap<>();
                course.put("id", tc.getId());
                course.put("courseName", courseName);
                course.put("className", tc.getClassName());
                course.put("semester", tc.getSemester());
                courses.add(course);
            }
        }

        return ApiResponse.success(courses);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseCourseInfo(String courseInfoJson) {
        if (courseInfoJson == null || courseInfoJson.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(courseInfoJson, Map.class);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Long parseUserId(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer user-")) {
            throw new BusinessException(401, "未登录或登录已过期");
        }
        return Long.valueOf(authorization.substring("Bearer user-".length()));
    }
}
