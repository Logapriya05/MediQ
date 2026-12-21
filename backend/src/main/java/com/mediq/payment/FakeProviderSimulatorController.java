package com.mediq.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediq.auth.CurrentUser;
import com.mediq.common.ApiException;
import com.mediq.payment.PaymentDtos.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * DEV-ONLY. Plays the role of the payment provider's checkout page: it builds a provider event,
 * signs it with the webhook secret and pushes it through the SAME webhook code path.
 * The browser never marks anything as paid itself. Disabled with MEDIQ_FAKE_SIMULATOR_ENABLED=false.
 */
@RestController
@RequestMapping("/api/v1/dev/fake-payments")
@ConditionalOnProperty(name = "mediq.payments.fake.simulator-enabled", havingValue = "true")
public class FakeProviderSimulatorController {
    private final PaymentService paymentService;
    private final PaymentRepository payments;
    private final FakePaymentProvider fake;
    private final ObjectMapper mapper;

    public FakeProviderSimulatorController(PaymentService paymentService, PaymentRepository payments,
                                           FakePaymentProvider fake, ObjectMapper mapper) {
        this.paymentService = paymentService;
        this.payments = payments;
        this.fake = fake;
        this.mapper = mapper;
    }

    @PostMapping("/{appointmentId}/simulate")
    @PreAuthorize("hasRole('PATIENT')")
    public WebhookResponse simulate(@PathVariable Long appointmentId, @RequestBody SimulateRequest req,
                                    Authentication auth) throws Exception {
        PaymentDto payment = paymentService.latestForAppointment(CurrentUser.from(auth), appointmentId);
        if (payment.providerOrderId() == null || !"fake".equals(payment.provider())) {
            throw ApiException.conflict("NO_FAKE_ORDER", "No fake-provider order exists for this appointment");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", payment.providerOrderId());
        data.put("paymentId", "pay_fake_" + UUID.randomUUID().toString().substring(0, 12));
        data.put("amountMinor", payment.amount().movePointRight(2).longValueExact());
        data.put("currency", payment.currency());
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("id", "evt_fake_" + UUID.randomUUID());
        event.put("type", req.success() ? "payment.captured" : "payment.failed");
        event.put("data", data);
        String body = mapper.writeValueAsString(event);
        return paymentService.handleWebhook(fake.name(), body, fake.sign(body), null);
    }
}
