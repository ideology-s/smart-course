package com.smartcourse.backend.repository;

import com.smartcourse.backend.entity.LearningTask;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LearningTaskRepository extends JpaRepository<LearningTask, Long> {
    List<LearningTask> findByClassIdAndDeletedFalse(Long classId);

    List<LearningTask> findByClassIdInAndDeletedFalse(List<Long> classIds);

    List<LearningTask> findByPaperIdAndDeletedFalse(Long paperId);
}
