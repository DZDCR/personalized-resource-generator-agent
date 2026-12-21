package com.example.learning.logging.service;

import com.example.learning.logging.entity.SysOperationLog;
import com.example.learning.logging.repository.SysOperationLogRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 持久化操作日志查询。写入由 {@code OperationLogAspect} 完成。
 */
@Service
@RequiredArgsConstructor
public class OperationLogService {

    private final SysOperationLogRepository operationLogRepository;

    @Transactional(readOnly = true)
    public PageResult<SysOperationLog> search(String keyword, String username, String module,
                                              Boolean success, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);

        Specification<SysOperationLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (keyword != null && !keyword.isBlank()) {
                String like = "%" + keyword.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("action")), like),
                        cb.like(cb.lower(root.get("description")), like),
                        cb.like(cb.lower(root.get("requestUri")), like),
                        cb.like(cb.lower(root.get("traceId")), like),
                        cb.like(cb.lower(root.get("requestParams")), like),
                        cb.like(cb.lower(root.get("errorMessage")), like)
                ));
            }
            if (username != null && !username.isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("username")), "%" + username.trim().toLowerCase() + "%"));
            }
            if (module != null && !module.isBlank()) {
                predicates.add(cb.like(cb.lower(root.get("module")), "%" + module.trim().toLowerCase() + "%"));
            }
            if (success != null) {
                predicates.add(cb.equal(root.get("success"), success));
            }
            return predicates.isEmpty() ? cb.conjunction() : cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(safePage, safeSize,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<SysOperationLog> result = operationLogRepository.findAll(spec, pageable);
        return new PageResult<>(result.getContent(), result.getTotalElements(), safePage, safeSize);
    }

    public record PageResult<T>(List<T> items, long total, int page, int size) {
    }
}
