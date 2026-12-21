package com.mediq.payment;

import com.mediq.common.ApiException;
import com.mediq.common.MediqProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Looks up providers by name. New orders use the configured one; old payments keep the one they were made with. */
@Component
public class PaymentProviders {
    private final Map<String, PaymentProvider> byName;
    private final PaymentProvider active;

    public PaymentProviders(List<PaymentProvider> providers, MediqProperties props) {
        this.byName = providers.stream().collect(Collectors.toMap(PaymentProvider::name, Function.identity()));
        this.active = byName.get(props.payments().provider());
        if (active == null) {
            throw new IllegalStateException("MEDIQ_PAYMENT_PROVIDER must be one of " + byName.keySet());
        }
    }

    public PaymentProvider active() { return active; }

    public PaymentProvider get(String name) {
        PaymentProvider p = byName.get(name);
        if (p == null) throw ApiException.notFound("Payment provider");
        return p;
    }
}
