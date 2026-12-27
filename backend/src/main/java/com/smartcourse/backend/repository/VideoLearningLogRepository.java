package com.smartcourse.backend.repository;

import com.smartcourse.backend.entity.VideoLearningLog;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VideoLearningLogRepository extends JpaRepository<VideoLearningLog, Long> {
    List<VideoLearningLog> findByVideoId(Long videoId);

    List<VideoLearningLog> findByResourceId(Long resourceId);

    List<VideoLearningLog> findByResourceIdOrVideoId(Long resourceId, Long videoId);

    List<VideoLearningLog> findByVideoIdAndStudentId(Long videoId, Long studentId);

    List<VideoLearningLog> findByStudentId(Long studentId);
}
