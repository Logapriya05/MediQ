package com.mediq.notification;

import com.mediq.appointment.Appointment;
import com.mediq.appointment.BookingPolicy;
import com.mediq.appointment.BookingPolicyService;
import com.mediq.auth.User;
import com.mediq.common.MediqProperties;
import com.mediq.doctor.DoctorProfile;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Turns a queued email into text. Email is not a private channel, so the visit reason and the doctor's specialty are
 * left out, and the subject (visible on a locked phone) carries only the date.
 */
@Component
public class EmailTemplates {
    public record Email(String to, String subject, String text, String html) {}

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE, d MMM yyyy 'at' h:mm a z", Locale.ENGLISH);

    private final MediqProperties props;
    private final BookingPolicyService policies;
    private final Clock clock;

    public EmailTemplates(MediqProperties props, BookingPolicyService policies, Clock clock) {
        this.props = props;
        this.policies = policies;
        this.clock = clock;
    }

    Email render(EmailType type, Appointment a, User recipient, boolean paid) {
        BookingPolicy policy = policies.current();
        DoctorProfile doctor = a.getDoctor();
        boolean toPatient = recipient.getId().equals(a.getPatient().getId());
        String when = WHEN.withZone(ZoneId.of(doctor.getTimezone())).format(a.getStartAt());
        String other = toPatient ? doctor.getUser().getFullName() : a.getPatient().getFullName();

        String title = switch (type) {
            case APPOINTMENT_CONFIRMED -> "Appointment confirmed";
            case APPOINTMENT_RESCHEDULED -> "Appointment moved";
            case APPOINTMENT_CANCELLED -> "Appointment cancelled";
            case APPOINTMENT_REMINDER -> "Appointment reminder";
        };
        List<String> lines = new ArrayList<>();
        lines.add(switch (type) {
            case APPOINTMENT_CONFIRMED -> "Your appointment with " + other + " is confirmed.";
            case APPOINTMENT_RESCHEDULED -> "Your appointment with " + other + " has a new time.";
            case APPOINTMENT_CANCELLED -> "Your appointment with " + other + " was cancelled"
                    + (recipient.getId().equals(a.getCancelledBy()) ? " at your request." : ".");
            case APPOINTMENT_REMINDER -> "This is a reminder of your appointment with " + other + ".";
        });
        if (type == EmailType.APPOINTMENT_CANCELLED) {
            if (toPatient && paid) lines.add("Your payment will be refunded in full to the original payment method.");
        } else if (toPatient && clock.instant().plus(Duration.ofHours(policy.cancellationCutoffHours()))
                .isBefore(a.getStartAt())) {
            boolean canMove = a.getRescheduleCount() < policy.maxReschedules();
            lines.add("You can cancel " + (canMove ? "or reschedule " : "") + "online until " + policy.cancellationCutoffHours()
                    + " hours before the start.");
        }

        List<String[]> facts = new ArrayList<>();
        facts.add(new String[]{"When", when});
        String clinic = Stream.of(doctor.getAddressLine1(), doctor.getAddressLine2())
                .filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(", "));
        if (toPatient && type != EmailType.APPOINTMENT_CANCELLED && !clinic.isEmpty()) {
            facts.add(new String[]{"Where", clinic});
        }
        facts.add(new String[]{"Reference", "#" + a.getId()});
        String link = props.mail().appUrl() + (toPatient ? "/my-appointments" : "/doctor/appointments");

        return new Email(recipient.getEmail(), title + ": " + when,
                text(recipient.getFullName(), lines, facts, link), html(title, recipient.getFullName(), lines, facts, link));
    }

    private static String text(String name, List<String> lines, List<String[]> facts, String link) {
        return "Hello " + name + ",\n\n" + lines.getFirst() + "\n\n"
                + facts.stream().map(f -> f[0] + ": " + f[1]).collect(Collectors.joining("\n"))
                + "\n\n" + lines.stream().skip(1).map(l -> l + "\n\n").collect(Collectors.joining())
                + "View your appointments: " + link + "\n\nMediQ\n";
    }

    /** Names and addresses are typed in by users, so every value is escaped. */
    private static String html(String title, String name, List<String> lines, List<String[]> facts, String link) {
        String rows = facts.stream().map(f -> """
                <tr><td style="padding:4px 16px 4px 0;color:#71717a">%s</td><td style="padding:4px 0"><b>%s</b></td></tr>
                """.formatted(esc(f[0]), esc(f[1]))).collect(Collectors.joining());
        String more = lines.stream().skip(1).map(l -> "<p>" + esc(l) + "</p>").collect(Collectors.joining());
        return """
                <!DOCTYPE html>
                <html lang="en"><body style="margin:0;padding:24px;background:#f4f7f6;font-family:Arial,sans-serif;font-size:15px;color:#27272a">
                <div style="max-width:520px;margin:auto;background:#ffffff;border-radius:8px;overflow:hidden">
                <div style="background:#0B5E55;color:#ffffff;padding:16px 24px;font-size:18px"><b>MediQ</b></div>
                <div style="padding:24px">
                <h1 style="margin:0 0 16px;font-size:20px;color:#0B5E55">%s</h1>
                <p>Hello %s,</p><p>%s</p>
                <table style="border-collapse:collapse;font-size:15px">%s</table>
                %s
                <p style="margin-top:24px"><a href="%s" style="background:#0B5E55;color:#ffffff;padding:10px 20px;border-radius:20px;text-decoration:none">View your appointments</a></p>
                </div></div></body></html>
                """.formatted(esc(title), esc(name), esc(lines.getFirst()), rows, more, esc(link));
    }

    private static String esc(String s) { return HtmlUtils.htmlEscape(s, "UTF-8"); }
}
