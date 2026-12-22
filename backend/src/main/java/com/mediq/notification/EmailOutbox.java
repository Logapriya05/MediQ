package com.mediq.notification;

import com.mediq.appointment.Appointment;
import com.mediq.common.MediqProperties;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Queues appointment emails (transactional outbox). Rows are written in the caller's transaction, so an email exists
 * exactly when the appointment change was committed. EmailSender delivers them; no SMTP call ever happens here.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class EmailOutbox {
    private final EmailMessageRepository messages;
    private final MediqProperties.Mail mail;
    private final Clock clock;

    public EmailOutbox(EmailMessageRepository messages, MediqProperties props, Clock clock) {
        this.messages = messages;
        this.mail = props.mail();
        this.clock = clock;
    }

    public void confirmed(Appointment a) {
        if (!mail.enabled()) return;
        toBoth(a, EmailType.APPOINTMENT_CONFIRMED);
        scheduleReminders(a);
    }

    public void rescheduled(Appointment a) {
        messages.skipPending(a.getId()); // reminders for the old time
        if (!mail.enabled()) return;
        toBoth(a, EmailType.APPOINTMENT_RESCHEDULED);
        scheduleReminders(a);
    }

    /** @param tellDoctor false for an unpaid hold: the doctor was never told about it in the first place */
    public void cancelled(Appointment a, boolean tellDoctor) {
        messages.skipPending(a.getId());
        if (!mail.enabled()) return;
        queue(a.getPatient().getId(), a, EmailType.APPOINTMENT_CANCELLED, clock.instant());
        if (tellDoctor) queue(a.getDoctor().getUserId(), a, EmailType.APPOINTMENT_CANCELLED, clock.instant());
    }

    /** Reminders go to the patient. One whose time has already passed is left out: the confirmation just said the same. */
    private void scheduleReminders(Appointment a) {
        Instant now = clock.instant();
        for (int hours : mail.reminderHours()) {
            Instant sendAfter = a.getStartAt().minus(Duration.ofHours(hours));
            if (sendAfter.isAfter(now)) queue(a.getPatient().getId(), a, EmailType.APPOINTMENT_REMINDER, sendAfter);
        }
    }

    private void toBoth(Appointment a, EmailType type) {
        queue(a.getPatient().getId(), a, type, clock.instant());
        queue(a.getDoctor().getUserId(), a, type, clock.instant());
    }

    private void queue(Long userId, Appointment a, EmailType type, Instant sendAfter) {
        messages.save(new EmailMessage(userId, a.getId(), type, sendAfter, clock.instant()));
    }
}
