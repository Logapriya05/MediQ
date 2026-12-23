package com.mediq.notification;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, Long> {
    @Query("""
            select d.id from NotificationDelivery d
            where d.status = com.mediq.notification.DeliveryStatus.PENDING and d.nextAttemptAt <= :now
            order by d.nextAttemptAt, d.id""")
    List<Long> findDueIds(Instant now, Limit limit);

    long countByStatus(DeliveryStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from NotificationDelivery d where d.id = :id")
    Optional<NotificationDelivery> findByIdForUpdate(Long id);
}
