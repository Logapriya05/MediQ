package com.mediq.notification;

import com.mediq.appointment.Appointment;
import com.mediq.appointment.AppointmentRepository;
import com.mediq.appointment.AppointmentStatus;
import com.mediq.auth.User;
import com.mediq.auth.UserRepository;
import com.mediq.common.MediqProperties;
import com.mediq.notification.EmailTemplates.Email;
import com.mediq.payment.PaymentRepository;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Delivers queued emails. Same shape as RefundService: claim the row (tx) -> talk to the SMTP server (no tx) ->
 * store the result (tx). If the app dies after the server accepted the email but before the result is stored, the
 * email is sent again: a repeated reminder is better than a missing one.
 */
@Service
@ConditionalOnProperty(name = "mediq.mail.enabled", havingValue = "true")
public class EmailSender {
    private static final Logger log = LoggerFactory.getLogger(EmailSender.class);
    static final int MAX_ATTEMPTS = 8;
    private static final Duration CLAIM = Duration.ofMinutes(2);

    private final EmailMessageRepository messages;
    private final AppointmentRepository appointments;
    private final UserRepository users;
    private final PaymentRepository payments;
    private final EmailTemplates templates;
    private final JavaMailSender mailSender;
    private final MediqProperties props;
    private final TransactionTemplate tx;
    private final Clock clock;

    public EmailSender(EmailMessageRepository messages, AppointmentRepository appointments, UserRepository users,
                       PaymentRepository payments, EmailTemplates templates, JavaMailSender mailSender,
                       MediqProperties props, TransactionTemplate tx, Clock clock) {
        this.messages = messages;
        this.appointments = appointments;
        this.users = users;
        this.payments = payments;
        this.templates = templates;
        this.mailSender = mailSender;
        this.props = props;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${mediq.mail.sweep-ms}", initialDelayString = "${mediq.mail.sweep-ms}")
    public void sendDue() {
        for (Long id : messages.findDueIds(clock.instant(), Limit.of(20))) {
            try {
                process(id);
            } catch (RuntimeException e) {
                log.error("Email {} could not be processed", id, e); // keep going with the others
            }
        }
    }

    private void process(Long id) {
        Email email = tx.execute(s -> claim(id));
        if (email == null) return;
        try {
            send(email);
        } catch (MailException | MessagingException e) {
            // The exception text can contain the recipient's address: keep it in the database, out of the logs.
            log.warn("Email {} was not accepted by the mail server ({})", id, e.getClass().getSimpleName());
            tx.executeWithoutResult(s -> {
                EmailMessage m = messages.findByIdForUpdate(id).orElseThrow();
                if (m.getStatus() != EmailStatus.PENDING) return; // cancelled or moved while we were trying
                m.recordFailure(e.getMessage(), MAX_ATTEMPTS, clock.instant().plus(backoff(m)));
            });
            return;
        }
        tx.executeWithoutResult(s -> messages.findByIdForUpdate(id).orElseThrow().markSent(clock.instant()));
    }

    /** Null when there is nothing to send. */
    private Email claim(Long id) {
        Instant now = clock.instant();
        EmailMessage m = messages.findByIdForUpdate(id).orElseThrow();
        if (!m.isDue(now)) return null; // another instance took it, or the appointment changed
        Appointment a = appointments.findWithDetails(m.getAppointmentId()).orElseThrow();
        if (isOutdated(m, a, now)) {
            m.skip();
            return null;
        }
        m.claimUntil(now.plus(CLAIM));
        User recipient = users.findById(m.getUserId()).orElseThrow();
        boolean paid = payments.findFirstByAppointmentIdOrderByCreatedAtDesc(a.getId())
                .map(p -> p.getStatus().wasCaptured()).orElse(false);
        return templates.render(m.getType(), a, recipient, paid);
    }

    private boolean isOutdated(EmailMessage m, Appointment a, Instant now) {
        if (m.getType() == EmailType.APPOINTMENT_CANCELLED) return false;
        if (a.getStatus() != AppointmentStatus.CONFIRMED || !a.getStartAt().isAfter(now)) return true;
        return m.getType() == EmailType.APPOINTMENT_REMINDER
                && messages.existsNewerDueReminder(a.getId(), m.getSendAfter(), now);
    }

    private void send(Email email) throws MessagingException {
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
        helper.setFrom(props.mail().from());
        helper.setTo(email.to());
        helper.setSubject(email.subject());
        helper.setText(email.text(), email.html());
        mailSender.send(message);
    }

    /** 30 s, 1 min, 2 min ... about an hour in total before giving up. */
    private static Duration backoff(EmailMessage m) {
        return Duration.ofSeconds(30L << m.getAttempts());
    }
}
