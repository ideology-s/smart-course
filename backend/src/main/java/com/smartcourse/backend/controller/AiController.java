package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.dto.AiCourseCatalogDraft;
import com.smartcourse.backend.dto.AiKnowledgeGraphDraft;
import com.smartcourse.backend.dto.ApiRequests.AiReviewRequest;
import com.smartcourse.backend.dto.ApiRequests.KnowledgeExtractRequest;
import com.smartcourse.backend.dto.ApiRequests.RecommendationRequest;
import com.smartcourse.backend.entity.AiResult;
import com.smartcourse.backend.repository.AiResultRepository;
import com.smartcourse.backend.service.AiCourseCatalogService;
import com.smartcourse.backend.service.AiKnowledgeGraphService;
import java.time.LocalDateTime;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/ai")
public class AiController {

    private final AiResultRepository aiResultRepository;
    private final AiKnowledgeGraphService aiKnowledgeGraphService;
    private final AiCourseCatalogService aiCourseCatalogService;

    public AiController(
            AiResultRepository aiResultRepository,
            AiKnowledgeGraphService aiKnowledgeGraphService,
            AiCourseCatalogService aiCourseCatalogService
    ) {
        this.aiResultRepository = aiResultRepository;
        this.aiKnowledgeGraphService = aiKnowledgeGraphService;
        this.aiCourseCatalogService = aiCourseCatalogService;
    }

    public record KnowledgeGraphDraftRequest(Long courseId) {
    }

    @PostMapping("/knowledge-extract")
    public ApiResponse<AiResult> extractKnowledge(@RequestBody KnowledgeExtractRequest request) {
        AiResult result = new AiResult();
        result.setResultType("KNOWLEDGE_EXTRACT");
        result.setTargetType("RESOURCE");
        result.setTargetId(request.resourceId());
        result.setResultJson("{\"candidates\":[]}");
        result.setStatus("PENDING");
        result.setCreatedAt(LocalDateTime.now());
        result.setUpdatedAt(LocalDateTime.now());
        return ApiResponse.success(aiResultRepository.save(result));
    }

    @PostMapping("/knowledge-graph-draft")
    public ApiResponse<AiKnowledgeGraphDraft> generateKnowledgeGraphDraft(
            @RequestBody KnowledgeGraphDraftRequest request
    ) {
        return ApiResponse.success(aiKnowledgeGraphService.generateDraft(request.courseId()));
    }

    @PostMapping("/course-catalog-draft")
    public ApiResponse<AiCourseCatalogDraft> generateCourseCatalogDraft(
            @RequestParam Long courseId,
            @RequestParam MultipartFile file
    ) {
        return ApiResponse.success(aiCourseCatalogService.generateDraft(courseId, file));
    }

    @GetMapping("/results/{resultId}")
    public ApiResponse<AiResult> getResult(@PathVariable Long resultId) {
        AiResult result = aiResultRepository.findById(resultId)
                .orElseThrow(() -> new BusinessException(7001, "AI 结果不存在"));
        return ApiResponse.success(result);
    }

    @PostMapping("/recommendations")
    public ApiResponse<AiResult> createRecommendations(@RequestBody RecommendationRequest request) {
        AiResult result = new AiResult();
        result.setResultType("RECOMMENDATION");
        result.setClassId(request.classId());
        result.setStudentId(request.studentId());
        result.setTargetType("STUDENT");
        result.setTargetId(request.studentId());
        result.setResultJson("{\"recommendations\":[]}");
        result.setStatus("SUCCEEDED");
        result.setCreatedAt(LocalDateTime.now());
        result.setUpdatedAt(LocalDateTime.now());
        return ApiResponse.success(aiResultRepository.save(result));
    }

    @PostMapping("/review")
    public ApiResponse<AiResult> review(@RequestBody AiReviewRequest request) {
        AiResult result = new AiResult();
        result.setResultType("REVIEW");
        result.setTargetType(request.targetType());
        result.setTargetId(request.targetId());
        result.setResultJson("{\"suggestedScore\":0,\"feedback\":\"\"}");
        result.setStatus("PENDING");
        result.setCreatedAt(LocalDateTime.now());
        result.setUpdatedAt(LocalDateTime.now());
        return ApiResponse.success(aiResultRepository.save(result));
    }
}
