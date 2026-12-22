package com.mediq.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {
    Page<AuditEvent> findAllByOrderByCreatedAtDesc(Pageable pageable);
    long countByActionAndEntityId(String action, Long entityId);

    interface ActionCount {
        String getAction();
        long getTotal();
    }

    @Query("select e.action as action, count(e) as total from AuditEvent e where e.createdAt >= :since group by e.action")
    List<ActionCount> countByActionSince(Instant since);
}
