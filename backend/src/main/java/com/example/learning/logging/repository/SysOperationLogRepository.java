package com.example.learning.logging.repository;

import com.example.learning.logging.entity.SysOperationLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface SysOperationLogRepository extends JpaRepository<SysOperationLog, Long>,
        JpaSpecificationExecutor<SysOperationLog> {
}