package com.mediq.appointment;

import com.mediq.payment.PaymentReconciler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AppointmentExpiryJob {
    private static final Logger log = LoggerFactory.getLogger(AppointmentExpiryJob.class);
    private final AppointmentService service;
    private final PaymentReconciler payments;

    public AppointmentExpiryJob(AppointmentService service, PaymentReconciler payments) {
        this.service = service;
        this.payments = payments;
    }

    @Scheduled(fixedDelayString = "${mediq.booking.expiry-sweep-ms}", initialDelay = 30_000)
    public void sweep() {
        // First make sure nobody can pay any more, or has just paid; only then give the slot away.
        int n = service.expireStalePendingAppointments(payments.settleExpiredHolds());
        if (n > 0) log.info("Expired {} unpaid appointment(s)", n);
    }
}
