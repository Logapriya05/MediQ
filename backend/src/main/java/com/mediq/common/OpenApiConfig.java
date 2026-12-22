package com.mediq.common;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.List;

/** API description at /v3/api-docs and a page to try it at /swagger-ui/index.html. Who may call what: docs/api-access.md. */
@Configuration
public class OpenApiConfig {
    private static final String BEARER = "bearer";

    @Bean
    OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info().title("MediQ API").version("v1").description("""
                        Doctor appointment booking. Log in with `POST /api/v1/auth/login`, then send the `accessToken` as a Bearer token.
                        Errors are RFC 7807 Problem Details with a stable `code`. Times are UTC. Use made-up patient data only."""))
                .components(new Components().addSecuritySchemes(BEARER,
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }

    /** Rules on a method win over the rules for its URL area, which are added below. */
    @Bean
    OperationCustomizer patientOnly() {
        return (operation, method) -> {
            PreAuthorize rule = method.getMethodAnnotation(PreAuthorize.class);
            return rule != null && rule.value().contains("PATIENT") ? operation.description("Access: patient") : operation;
        };
    }

    @Bean
    OpenApiCustomizer accessByUrl() {
        return api -> api.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
            boolean open = SecurityRules.isPublic(HttpMethod.valueOf(method.name()), path);
            if (operation.getDescription() == null) operation.setDescription(access(path, open));
            if (!open) operation.setSecurity(List.of(new SecurityRequirement().addList(BEARER)));
        }));
    }

    private static String access(String path, boolean open) {
        if (path.startsWith("/api/v1/payments/webhooks/")) return "Access: payment provider, checked by signature";
        if (open) return "Access: everyone";
        if (path.startsWith("/api/v1/admin/")) return "Access: admin";
        if (path.startsWith("/api/v1/doctor/")) return "Access: doctor, own data only";
        return "Access: signed in, own data only";
    }
}
