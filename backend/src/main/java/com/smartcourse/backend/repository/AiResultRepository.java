package com.smartcourse.backend.repository;

import com.smartcourse.backend.entity.AiResult;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiResultRepository extends JpaRepository<AiResult, Long> {
    List<AiResult> findByResultTypeAndStatus(String resultType, String status);
}
