package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.common.PageResult;
import com.smartcourse.backend.dto.ApiRequests.FileUploadResponse;
import com.smartcourse.backend.entity.CourseVideo;
import com.smartcourse.backend.entity.VideoLearningLog;
import com.smartcourse.backend.repository.CourseVideoRepository;
import com.smartcourse.backend.repository.VideoLearningLogRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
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
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/videos")
public class VideoController {

    private final CourseVideoRepository videoRepository;
    private final VideoLearningLogRepository videoLogRepository;

    @Value("${file.upload-dir:uploads}")
    private String uploadDir;

    public VideoController(
            CourseVideoRepository videoRepository,
            VideoLearningLogRepository videoLogRepository
    ) {
        this.videoRepository = videoRepository;
        this.videoLogRepository = videoLogRepository;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<CourseVideo> uploadVideo(
            @RequestParam("file") MultipartFile file,
            @RequestParam Long classId,
            @RequestParam Long uploaderId,
            @RequestParam String title,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) String chapterTitle,
            @RequestParam(required = false) Integer durationSeconds,
            @RequestParam(defaultValue = "0") Integer sortOrder
    ) {
        if (file.isEmpty()) {
            throw new BusinessException(400, "文件不能为空");
        }

        String fileUrl;
        String fileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "";
        long fileSize = file.getSize();
        String mimeType = file.getContentType() != null ? file.getContentType() : "application/octet-stream";

        try {
            String extension = "";
            if (fileName.contains(".")) {
                extension = fileName.substring(fileName.lastIndexOf("."));
            }
            String datePath = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy/MM"));
            String newFilename = UUID.randomUUID().toString().replace("-", "") + extension;
            Path uploadPath = Paths.get(uploadDir, datePath).toAbsolutePath();
            Files.createDirectories(uploadPath);
            Files.copy(file.getInputStream(), uploadPath.resolve(newFilename), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            fileUrl = "/uploads/" + datePath + "/" + newFilename;
        } catch (IOException e) {
            throw new BusinessException(500, "文件上传失败: " + e.getMessage());
        }

        CourseVideo video = new CourseVideo();
        video.setClassId(classId);
        video.setUploaderId(uploaderId);
        video.setTitle(title);
        video.setDescription(description);
        video.setChapterTitle(chapterTitle);
        video.setFileUrl(fileUrl);
        video.setFileName(fileName);
        video.setFileSize(fileSize);
        video.setMimeType(mimeType);
        video.setDurationSeconds(durationSeconds);
        video.setSortOrder(sortOrder);
        return ApiResponse.success(videoRepository.save(video));
    }

    @GetMapping
    public ApiResponse<List<CourseVideo>> listVideos(
            @RequestParam(required = false) Long classId
    ) {
        if (classId != null) {
            return ApiResponse.success(videoRepository.findByClassIdAndDeletedFalseOrderBySortOrderAsc(classId));
        }
        List<CourseVideo> all = videoRepository.findAll();
        all.removeIf(v -> Boolean.TRUE.equals(v.getDeleted()));
        return ApiResponse.success(all);
    }

    @GetMapping("/{videoId}")
    public ApiResponse<CourseVideo> getVideo(@PathVariable Long videoId) {
        CourseVideo video = videoRepository.findById(videoId)
                .filter(v -> !Boolean.TRUE.equals(v.getDeleted()))
                .orElseThrow(() -> new BusinessException(404, "视频不存在"));
        return ApiResponse.success(video);
    }

    @PutMapping("/{videoId}")
    public ApiResponse<CourseVideo> updateVideo(
            @PathVariable Long videoId,
            @RequestBody Map<String, Object> body
    ) {
        CourseVideo video = videoRepository.findById(videoId)
                .filter(v -> !Boolean.TRUE.equals(v.getDeleted()))
                .orElseThrow(() -> new BusinessException(404, "视频不存在"));

        if (body.containsKey("title") && body.get("title") != null) {
            video.setTitle((String) body.get("title"));
        }
        if (body.containsKey("description")) {
            video.setDescription((String) body.get("description"));
        }
        if (body.containsKey("chapterTitle")) {
            video.setChapterTitle((String) body.get("chapterTitle"));
        }
        if (body.containsKey("durationSeconds") && body.get("durationSeconds") != null) {
            video.setDurationSeconds(((Number) body.get("durationSeconds")).intValue());
        }
        if (body.containsKey("sortOrder") && body.get("sortOrder") != null) {
            video.setSortOrder(((Number) body.get("sortOrder")).intValue());
        }
        return ApiResponse.success(videoRepository.save(video));
    }

    @DeleteMapping("/{videoId}")
    public ApiResponse<Void> deleteVideo(@PathVariable Long videoId) {
        CourseVideo video = videoRepository.findById(videoId)
                .filter(v -> !Boolean.TRUE.equals(v.getDeleted()))
                .orElseThrow(() -> new BusinessException(404, "视频不存在"));
        video.setDeleted(true);
        videoRepository.save(video);
        return ApiResponse.success();
    }

    @PostMapping("/{videoId}/logs")
    public ApiResponse<VideoLearningLog> createVideoLog(
            @PathVariable Long videoId,
            @RequestBody Map<String, Object> body
    ) {
        videoRepository.findById(videoId)
                .filter(v -> !Boolean.TRUE.equals(v.getDeleted()))
                .orElseThrow(() -> new BusinessException(404, "视频不存在"));

        VideoLearningLog log = new VideoLearningLog();
        log.setResourceId(videoId);
        log.setVideoId(videoId);
        log.setStudentId(((Number) body.get("studentId")).longValue());
        log.setPlayStartSecond(((Number) body.get("playStartSecond")).intValue());
        log.setPlayEndSecond(((Number) body.get("playEndSecond")).intValue());
        log.setWatchedSeconds(((Number) body.get("watchedSeconds")).intValue());
        log.setActionType((String) body.get("actionType"));
        log.setClientSessionId((String) body.get("clientSessionId"));
        log.setEventAt(LocalDateTime.now());
        return ApiResponse.success(videoLogRepository.save(log));
    }

    @GetMapping("/{videoId}/progress")
    public ApiResponse<Map<String, Object>> getVideoProgress(
            @PathVariable Long videoId,
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long studentId = parseUserId(authorization);
        List<VideoLearningLog> logs = videoLogRepository.findByVideoIdAndStudentId(videoId, studentId);
        int totalWatched = logs.stream().mapToInt(VideoLearningLog::getWatchedSeconds).sum();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("videoId", videoId);
        result.put("studentId", studentId);
        result.put("watchedSeconds", totalWatched);
        return ApiResponse.success(result);
    }

    private Long parseUserId(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer user-")) {
            throw new BusinessException(401, "未登录或登录已过期");
        }
        return Long.valueOf(authorization.substring("Bearer user-".length()));
    }
}
