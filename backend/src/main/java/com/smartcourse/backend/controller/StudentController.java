package com.smartcourse.backend.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.entity.ClassStudent;
import com.smartcourse.backend.entity.CourseResource;
import com.smartcourse.backend.entity.CourseVideo;
import com.smartcourse.backend.entity.ExamAttempt;
import com.smartcourse.backend.entity.GradeItem;
import com.smartcourse.backend.entity.LearningTask;
import com.smartcourse.backend.entity.QaMessage;
import com.smartcourse.backend.entity.QaQuestion;
import com.smartcourse.backend.entity.StudentProfile;
import com.smartcourse.backend.entity.TaskSubmission;
import com.smartcourse.backend.entity.TeachingClass;
import com.smartcourse.backend.entity.User;
import com.smartcourse.backend.entity.VideoLearningLog;
import com.smartcourse.backend.repository.ClassStudentRepository;
import com.smartcourse.backend.repository.CourseResourceRepository;
import com.smartcourse.backend.repository.CourseVideoRepository;
import com.smartcourse.backend.repository.ExamAttemptRepository;
import com.smartcourse.backend.repository.GradeItemRepository;
import com.smartcourse.backend.repository.LearningTaskRepository;
import com.smartcourse.backend.repository.QaMessageRepository;
import com.smartcourse.backend.repository.QaQuestionRepository;
import com.smartcourse.backend.repository.StudentProfileRepository;
import com.smartcourse.backend.repository.TaskSubmissionRepository;
import com.smartcourse.backend.repository.TeachingClassRepository;
import com.smartcourse.backend.repository.UserRepository;
import com.smartcourse.backend.repository.VideoLearningLogRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/student")
public class StudentController {

    private final ClassStudentRepository classStudentRepository;
    private final TeachingClassRepository teachingClassRepository;
    private final CourseResourceRepository courseResourceRepository;
    private final CourseVideoRepository courseVideoRepository;
    private final LearningTaskRepository learningTaskRepository;
    private final TaskSubmissionRepository taskSubmissionRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final GradeItemRepository gradeItemRepository;
    private final VideoLearningLogRepository videoLearningLogRepository;
    private final QaQuestionRepository qaQuestionRepository;
    private final QaMessageRepository qaMessageRepository;
    private final UserRepository userRepository;
    private final StudentProfileRepository studentProfileRepository;

    public StudentController(
            ClassStudentRepository classStudentRepository,
            TeachingClassRepository teachingClassRepository,
            CourseResourceRepository courseResourceRepository,
            CourseVideoRepository courseVideoRepository,
            LearningTaskRepository learningTaskRepository,
            TaskSubmissionRepository taskSubmissionRepository,
            ExamAttemptRepository examAttemptRepository,
            GradeItemRepository gradeItemRepository,
            VideoLearningLogRepository videoLearningLogRepository,
            QaQuestionRepository qaQuestionRepository,
            QaMessageRepository qaMessageRepository,
            UserRepository userRepository,
            StudentProfileRepository studentProfileRepository
    ) {
        this.classStudentRepository = classStudentRepository;
        this.teachingClassRepository = teachingClassRepository;
        this.courseResourceRepository = courseResourceRepository;
        this.courseVideoRepository = courseVideoRepository;
        this.learningTaskRepository = learningTaskRepository;
        this.taskSubmissionRepository = taskSubmissionRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.gradeItemRepository = gradeItemRepository;
        this.videoLearningLogRepository = videoLearningLogRepository;
        this.qaQuestionRepository = qaQuestionRepository;
        this.qaMessageRepository = qaMessageRepository;
        this.userRepository = userRepository;
        this.studentProfileRepository = studentProfileRepository;
    }

    @GetMapping("/continue-learning")
    public ApiResponse<Map<String, Object>> getContinueLearning(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long studentId = parseUserId(authorization);
        List<TeachingClass> classes = getStudentClasses(studentId);
        if (classes.isEmpty()) {
            return ApiResponse.success(Map.of());
        }

        List<VideoLearningLog> logs = videoLearningLogRepository.findByStudentId(studentId);
        Map<Long, TeachingClass> classMap = classes.stream()
                .collect(Collectors.toMap(TeachingClass::getId, tc -> tc, (a, b) -> a));

        CourseVideo targetVideo = null;
        TeachingClass targetClass = null;
        if (!logs.isEmpty()) {
            Optional<VideoLearningLog> latestLog = logs.stream()
                    .filter(log -> log.getVideoId() != null)
                    .max(Comparator.comparing(
                            VideoLearningLog::getEventAt,
                            Comparator.nullsFirst(Comparator.naturalOrder())
                    ));
            if (latestLog.isPresent()) {
                for (TeachingClass tc : classes) {
                    List<CourseVideo> videos = courseVideoRepository.findByClassIdAndDeletedFalseOrderBySortOrderAsc(tc.getId());
                    Optional<CourseVideo> matched = videos.stream()
                            .filter(video -> latestLog.get().getVideoId().equals(video.getId()))
                            .findFirst();
                    if (matched.isPresent()) {
                        targetClass = tc;
                        targetVideo = nextVideoForContinue(videos, matched.get(), studentId);
                        break;
                    }
                }
            }
        }

        if (targetVideo == null) {
            for (TeachingClass tc : classes) {
                List<CourseVideo> videos = courseVideoRepository.findByClassIdAndDeletedFalseOrderBySortOrderAsc(tc.getId());
                if (!videos.isEmpty()) {
                    targetClass = tc;
                    targetVideo = videos.get(0);
                    break;
                }
            }
        }

        if (targetVideo == null || targetClass == null || !classMap.containsKey(targetClass.getId())) {
            return ApiResponse.success(Map.of());
        }

        List<CourseVideo> courseVideos = courseVideoRepository.findByClassIdAndDeletedFalseOrderBySortOrderAsc(targetClass.getId());
        int totalDuration = courseVideos.stream()
                .map(CourseVideo::getDurationSeconds)
                .filter(duration -> duration != null && duration > 0)
                .mapToInt(Integer::intValue)
                .sum();
        int watchedDuration = 0;
        for (CourseVideo video : courseVideos) {
            int videoDuration = video.getDurationSeconds() == null ? 0 : video.getDurationSeconds();
            int watchedSeconds = videoLearningLogRepository.findByVideoIdAndStudentId(video.getId(), studentId).stream()
                    .map(VideoLearningLog::getWatchedSeconds)
                    .filter(seconds -> seconds != null && seconds > 0)
                    .mapToInt(Integer::intValue)
                    .sum();
            watchedDuration += videoDuration > 0 ? Math.min(watchedSeconds, videoDuration) : watchedSeconds;
        }
        int progress = totalDuration > 0 ? Math.min(100, Math.round(watchedDuration * 100.0f / totalDuration)) : 0;

        Map<String, Object> courseInfo = parseJsonSafe(targetClass.getCourseInfoJson());
        String courseName = String.valueOf(courseInfo.getOrDefault("courseName", targetClass.getClassName()));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("classId", targetClass.getId());
        result.put("videoId", targetVideo.getId());
        result.put("courseName", courseName);
        result.put("chapterTitle", targetVideo.getChapterTitle());
        result.put("lastLearn", targetVideo.getTitle());
        result.put("progress", progress);
        result.put("link", "/student/courses/" + targetClass.getId() + "/lessons/" + targetVideo.getId());
        return ApiResponse.success(result);
    }

    @GetMapping("/courses")
    public ApiResponse<List<Map<String, Object>>> getMyCourses(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long studentId = parseUserId(authorization);
        List<TeachingClass> classes = getStudentClasses(studentId);
        List<Map<String, Object>> result = new ArrayList<>();

        for (TeachingClass tc : classes) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", tc.getId());
            item.put("className", tc.getClassName());
            item.put("semester", tc.getSemester());
            Map<String, Object> parsedCourseInfo = parseJsonSafe(tc.getCourseInfoJson());
            Set<Long> publishedCatalogNodeIds = publishedCatalogNodeIds(parsedCourseInfo);
            item.put("courseInfo", withPublishedCatalogNodes(parsedCourseInfo));
            item.put("status", tc.getStatus());

            List<CourseResource> resources = courseResourceRepository.findByClassIdAndDeletedFalse(tc.getId()).stream()
                    .filter(resource -> isVisibleCatalogItem(resource.getCatalogNodeId(), publishedCatalogNodeIds))
                    .collect(Collectors.toList());
            item.put("resourceCount", resources.size());

            List<CourseVideo> videos = courseVideoRepository.findByClassIdAndDeletedFalseOrderBySortOrderAsc(tc.getId()).stream()
                    .filter(video -> isVisibleChapterTitle(video.getChapterTitle(), parsedCourseInfo))
                    .collect(Collectors.toList());
            item.put("videoCount", videos.size());

            List<LearningTask> tasks = learningTaskRepository.findByClassIdAndDeletedFalse(tc.getId()).stream()
                    .filter(task -> !"DRAFT".equals(task.getStatus()))
                    .filter(task -> isVisibleCatalogItem(task.getCatalogNodeId(), publishedCatalogNodeIds))
                    .collect(Collectors.toList());
            item.put("taskCount", tasks.size());

            List<TaskSubmission> submissions = new ArrayList<>();
            for (LearningTask task : tasks) {
                taskSubmissionRepository.findByTaskIdAndStudentId(task.getId(), studentId)
                        .filter(s -> !Boolean.TRUE.equals(s.getDeleted()))
                        .ifPresent(submissions::add);
            }
            long completedTasks = submissions.stream()
                    .filter(s -> "GRADED".equals(s.getStatus()) || "SUBMITTED".equals(s.getStatus()))
                    .count();
            item.put("completedTasks", completedTasks);

            result.add(item);
        }

        return ApiResponse.success(result);
    }

    private CourseVideo nextVideoForContinue(List<CourseVideo> videos, CourseVideo latestVideo, Long studentId) {
        int latestDuration = latestVideo.getDurationSeconds() == null ? 0 : latestVideo.getDurationSeconds();
        int watchedSeconds = videoLearningLogRepository.findByVideoIdAndStudentId(latestVideo.getId(), studentId).stream()
                .map(VideoLearningLog::getWatchedSeconds)
                .filter(seconds -> seconds != null && seconds > 0)
                .mapToInt(Integer::intValue)
                .sum();
        if (latestDuration <= 0 || watchedSeconds < latestDuration) {
            return latestVideo;
        }

        int index = videos.indexOf(latestVideo);
        if (index >= 0 && index + 1 < videos.size()) {
            return videos.get(index + 1);
        }
        return latestVideo;
    }


    @GetMapping("/tasks")
    public ApiResponse<List<Map<String, Object>>> getMyTasks(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long studentId = parseUserId(authorization);
        List<TeachingClass> classes = getStudentClasses(studentId);
        List<Long> classIds = classes.stream().map(TeachingClass::getId).collect(Collectors.toList());
        Map<Long, TeachingClass> classMap = classes.stream()
                .collect(Collectors.toMap(TeachingClass::getId, tc -> tc, (a, b) -> a));
        Map<Long, Set<Long>> publishedNodeIdsByClass = classes.stream()
                .collect(Collectors.toMap(
                        TeachingClass::getId,
                        tc -> publishedCatalogNodeIds(parseJsonSafe(tc.getCourseInfoJson())),
                        (a, b) -> a
                ));
        List<LearningTask> tasks = classIds.isEmpty()
                ? List.of()
                : learningTaskRepository.findByClassIdInAndDeletedFalse(classIds).stream()
                        .filter(task -> !"DRAFT".equals(task.getStatus()))
                        .filter(task -> isVisibleCatalogItem(
                                task.getCatalogNodeId(),
                                publishedNodeIdsByClass.getOrDefault(task.getClassId(), Set.of())
                        ))
                        .collect(Collectors.toList());
        Map<Long, TaskSubmission> submissionMap = taskSubmissionRepository.findByStudentIdAndDeletedFalse(studentId).stream()
                .collect(Collectors.toMap(TaskSubmission::getTaskId, s -> s, (a, b) -> a));
        Map<Long, ExamAttempt> attemptMap = examAttemptRepository.findByStudentId(studentId).stream()
                .filter(attempt -> attempt.getTaskId() != null)
                .collect(Collectors.toMap(ExamAttempt::getTaskId, a -> a, (a, b) -> a));
        Map<Long, GradeItem> publishedGradeMap = gradeItemRepository.findByStudentId(studentId).stream()
                .filter(grade -> grade.getTaskId() != null)
                .collect(Collectors.toMap(GradeItem::getTaskId, grade -> grade, (a, b) -> a));

        List<Map<String, Object>> result = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (LearningTask task : tasks) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", task.getId());
            item.put("classId", task.getClassId());
            item.put("catalogNodeId", task.getCatalogNodeId());
            item.put("paperId", task.getPaperId());
            item.put("creatorId", task.getCreatorId());
            item.put("taskTitle", task.getTaskTitle());
            item.put("taskType", task.getTaskType());
            item.put("description", cleanTaskDescription(task.getDescription()));
            item.put("startAt", task.getStartAt());
            item.put("deadlineAt", task.getDeadlineAt());
            item.put("submitMethod", task.getSubmitMethod());
            item.put("totalScore", task.getTotalScore());
            item.put("scoreComponent", task.getScoreComponent());
            item.put("allowLateSubmit", task.getAllowLateSubmit());
            item.put("status", task.getStatus());
            TeachingClass cls = classMap.get(task.getClassId());
            Map<String, Object> courseInfo = cls == null ? Map.of() : parseJsonSafe(cls.getCourseInfoJson());
            item.put("className", cls == null ? "" : cls.getClassName());
            item.put("courseInfo", courseInfo);
            item.put("chapterTitle", catalogNodeTitle(courseInfo, task.getCatalogNodeId()));

            String studentStatus = "TODO";
            TaskSubmission submission = submissionMap.get(task.getId());
            ExamAttempt attempt = attemptMap.get(task.getId());
            if (submission != null) {
                if ("GRADED".equals(submission.getStatus())) {
                    studentStatus = "GRADED";
                    item.put("score", submission.getScore());
                } else if ("SUBMITTED".equals(submission.getStatus()) || "LATE".equals(submission.getStatus())) {
                    studentStatus = "SUBMITTED";
                }
                item.put("submittedAt", submission.getSubmitAt());
            }
            if (attempt != null) {
                studentStatus = "SUBMITTED";
                item.put("objectiveScore", attempt.getObjectiveScore());
                item.put("subjectiveScore", attempt.getSubjectiveScore());
                item.put("submittedAt", attempt.getSubmittedAt());
            }
            GradeItem publishedGrade = publishedGradeMap.get(task.getId());
            if (publishedGrade != null && "GRADED".equals(task.getStatus())) {
                studentStatus = "GRADED";
                item.put("score", publishedGrade.getScore());
            }
            if ("TODO".equals(studentStatus) && task.getDeadlineAt() != null && task.getDeadlineAt().isBefore(now)) {
                studentStatus = "OVERDUE";
            }
            item.put("studentStatus", studentStatus);
            result.add(item);
        }
        result.sort((a, b) -> String.valueOf(b.get("deadlineAt")).compareTo(String.valueOf(a.get("deadlineAt"))));
        return ApiResponse.success(result);
    }

    @GetMapping("/courses/{classId}/outline")
    public ApiResponse<Map<String, Object>> getCourseOutline(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long classId
    ) {
        Long studentId = parseUserId(authorization);

        TeachingClass tc = teachingClassRepository.findById(classId)
                .filter(t -> !Boolean.TRUE.equals(t.getDeleted()))
                .orElseThrow(() -> new BusinessException(404, "班级不存在"));

        List<CourseVideo> videos = courseVideoRepository.findByClassIdAndDeletedFalseOrderBySortOrderAsc(classId);
        List<CourseResource> resources = courseResourceRepository.findByClassIdAndDeletedFalse(classId);
        List<LearningTask> tasks = learningTaskRepository.findByClassIdAndDeletedFalse(classId);
        Map<String, Object> parsedCourseInfo = parseJsonSafe(tc.getCourseInfoJson());
        Set<Long> publishedCatalogNodeIds = publishedCatalogNodeIds(parsedCourseInfo);
        Map<String, Object> visibleCourseInfo = withPublishedCatalogNodes(parsedCourseInfo);

        List<Map<String, Object>> videoList = new ArrayList<>();
        for (CourseVideo v : videos) {
            if (!isVisibleChapterTitle(v.getChapterTitle(), parsedCourseInfo)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", v.getId());
            item.put("title", v.getTitle());
            item.put("description", v.getDescription());
            item.put("chapterTitle", v.getChapterTitle());
            item.put("fileUrl", v.getFileUrl());
            item.put("fileName", v.getFileName());
            item.put("fileSize", v.getFileSize());
            item.put("durationSeconds", v.getDurationSeconds());
            item.put("sortOrder", v.getSortOrder());

            String status = "todo";
            if (v.getDurationSeconds() != null && v.getDurationSeconds() > 0) {
                List<VideoLearningLog> logs = videoLearningLogRepository.findByVideoIdAndStudentId(v.getId(), studentId);
                int totalWatched = logs.stream().mapToInt(VideoLearningLog::getWatchedSeconds).sum();
                if (totalWatched >= v.getDurationSeconds()) {
                    status = "completed";
                } else if (totalWatched > 0) {
                    status = "in-progress";
                }
            }
            item.put("status", status);
            videoList.add(item);
        }

        List<Map<String, Object>> resourceList = new ArrayList<>();
        for (CourseResource r : resources) {
            if (!isVisibleCatalogItem(r.getCatalogNodeId(), publishedCatalogNodeIds)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.getId());
            item.put("title", r.getResourceTitle());
            item.put("type", r.getResourceType());
            item.put("fileName", r.getFileName());
            item.put("fileSize", r.getFileSize());
            item.put("fileUrl", r.getFileUrl());
            item.put("downloadEnabled", r.getDownloadEnabled());
            item.put("durationSeconds", r.getDurationSeconds());
            item.put("sortOrder", r.getSortOrder());
            item.put("catalogNodeId", r.getCatalogNodeId());
            item.put("chapterTitle", catalogNodeTitle(parsedCourseInfo, r.getCatalogNodeId()));
            resourceList.add(item);
        }

        List<Map<String, Object>> taskList = new ArrayList<>();
        for (LearningTask t : tasks) {
            if ("DRAFT".equals(t.getStatus()) || !isVisibleCatalogItem(t.getCatalogNodeId(), publishedCatalogNodeIds)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", t.getId());
            item.put("title", t.getTaskTitle());
            item.put("taskType", t.getTaskType());
            item.put("deadlineAt", t.getDeadlineAt());
            item.put("totalScore", t.getTotalScore());
            item.put("catalogNodeId", t.getCatalogNodeId());
            item.put("chapterTitle", catalogNodeTitle(parsedCourseInfo, t.getCatalogNodeId()));

            String status = "todo";
            TaskSubmission sub = taskSubmissionRepository.findByTaskIdAndStudentId(t.getId(), studentId)
                    .filter(s -> !Boolean.TRUE.equals(s.getDeleted()))
                    .orElse(null);
            if (sub != null) {
                if ("GRADED".equals(sub.getStatus())) {
                    status = "completed";
                    item.put("score", sub.getScore());
                } else if ("SUBMITTED".equals(sub.getStatus())) {
                    status = "in-progress";
                }
            }
            if (t.getDeadlineAt() != null && t.getDeadlineAt().isBefore(LocalDateTime.now()) && "todo".equals(status)) {
                status = "overdue";
            }
            item.put("status", status);
            taskList.add(item);
        }

        Map<String, Object> courseInfo = new LinkedHashMap<>();
        courseInfo.put("id", tc.getId());
        courseInfo.put("className", tc.getClassName());
        courseInfo.put("semester", tc.getSemester());
        courseInfo.put("courseInfo", visibleCourseInfo);
        courseInfo.put("status", tc.getStatus());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("course", courseInfo);
        result.put("videos", videoList);
        result.put("resources", resourceList);
        result.put("tasks", taskList);
        return ApiResponse.success(result);
    }

    private List<Map<String, Object>> catalogNodeMaps(Map<String, Object> courseInfo) {
        if (courseInfo == null) {
            return List.of();
        }
        Object nodes = courseInfo.get("catalogNodes");
        if (!(nodes instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object node : list) {
            if (!(node instanceof Map<?, ?> map)) {
                continue;
            }
            Map<String, Object> typed = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                typed.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            result.add(typed);
        }
        return result;
    }

    private boolean isPublishedCatalogNode(Map<String, Object> node) {
        Object published = node.get("published");
        return Boolean.TRUE.equals(published) || "true".equalsIgnoreCase(String.valueOf(published));
    }

    private Long objectToLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null || String.valueOf(value).isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Set<Long> publishedCatalogNodeIds(Map<String, Object> courseInfo) {
        Set<Long> ids = new HashSet<>();
        for (Map<String, Object> node : catalogNodeMaps(courseInfo)) {
            if (!isPublishedCatalogNode(node)) {
                continue;
            }
            Long id = objectToLong(node.get("id"));
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private Map<String, Object> withPublishedCatalogNodes(Map<String, Object> courseInfo) {
        Map<String, Object> visible = new LinkedHashMap<>(courseInfo == null ? Map.of() : courseInfo);
        List<Map<String, Object>> visibleNodes = catalogNodeMaps(courseInfo).stream()
                .filter(this::isPublishedCatalogNode)
                .collect(Collectors.toList());
        visible.put("catalogNodes", visibleNodes);
        return visible;
    }

    private boolean isVisibleCatalogItem(Long catalogNodeId, Set<Long> publishedCatalogNodeIds) {
        return catalogNodeId == null || publishedCatalogNodeIds.contains(catalogNodeId);
    }
    private boolean isVisibleChapterTitle(String chapterTitle, Map<String, Object> courseInfo) {
        if (chapterTitle == null || chapterTitle.isBlank()) {
            return true;
        }
        for (Map<String, Object> node : catalogNodeMaps(courseInfo)) {
            Object title = node.get("title");
            if (title != null && chapterTitle.trim().equals(String.valueOf(title).trim())) {
                return isPublishedCatalogNode(node);
            }
        }
        return true;
    }
    private String cleanTaskDescription(String description) {
        if (description == null || description.isBlank()) {
            return "";
        }
        return description.replaceAll("(?s)<!--TASK_META:.*?-->", "").trim();
    }

    private String catalogNodeTitle(Map<String, Object> courseInfo, Long catalogNodeId) {
        if (catalogNodeId == null || courseInfo == null) {
            return "整门课程";
        }
        Object nodes = courseInfo.get("catalogNodes");
        if (!(nodes instanceof List<?> list)) {
            return "整门课程";
        }
        for (Object node : list) {
            if (!(node instanceof Map<?, ?> map)) {
                continue;
            }
            Object id = map.get("id");
            if (id != null && catalogNodeId.toString().equals(String.valueOf(id))) {
                Object title = map.get("title");
                return title == null || String.valueOf(title).isBlank() ? "整门课程" : String.valueOf(title);
            }
        }
        return "整门课程";
    }

    @GetMapping("/courses/{classId}/resources/{resourceId}")
    public ApiResponse<Map<String, Object>> getResourceDetail(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable Long classId,
            @PathVariable Long resourceId
    ) {
        Long studentId = parseUserId(authorization);

        CourseResource resource = courseResourceRepository.findById(resourceId)
                .filter(r -> !Boolean.TRUE.equals(r.getDeleted()) && classId.equals(r.getClassId()))
                .orElseThrow(() -> new BusinessException(404, "资源不存在"));

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", resource.getId());
        item.put("title", resource.getResourceTitle());
        item.put("type", resource.getResourceType());
        item.put("fileUrl", resource.getFileUrl());
        item.put("fileName", resource.getFileName());
        item.put("fileSize", resource.getFileSize());
        item.put("mimeType", resource.getMimeType());
        item.put("downloadEnabled", resource.getDownloadEnabled());
        item.put("durationSeconds", resource.getDurationSeconds());
        int watchedSeconds = videoLearningLogRepository.findByVideoIdAndStudentId(resourceLogVideoId(resource.getId()), studentId).stream()
                .map(VideoLearningLog::getWatchedSeconds)
                .filter(seconds -> seconds != null && seconds > 0)
                .mapToInt(Integer::intValue)
                .sum();
        item.put("watchedSeconds", watchedSeconds);

        return ApiResponse.success(item);
    }

    private Long resourceLogVideoId(Long resourceId) {
        return -Math.abs(resourceId);
    }

    @GetMapping("/weekly-overview")
    public ApiResponse<Map<String, Object>> getWeeklyOverview(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long studentId = parseUserId(authorization);
        List<VideoLearningLog> logs = videoLearningLogRepository.findByStudentId(studentId);

        LocalDate today = LocalDate.now();
        LocalDate weekStart = today.with(DayOfWeek.MONDAY);
        int weeklyWatchedSeconds = logs.stream()
                .filter(log -> log.getEventAt() != null && !log.getEventAt().toLocalDate().isBefore(weekStart))
                .map(VideoLearningLog::getWatchedSeconds)
                .filter(seconds -> seconds != null && seconds > 0)
                .mapToInt(Integer::intValue)
                .sum();

        Set<LocalDate> activeDates = logs.stream()
                .filter(log -> log.getEventAt() != null)
                .filter(log -> log.getWatchedSeconds() != null && log.getWatchedSeconds() > 0)
                .map(log -> log.getEventAt().toLocalDate())
                .collect(Collectors.toCollection(HashSet::new));

        int continuousStudyDays = 0;
        LocalDate cursor = today;
        while (activeDates.contains(cursor)) {
            continuousStudyDays++;
            cursor = cursor.minusDays(1);
        }

        long studyDaysThisWeek = activeDates.stream()
                .filter(date -> !date.isBefore(weekStart) && !date.isAfter(today))
                .count();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("weeklyStudyHours", Math.round((weeklyWatchedSeconds / 3600.0) * 10) / 10.0);
        result.put("continuousStudyDays", continuousStudyDays);
        result.put("studyDaysThisWeek", studyDaysThisWeek);
        result.put("generatedAt", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        return ApiResponse.success(result);
    }

    @GetMapping("/report")
    public ApiResponse<Map<String, Object>> getReport(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long studentId = parseUserId(authorization);
        List<TeachingClass> classes = getStudentClasses(studentId);
        List<Long> classIds = classes.stream().map(TeachingClass::getId).collect(Collectors.toList());

        List<LearningTask> allTasks = classIds.isEmpty()
                ? List.of()
                : learningTaskRepository.findByClassIdInAndDeletedFalse(classIds);

        List<TaskSubmission> submissions = taskSubmissionRepository.findByStudentIdAndDeletedFalse(studentId);
        Map<Long, TaskSubmission> submissionMap = submissions.stream()
                .collect(Collectors.toMap(TaskSubmission::getTaskId, s -> s, (a, b) -> a));
        Map<Long, ExamAttempt> examAttemptMap = examAttemptRepository.findByStudentId(studentId).stream()
                .collect(Collectors.toMap(ExamAttempt::getTaskId, a -> a, (a, b) -> a));

        int totalTasks = allTasks.size();
        int completedTasks = 0;
        for (LearningTask task : allTasks) {
            TaskSubmission sub = submissionMap.get(task.getId());
            ExamAttempt examAttempt = examAttemptMap.get(task.getId());
            boolean taskSubmitted = sub != null
                    && ("SUBMITTED".equals(sub.getStatus())
                            || "GRADED".equals(sub.getStatus())
                            || "LATE".equals(sub.getStatus()));
            boolean examSubmitted = examAttempt != null && examAttempt.getSubmittedAt() != null;
            if (taskSubmitted || examSubmitted) {
                completedTasks++;
            }
        }

        List<GradeItem> grades = gradeItemRepository.findByStudentId(studentId);
        BigDecimal avgScore = BigDecimal.ZERO;
        if (!grades.isEmpty()) {
            BigDecimal totalWeighted = BigDecimal.ZERO;
            BigDecimal totalWeight = BigDecimal.ZERO;
            for (GradeItem g : grades) {
                if (g.getScore() != null && g.getTotalScore() != null && g.getTotalScore().compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal ratio = g.getScore().divide(g.getTotalScore(), 4, RoundingMode.HALF_UP);
                    totalWeighted = totalWeighted.add(ratio.multiply(g.getWeight()));
                    totalWeight = totalWeight.add(g.getWeight());
                }
            }
            if (totalWeight.compareTo(BigDecimal.ZERO) > 0) {
                avgScore = totalWeighted.divide(totalWeight, 4, RoundingMode.HALF_UP)
                        .multiply(BigDecimal.valueOf(100))
                        .setScale(1, RoundingMode.HALF_UP);
            }
        }

        List<VideoLearningLog> allLogs = videoLearningLogRepository.findByStudentId(studentId);
        int totalWatchedSeconds = allLogs.stream().mapToInt(VideoLearningLog::getWatchedSeconds).sum();
        double studyHours = totalWatchedSeconds / 3600.0;

        long gradedCount = submissions.stream()
                .filter(s -> "GRADED".equals(s.getStatus()) && s.getScore() != null)
                .count();
        gradedCount += examAttemptMap.values().stream()
                .filter(attempt -> attempt.getTotalScore() != null)
                .count();

        double completionRate = totalTasks > 0 ? (completedTasks * 100.0 / totalTasks) : 0;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalTasks", totalTasks);
        result.put("completedTasks", completedTasks);
        result.put("completionRate", Math.round(completionRate));
        result.put("averageScore", avgScore);
        result.put("studyHours", Math.round(studyHours * 10) / 10.0);
        result.put("totalResources", allLogs.size());
        result.put("gradedCount", gradedCount);
        result.put("classCount", classes.size());
        result.put("generatedAt", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));

        return ApiResponse.success(result);
    }

    @GetMapping("/reminders")
    public ApiResponse<List<Map<String, Object>>> getReminders(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long studentId = parseUserId(authorization);
        List<TeachingClass> classes = getStudentClasses(studentId);
        List<Long> classIds = classes.stream().map(TeachingClass::getId).collect(Collectors.toList());

        List<Map<String, Object>> reminders = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime weekAgo = now.minusDays(7);
        LocalDateTime twoDaysLater = now.plusDays(2);

        // 1. 近 7 天批改的成绩
        List<GradeItem> grades = gradeItemRepository.findByStudentId(studentId);
        for (GradeItem g : grades) {
            if (g.getGradedAt() != null && g.getGradedAt().isAfter(weekAgo)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("type", "GRADE");
                item.put("title", "成绩已发布");
                TeachingClass cls = classes.stream().filter(c -> c.getId().equals(g.getClassId())).findFirst().orElse(null);
                String clsName = cls != null ? cls.getClassName() : "";
                item.put("description", clsName + " 测验成绩");
                item.put("time", g.getGradedAt().toString());
                item.put("link", "/student/grades");
                reminders.add(item);
            }
        }

        // 2. 未来 2 天内截止且未提交 / 未关闭的任务
        if (!classIds.isEmpty()) {
            List<LearningTask> tasks = learningTaskRepository.findByClassIdInAndDeletedFalse(classIds);
            Map<Long, TaskSubmission> submissionMap = taskSubmissionRepository.findByStudentIdAndDeletedFalse(studentId)
                    .stream()
                    .collect(Collectors.toMap(
                            TaskSubmission::getTaskId,
                            s -> s,
                            (a, b) -> {
                                LocalDateTime at = a.getSubmitAt();
                                LocalDateTime bt = b.getSubmitAt();
                                if (at == null) return b;
                                if (bt == null) return a;
                                return bt.isAfter(at) ? b : a;
                            }));
            Map<Long, ExamAttempt> examAttemptMap = examAttemptRepository.findByStudentId(studentId).stream()
                    .collect(Collectors.toMap(
                            ExamAttempt::getTaskId,
                            a -> a,
                            (a, b) -> {
                                LocalDateTime at = a.getSubmittedAt();
                                LocalDateTime bt = b.getSubmittedAt();
                                if (at == null) return b;
                                if (bt == null) return a;
                                return bt.isAfter(at) ? b : a;
                            }));

            for (LearningTask t : tasks) {
                if (!"CLOSED".equals(t.getStatus())
                        && t.getDeadlineAt() != null
                        && t.getDeadlineAt().isAfter(now)
                        && t.getDeadlineAt().isBefore(twoDaysLater)) {
                    TaskSubmission sub = submissionMap.get(t.getId());
                    String subStatus = sub == null ? null : sub.getStatus();
                    ExamAttempt attempt = examAttemptMap.get(t.getId());
                    boolean alreadySubmitted = (sub != null && (
                            "SUBMITTED".equals(subStatus)
                                    || "GRADED".equals(subStatus)
                                    || "LATE".equals(subStatus)
                                    || sub.getSubmitAt() != null))
                            || (attempt != null && attempt.getSubmittedAt() != null);
                    if (!alreadySubmitted) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("type", "TASK_DUE");
                        item.put("title", "作业待提交");
                        item.put("description", t.getTaskTitle());
                        item.put("time", t.getDeadlineAt().toString());
                        item.put("link", "/student/tasks/" + t.getId());
                        reminders.add(item);
                    }
                }
            }
        }

        // 3. 近 7 天上传的资源
        if (!classIds.isEmpty()) {
            for (Long classId : classIds) {
                List<CourseResource> resources = courseResourceRepository.findByClassIdAndDeletedFalse(classId);
                for (CourseResource r : resources) {
                    if (r.getCreatedAt() != null && r.getCreatedAt().isAfter(weekAgo)) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("type", "RESOURCE");
                        item.put("title", "资源已更新");
                        item.put("description", r.getResourceTitle());
                        item.put("time", r.getCreatedAt().toString());
                        item.put("link", "/student/resources");
                        reminders.add(item);
                    }
                }
            }
        }

        // 4. 近 7 天教师回复
        List<QaQuestion> questions = qaQuestionRepository.findByStudentIdAndDeletedFalse(studentId);
        if (!questions.isEmpty()) {
            List<Long> questionIds = questions.stream().map(QaQuestion::getId).collect(Collectors.toList());
            List<QaMessage> teacherMessages = qaMessageRepository.findByQuestionIdInAndSenderTypeAndDeletedFalse(questionIds, "TEACHER");
            for (QaMessage m : teacherMessages) {
                if (m.getCreatedAt() != null && m.getCreatedAt().isAfter(weekAgo)) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("type", "QA_REPLY");
                    item.put("title", "问题已回复");
                    String desc = m.getContent();
                    item.put("description", desc.length() > 30 ? desc.substring(0, 30) + "..." : desc);
                    item.put("time", m.getCreatedAt().toString());
                    item.put("link", "/student/qa");
                    reminders.add(item);
                }
            }
        }

        // 按时间倒序排列
        reminders.sort((a, b) -> {
            String ta = (String) a.get("time");
            String tb = (String) b.get("time");
            return tb.compareTo(ta);
        });

        // 最多返回 8 条
        if (reminders.size() > 8) {
            reminders = reminders.subList(0, 8);
        }

        return ApiResponse.success(reminders);
    }

    @GetMapping("/contacts")
    public ApiResponse<List<Map<String, Object>>> getContacts(
            @RequestHeader(value = "Authorization", required = false) String authorization
    ) {
        Long studentId = parseUserId(authorization);
        List<TeachingClass> classes = getStudentClasses(studentId);
        Set<Long> seenUserIds = new HashSet<>();
        List<Map<String, Object>> contacts = new ArrayList<>();

        // 获取每个班级的教师
        for (TeachingClass tc : classes) {
            Long teacherId = tc.getTeacherId();
            if (teacherId == null || seenUserIds.contains(teacherId)) continue;
            seenUserIds.add(teacherId);

            User teacher = userRepository.findByIdAndDeletedFalse(teacherId).orElse(null);
            if (teacher == null) continue;

            Map<String, Object> contact = new LinkedHashMap<>();
            contact.put("id", teacher.getId());
            contact.put("name", teacher.getRealName());
            contact.put("userType", "TEACHER");
            contact.put("className", tc.getClassName());
            contacts.add(contact);
        }

        // 获取同班同学
        for (TeachingClass tc : classes) {
            List<ClassStudent> classmates = classStudentRepository.findByClassIdAndDeletedFalse(tc.getId());
            for (ClassStudent cs : classmates) {
                if (cs.getStudentId().equals(studentId)) continue;
                if (seenUserIds.contains(cs.getStudentId())) continue;
                seenUserIds.add(cs.getStudentId());

                User classmate = userRepository.findByIdAndDeletedFalse(cs.getStudentId()).orElse(null);
                if (classmate == null || !"STUDENT".equals(classmate.getUserType())) continue;

                Map<String, Object> contact = new LinkedHashMap<>();
                contact.put("id", classmate.getId());
                contact.put("name", classmate.getRealName());
                contact.put("userType", "STUDENT");
                contact.put("className", tc.getClassName());
                contacts.add(contact);
            }
        }

        return ApiResponse.success(contacts);
    }

    private Long parseUserId(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer user-")) {
            throw new BusinessException(401, "未登录或登录已过期");
        }
        return Long.valueOf(authorization.substring("Bearer user-".length()));
    }

    private List<TeachingClass> getStudentClasses(Long studentId) {
        List<ClassStudent> relations = classStudentRepository.findByStudentIdAndDeletedFalse(studentId);
        List<TeachingClass> classes = new ArrayList<>();
        for (ClassStudent cs : relations) {
            if (!Boolean.TRUE.equals(cs.getDeleted())) {
                teachingClassRepository.findById(cs.getClassId())
                        .filter(tc -> !Boolean.TRUE.equals(tc.getDeleted()))
                        .ifPresent(classes::add);
            }
        }
        return classes;
    }

    private Map<String, Object> parseJsonSafe(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            return mapper.readValue(json, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }
}
