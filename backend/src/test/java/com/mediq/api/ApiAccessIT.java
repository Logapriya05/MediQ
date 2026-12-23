package com.mediq.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.mediq.IntegrationTestBase;
import com.mediq.auth.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * docs/api-access.md says who may call each endpoint. These tests read that table and check it against the running
 * application, so a new endpoint without a row, or a rule that differs from its row, fails the build.
 */
class ApiAccessIT extends IntegrationTestBase {
    private static final Pattern ROW = Pattern.compile("(?m)^\\| `(GET|POST|PUT|PATCH|DELETE) (/\\S+)` \\| ([^|]+?) \\|");
    /** Which roles pass for each word used in the table. "none" is a caller without a token. */
    private static final Map<String, Set<String>> ALLOWED = Map.of(
            "everyone", Set.of("none", "patient", "doctor", "admin"),
            "provider", Set.of("none", "patient", "doctor", "admin"), // then refused without a valid signature
            "signed in", Set.of("patient", "doctor", "admin"),
            "patient", Set.of("patient"), "doctor", Set.of("doctor"), "admin", Set.of("admin"));

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    private static List<MatchResult> table() throws Exception {
        String prefix = "/api/v1";
        List<MatchResult> rows = ROW.matcher(Files.readString(Path.of("../docs/api-access.md"))).results().toList();
        assertThat(rows).isNotEmpty().allMatch(r -> !r.group(2).startsWith(prefix));
        return rows;
    }

    @Test
    void theTableListsEveryEndpoint() throws Exception {
        Set<String> actual = new TreeSet<>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            if (!handler.getBeanType().getPackageName().startsWith("com.mediq")) return;
            info.getMethodsCondition().getMethods().forEach(m ->
                    info.getPatternValues().forEach(p -> actual.add(m + " " + p.replace("/api/v1", ""))));
        });
        Set<String> documented = new TreeSet<>();
        table().forEach(r -> documented.add(r.group(1) + " " + r.group(2)));
        assertThat(documented).isEqualTo(actual);
    }

    @Test
    void everyEndpointRefusesExactlyTheRolesTheTableExcludes() throws Exception {
        User patient = patient("p@test");
        User doctor = doctor("d@test");
        User admin = admin();
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("none", null);
        tokens.put("patient", bearer(patient));
        tokens.put("doctor", bearer(doctor));
        tokens.put("admin", bearer(admin));

        for (MatchResult row : table()) {
            String endpoint = row.group(1) + " " + row.group(2);
            Set<String> allowed = ALLOWED.get(row.group(3));
            assertThat(allowed).as("access word for " + endpoint).isNotNull();
            for (var token : tokens.entrySet()) {
                int status = call(row, token.getValue());
                String who = endpoint + " as " + token.getKey() + " -> " + status;
                if (row.group(3).equals("provider") || row.group(2).equals("/auth/login")) {
                    assertThat(status).as(who).isEqualTo(401); // no valid signature or password: refused by the endpoint itself
                } else if (allowed.contains(token.getKey())) {
                    assertThat(status).as(who).isNotIn(401, 403).isLessThan(500);
                } else {
                    assertThat(status).as(who).isEqualTo(token.getValue() == null ? 401 : 403);
                }
            }
        }
    }

    /** Ids that do not exist, so an allowed call answers 404 or 409 and changes nothing. */
    private int call(MatchResult row, String token) throws Exception {
        String path = "/api/v1" + row.group(2).replace("{provider}", "fake").replaceAll("\\{\\w+}", "999999");
        if (path.endsWith("/availability")) path += "?from=2030-01-01&to=2030-01-02";
        var call = request(HttpMethod.valueOf(row.group(1)), path);
        if (!row.group(1).equals("GET")) call.contentType(MediaType.APPLICATION_JSON).content(body(row.group(2)));
        if (token != null) call.header("Authorization", token);
        return mvc.perform(call).andReturn().getResponse().getStatus();
    }

    /** A valid body where the role is checked after the body was read, otherwise an empty one. */
    private static String body(String path) {
        return switch (path) {
            case "/appointments" -> "{\"doctorId\":999999,\"startAt\":\"" + tomorrowAt(10, 0) + "\"}";
            case "/appointments/{id}/reschedule" -> "{\"newStartAt\":\"" + tomorrowAt(10, 0) + "\"}";
            case "/dev/fake-payments/{appointmentId}/simulate" -> "{\"success\":true}";
            case "/auth/login" -> "{\"email\":\"nobody@test\",\"password\":\"wrong-pass\"}";
            default -> "{}";
        };
    }

    @Test
    void apiDescriptionIsPublicAndMatchesTheTable() throws Exception {
        var response = mvc.perform(get("/v3/api-docs")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        JsonNode paths = json.readTree(response.getContentAsString()).get("paths");
        for (MatchResult row : table()) {
            JsonNode operation = paths.path("/api/v1" + row.group(2)).path(row.group(1).toLowerCase(Locale.ROOT));
            assertThat(operation.path("description").asString()).as(row.group(1) + " " + row.group(2)).startsWith("Access: " +
                    (row.group(3).equals("provider") ? "payment provider" : row.group(3)));
            assertThat(operation.has("security")).as(row.group(2)).isEqualTo(!Set.of("everyone", "provider").contains(row.group(3)));
        }
        assertThat(mvc.perform(get("/swagger-ui/index.html")).andReturn().getResponse().getStatus()).isEqualTo(200);
    }
}
