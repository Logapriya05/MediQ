package com.mediq.audit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Records who did what. Joins the caller's transaction (MANDATORY) so an audit row exists
 * if and only if the business change it describes was committed.
 * Metadata must never contain free-text health details (e.g. the appointment reason).
 */
@Service
public class AuditService {
    private final AuditEventRepository repository;
    private final Clock clock;

    public AuditService(AuditEventRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Long actorId, String action, String entityType, Long entityId, String metadata) {
        repository.save(new AuditEvent(actorId, action, entityType, entityId, metadata, clock.instant()));
    }
}
