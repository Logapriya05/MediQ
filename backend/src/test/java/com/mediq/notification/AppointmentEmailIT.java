package com.mediq.notification;

import com.mediq.IntegrationTestBase;
import com.mediq.appointment.AppointmentDtos.AppointmentDto;
import com.mediq.appointment.AppointmentDtos.BookAppointmentRequest;
import com.mediq.appointment.AppointmentService;
import com.mediq.auth.User;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/** Confirmation, reschedule, cancellation and reminder emails, with the SMTP server replaced by a list. */
class AppointmentEmailIT extends IntegrationTestBase {
    @Autowired AppointmentService service;
    @Autowired EmailSender sender;
    @Autowired com.mediq.appointment.AppointmentRepository appointments;
    @Autowired MailProperties mailProperties;
    @Autowired Clock clock;
    @MockitoBean JavaMailSender smtp;

    private final List<MimeMessage> sent = new ArrayList<>();
    private User doctor;
    private User patient;

    @BeforeEach
    void setUp() {
        when(smtp.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
        smtpWorks();
        doctor = doctor("doc@test");
        patient = patient("pat@test");
    }

    @Test
    void confirmationGoesToBothOnlyOncePaid() throws Exception {
        AppointmentDto a = service.book(as(patient), new BookAppointmentRequest(doctor.getId(), slot(10), "private symptoms"), null).appointment();
        sender.sendDue();
        assertThat(sent).isEmpty();

        confirm(a.id());
        sender.sendDue();
        sender.sendDue(); // nothing left: each email goes out once
        assertThat(recipients()).containsExactlyInAnyOrder("pat@test", "doc@test");
        MimeMessage toPatient = sentTo("pat@test");
        assertThat(toPatient.getSubject()).startsWith("Appointment confirmed: ").contains("10:00");
        assertThat(body(toPatient)).contains("Dr doc@test").contains("/my-appointments")
                .doesNotContain("private symptoms");
        assertThat(body(sentTo("doc@test"))).contains("Patient pat@test").contains("/doctor/appointments")
                .doesNotContain("private symptoms");
    }

    @Test
    void remindersAreSentToThePatientAtEachLeadTime() {
        Long id = confirmed(slot(10));
        sender.sendDue();
        sent.clear();
        assertThat(reminderLeadHours(id)).containsExactlyInAnyOrder(24L, 2L);
        sender.sendDue();
        assertThat(sent).isEmpty(); // not due yet

        timePasses(id, Duration.between(clock.instant(), slot(10)).minusHours(24).plusMinutes(1));
        sender.sendDue();
        sender.sendDue();
        assertThat(recipients()).containsExactly("pat@test");
        assertThat(subjects()).allMatch(s -> s.startsWith("Appointment reminder: "));

        timePasses(id, Duration.ofHours(22));
        sender.sendDue();
        assertThat(recipients()).containsExactly("pat@test", "pat@test");
    }

    @Test
    void lateBookingGetsNoReminderWhoseTimeHasPassed() {
        // Confirmed about 12 hours before the start: the 24 h reminder would only repeat the confirmation.
        Long id = book(slot(10));
        jdbc.update("UPDATE appointments SET start_at = now() + interval '12 hours', end_at = now() + interval '13 hours' WHERE id = ?", id);
        confirm(id);
        assertThat(reminderLeadHours(id)).containsExactly(2L);
    }

    @Test
    void afterDowntimeOnlyTheClosestReminderIsSent() {
        Long id = confirmed(slot(10));
        sender.sendDue();
        sent.clear();
        timePasses(id, Duration.between(clock.instant(), slot(10)).minusHours(1));
        sender.sendDue();
        assertThat(sent).hasSize(1);
        assertThat(statuses("APPOINTMENT_REMINDER")).containsExactlyInAnyOrder("SKIPPED", "SENT");
    }

    @Test
    void noReminderOnceTheAppointmentHasStarted() {
        Long id = confirmed(slot(10));
        sender.sendDue();
        sent.clear();
        timePasses(id, Duration.between(clock.instant(), slot(10)).plusMinutes(1));
        sender.sendDue();
        assertThat(sent).isEmpty();
    }

    @Test
    void reschedulingReplacesTheReminders() throws Exception {
        Long id = confirmed(slot(10));
        sender.sendDue();
        sent.clear();
        service.reschedule(as(patient), id, slot(15));
        sender.sendDue();
        assertThat(recipients()).containsExactlyInAnyOrder("pat@test", "doc@test");
        assertThat(sentTo("pat@test").getSubject()).startsWith("Appointment moved: ").contains("3:00");
        assertThat(statuses("APPOINTMENT_REMINDER")).containsExactlyInAnyOrder("SKIPPED", "SKIPPED", "PENDING", "PENDING");
        // The pending ones belong to the new time.
        assertThat(jdbc.queryForObject("SELECT max(send_after) FROM email_messages WHERE status = 'PENDING'", Timestamp.class)
                .toInstant()).isEqualTo(slot(15).minus(Duration.ofHours(2)));
    }

    @Test
    void cancellingStopsRemindersAndTellsBothSides() throws Exception {
        Long id = confirmed(slot(10));
        sender.sendDue();
        sent.clear();
        service.cancel(as(patient), id, "personal reason");
        sender.sendDue();
        assertThat(body(sentTo("pat@test"))).contains("at your request").doesNotContain("personal reason");
        assertThat(body(sentTo("doc@test"))).contains("was cancelled.").doesNotContain("personal reason");
        assertThat(statuses("APPOINTMENT_REMINDER")).containsOnly("SKIPPED");
    }

    @Test
    void cancellingAnUnpaidHoldDoesNotEmailTheDoctor() {
        service.cancel(as(patient), book(slot(10)), null);
        sender.sendDue();
        assertThat(recipients()).containsExactly("pat@test");
    }

    @Test
    void mailOutageNeverUndoesTheAppointmentAndIsRetried() {
        doThrow(new MailSendException("connection refused")).when(smtp).send(any(MimeMessage.class));
        Long id = confirmed(slot(10));
        sender.sendDue();
        assertThat(service.get(as(patient), id).status().name()).isEqualTo("CONFIRMED");
        assertThat(statuses("APPOINTMENT_CONFIRMED")).containsOnly("PENDING");

        smtpWorks();
        sender.sendDue();
        assertThat(sent).isEmpty(); // backing off
        jdbc.update("UPDATE email_messages SET next_attempt_at = now() WHERE type = 'APPOINTMENT_CONFIRMED'");
        sender.sendDue();
        assertThat(sent).hasSize(2);
    }

    @Test
    void givesUpAfterTheLastAttempt() {
        doThrow(new MailSendException("mailbox unavailable")).when(smtp).send(any(MimeMessage.class));
        confirmed(slot(10));
        for (int i = 0; i < EmailSender.MAX_ATTEMPTS; i++) {
            jdbc.update("UPDATE email_messages SET next_attempt_at = now() WHERE type = 'APPOINTMENT_CONFIRMED' AND status = 'PENDING'");
            sender.sendDue();
        }
        assertThat(statuses("APPOINTMENT_CONFIRMED")).containsOnly("FAILED");
    }

    @Test
    void htmlEscapesNamesTypedInByUsers() throws Exception {
        jdbc.update("UPDATE users SET full_name = '<img src=x>' WHERE id = ?", patient.getId());
        confirmed(slot(10));
        sender.sendDue();
        assertThat(part(sentTo("doc@test"), "text/html")).contains("&lt;img src=x&gt;").doesNotContain("<img");
    }

    @Test
    void smtpTimeoutsAreConfigured() {
        // JavaMail waits forever by default.
        assertThat(mailProperties.getProperties()).containsKeys("mail.smtp.connectiontimeout", "mail.smtp.timeout",
                "mail.smtp.writetimeout", "mail.smtp.starttls.required");
    }

    /** The day after tomorrow, so that both reminders are still ahead whatever time the tests run. */
    private static Instant slot(int hour) { return tomorrowAt(hour, 0).plus(Duration.ofDays(1)); }

    private void smtpWorks() {
        doAnswer(i -> sent.add(i.getArgument(0))).when(smtp).send(any(MimeMessage.class));
    }

    private Long book(Instant start) {
        return service.book(as(patient), new BookAppointmentRequest(doctor.getId(), start, null), null).appointment().id();
    }

    private void confirm(Long id) {
        tx.executeWithoutResult(s -> service.confirmPaid(appointments.findByIdForUpdate(id).orElseThrow(), clock.instant()));
    }

    private Long confirmed(Instant start) {
        Long id = book(start);
        confirm(id);
        return id;
    }

    /** Moves the appointment and its queued emails closer instead of moving the clock forward. */
    private void timePasses(Long id, Duration d) {
        double seconds = d.toMillis() / 1000.0;
        jdbc.update("UPDATE appointments SET start_at = start_at - make_interval(secs => ?), end_at = end_at - make_interval(secs => ?) WHERE id = ?",
                seconds, seconds, id);
        jdbc.update("UPDATE email_messages SET send_after = send_after - make_interval(secs => ?), next_attempt_at = next_attempt_at - make_interval(secs => ?) WHERE appointment_id = ?",
                seconds, seconds, id);
    }

    private List<Long> reminderLeadHours(Long id) {
        return jdbc.queryForList("""
                SELECT (extract(epoch FROM a.start_at - m.send_after) / 3600)::bigint
                FROM email_messages m JOIN appointments a ON a.id = m.appointment_id
                WHERE m.type = 'APPOINTMENT_REMINDER' AND a.id = ?""", Long.class, id);
    }

    private List<String> statuses(String type) {
        return jdbc.queryForList("SELECT status FROM email_messages WHERE type = ?", String.class, type);
    }

    private List<String> recipients() { return sent.stream().map(AppointmentEmailIT::to).toList(); }

    private List<String> subjects() {
        return sent.stream().map(m -> {
            try { return m.getSubject(); } catch (Exception e) { throw new IllegalStateException(e); }
        }).toList();
    }

    private MimeMessage sentTo(String address) {
        return sent.stream().filter(m -> to(m).equals(address)).findFirst().orElseThrow();
    }

    private static String to(MimeMessage m) {
        try { return m.getAllRecipients()[0].toString(); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static String body(MimeMessage m) throws Exception {
        return part(m, "text/plain") + part(m, "text/html");
    }

    private static String part(MimeMessage m, String type) throws Exception {
        m.saveChanges();
        return find((Multipart) m.getContent(), type);
    }

    private static String find(Multipart mp, String type) throws Exception {
        for (int i = 0; i < mp.getCount(); i++) {
            BodyPart p = mp.getBodyPart(i);
            if (p.getContent() instanceof Multipart inner) {
                String found = find(inner, type);
                if (found != null) return found;
            } else if (p.isMimeType(type)) {
                return (String) p.getContent();
            }
        }
        return null;
    }
}
