package com.smartcourse.backend.repository;

import com.smartcourse.backend.entity.KnowledgeNode;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KnowledgeNodeRepository extends JpaRepository<KnowledgeNode, Long> {
    List<KnowledgeNode> findByDeletedFalse();

    List<KnowledgeNode> findByCourseIdAndDeletedFalse(Long courseId);

    List<KnowledgeNode> findByParentIdAndDeletedFalse(Long parentId);
}
