package com.mediq.appointment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AppointmentExpiryJob {
    private static final Logger log = LoggerFactory.getLogger(AppointmentExpiryJob.class);
    private final AppointmentService service;

    public AppointmentExpiryJob(AppointmentService service) { this.service = service; }

    @Scheduled(fixedDelayString = "${mediq.booking.expiry-sweep-ms}", initialDelay = 30_000)
    public void sweep() {
        int n = service.expireStalePendingAppointments();
        if (n > 0) log.info("Expired {} unpaid appointment(s)", n);
    }
}
