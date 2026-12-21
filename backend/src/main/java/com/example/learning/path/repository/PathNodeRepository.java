package com.example.learning.path.repository;

import com.example.learning.path.entity.PathNodeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;



/**
 * 路径节点 JPA 仓库，按 pathId 顺序查询节点序列。
 */
public interface PathNodeRepository extends JpaRepository<PathNodeEntity, Long> {

    List<PathNodeEntity> findByPathIdOrderByOrderIndexAsc(Long pathId);

    long countByPathIdAndStatus(Long pathId, PathNodeEntity.NodeStatus status);

    long countByStatus(PathNodeEntity.NodeStatus status);
}
