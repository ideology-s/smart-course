package com.smartcourse.backend.kingbase.controller;

import com.smartcourse.backend.common.ApiResponse;
import com.smartcourse.backend.common.BusinessException;
import com.smartcourse.backend.dto.ApiRequests.CreateTaskRequest;
import com.smartcourse.backend.dto.ApiRequests.SubmitTaskRequest;
import com.smartcourse.backend.dto.ApiRequests.GradeSubmissionRequest;
import com.smartcourse.backend.dto.ApiRequests.UpdateTaskRequest;
import com.smartcourse.backend.kingbase.entity.KbLearningTask;
import com.smartcourse.backend.kingbase.entity.KbTaskSubmission;
import com.smartcourse.backend.kingbase.repository.KbLearningTaskRepository;
import com.smartcourse.backend.kingbase.repository.KbTaskSubmissionRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "金仓-学习任务管理")
@RestController
@RequestMapping("/api/kb")
public class KbTaskController {

    private final KbLearningTaskRepository taskRepository;
    private final KbTaskSubmissionRepository submissionRepository;

    public KbTaskController(KbLearningTaskRepository taskRepository,
                            KbTaskSubmissionRepository submissionRepository) {
        this.taskRepository = taskRepository;
        this.submissionRepository = submissionRepository;
    }

    @Operation(summary = "创建任务")
    @PostMapping("/tasks")
    public ApiResponse<KbLearningTask> createTask(@RequestBody CreateTaskRequest request) {
        KbLearningTask task = new KbLearningTask();
        task.setClassId(request.classId());
        task.setCreatorId(request.creatorId());
        task.setTaskTitle(request.taskTitle());
        task.setTaskType(request.taskType());
        task.setDescription(request.description());
        task.setStartAt(request.startAt());
        task.setDeadlineAt(request.deadlineAt());
        task.setSubmitMethod(request.submitMethod());
        task.setTotalScore(request.totalScore());
        task.setAllowLateSubmit(Boolean.TRUE.equals(request.allowLateSubmit()));
        task.setStatus(request.status());
        return ApiResponse.success(taskRepository.save(task));
    }

    @Operation(summary = "查询任务列表")
    @GetMapping("/tasks")
    public ApiResponse<List<KbLearningTask>> listTasks(
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) String taskType,
            @RequestParam(required = false) String status) {
        List<KbLearningTask> tasks;
        if (classId != null) {
            tasks = taskRepository.findByClassIdAndDeletedFalse(classId);
        } else {
            tasks = taskRepository.findAll().stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getDeleted()))
                    .toList();
        }
        if (taskType != null && !taskType.isBlank()) {
            tasks = tasks.stream()
                    .filter(t -> taskType.equals(t.getTaskType()))
                    .toList();
        }
        if (status != null && !status.isBlank()) {
            tasks = tasks.stream()
                    .filter(t -> status.equals(t.getStatus()))
                    .toList();
        }
        return ApiResponse.success(tasks);
    }

    @Operation(summary = "获取任务详情")
    @GetMapping("/tasks/{taskId}")
    public ApiResponse<KbLearningTask> getTask(@PathVariable Long taskId) {
        KbLearningTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        return ApiResponse.success(task);
    }

    @Operation(summary = "更新任务")
    @PutMapping("/tasks/{taskId}")
    public ApiResponse<KbLearningTask> updateTask(@PathVariable Long taskId,
                                                   @RequestBody UpdateTaskRequest request) {
        KbLearningTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        if (request.taskTitle() != null) task.setTaskTitle(request.taskTitle());
        if (request.taskType() != null) task.setTaskType(request.taskType());
        if (request.description() != null) task.setDescription(request.description());
        if (request.startAt() != null) task.setStartAt(request.startAt());
        if (request.deadlineAt() != null) task.setDeadlineAt(request.deadlineAt());
        if (request.submitMethod() != null) task.setSubmitMethod(request.submitMethod());
        if (request.totalScore() != null) task.setTotalScore(request.totalScore());
        if (request.allowLateSubmit() != null) task.setAllowLateSubmit(request.allowLateSubmit());
        if (request.status() != null) task.setStatus(request.status());
        return ApiResponse.success(taskRepository.save(task));
    }

    @Operation(summary = "删除任务（软删除）")
    @DeleteMapping("/tasks/{taskId}")
    public ApiResponse<Void> deleteTask(@PathVariable Long taskId) {
        KbLearningTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        task.setDeleted(true);
        taskRepository.save(task);
        return ApiResponse.success();
    }

    @Operation(summary = "提交任务")
    @PostMapping("/tasks/{taskId}/submissions")
    public ApiResponse<KbTaskSubmission> submitTask(@PathVariable Long taskId,
                                                     @RequestBody SubmitTaskRequest request) {
        KbLearningTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(4001, "任务不存在"));
        KbTaskSubmission submission = new KbTaskSubmission();
        submission.setTaskId(taskId);
        submission.setStudentId(request.studentId());
        submission.setSubmitText(request.submitText());
        submission.setSubmitFileUrl(request.submitFileUrl());
        submission.setSubmitFileName(request.submitFileName());
        submission.setSubmitAt(LocalDateTime.now());
        boolean isLate = task.getDeadlineAt() != null && LocalDateTime.now().isAfter(task.getDeadlineAt());
        submission.setStatus(isLate ? "LATE" : "SUBMITTED");
        return ApiResponse.success(submissionRepository.save(submission));
    }

    @Operation(summary = "查询任务的提交列表")
    @GetMapping("/tasks/{taskId}/submissions")
    public ApiResponse<List<KbTaskSubmission>> listSubmissions(@PathVariable Long taskId) {
        return ApiResponse.success(submissionRepository.findByTaskIdAndDeletedFalse(taskId));
    }

    @Operation(summary = "批改提交")
    @PutMapping("/submissions/{submissionId}/grade")
    public ApiResponse<KbTaskSubmission> gradeSubmission(@PathVariable Long submissionId,
                                                          @RequestBody GradeSubmissionRequest request) {
        KbTaskSubmission submission = submissionRepository.findById(submissionId)
                .orElseThrow(() -> new BusinessException(4003, "提交记录不存在"));
        submission.setScore(request.score());
        submission.setTeacherComment(request.teacherComment());
        submission.setGradedBy(request.gradedBy());
        submission.setGradedAt(LocalDateTime.now());
        submission.setStatus("GRADED");
        return ApiResponse.success(submissionRepository.save(submission));
    }
}
