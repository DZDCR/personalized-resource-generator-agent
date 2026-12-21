package com.example.learning.auth.repository;

import com.example.learning.auth.entity.DataChangeLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface DataChangeLogRepository extends JpaRepository<DataChangeLog, Long>,
        JpaSpecificationExecutor<DataChangeLog> {
}