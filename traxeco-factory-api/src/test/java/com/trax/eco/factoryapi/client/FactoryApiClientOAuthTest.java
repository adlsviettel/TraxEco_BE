package com.trax.eco.factoryapi.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.trax.eco.factoryapi.client.FactoryApiClient.TechSpecQuery;
import com.trax.eco.factoryapi.config.FactoryApiProperties;
import com.trax.eco.factoryapi.config.FactoryApiProperties.ArrayParamStyle;
import com.trax.eco.factoryapi.config.FactoryApiProperties.Auth;
import com.trax.eco.factoryapi.config.FactoryApiProperties.AuthType;
import com.trax.eco.factoryapi.config.FactoryApiProperties.ClientAuthMethod;
import com.trax.eco.factoryapi.config.FactoryApiProperties.Sync;

class FactoryApiClientOAuthTest {

    private HttpServer server;
    private String base;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.start();
    }

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void oauthBodyWithExtraHeaderAndAutoRetryOn401() {
        AtomicInteger tokenCalls = new AtomicInteger();
        AtomicInteger apiCalls = new AtomicInteger();
        AtomicReference<String> seenTokenBody = new AtomicReference<>();
        AtomicReference<String> seenSubKey = new AtomicReference<>();

        server.createContext("/oauth2/token", ex -> {
            int n = tokenCalls.incrementAndGet();
            seenTokenBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            // Azure AD v1 trả expires_in dạng String -> kiểm tra parse được luôn
            reply(ex, 200, "{\"token_type\":\"Bearer\",\"expires_in\":\"3599\",\"access_token\":\"tok-" + n + "\"}");
        });
        server.createContext("/tech-specs", ex -> {
            int n = apiCalls.incrementAndGet();
            seenSubKey.set(ex.getRequestHeaders().getFirst("Ocp-Apim-Subscription-Key"));
            String authz = ex.getRequestHeaders().getFirst("Authorization");
            if (n == 1) {
                // Giả lập token lần 1 bị revoke -> client phải tự lấy tok-2 và retry 1 lần
                reply(ex, 401, "{\"title\":\"Unauthorized\"}");
                return;
            }
            if (!"Bearer tok-2".equals(authz)) {
                reply(ex, 401, "{\"title\":\"Expected tok-2\"}");
                return;
            }
            reply(ex, 200, "{\"totalCount\":1,\"_embedded\":{\"techSpecs\":[]}}");
        });

        FactoryApiProperties props = new FactoryApiProperties(
                base, "V1", ArrayParamStyle.REPEAT, Duration.ofSeconds(5), Duration.ofSeconds(5), false,
                Map.of("Ocp-Apim-Subscription-Key", "sub-123"),
                new Auth(AuthType.OAUTH2_CLIENT_CREDENTIALS, "x-api-key", null, null, null, null,
                        base + "/oauth2/token", "cid-1", "csec-1", "api://adidas/.default", "res-1", null, ClientAuthMethod.BODY),
                new Sync("05:00", 48, 100, "Asia/Ho_Chi_Minh"),
                null);

        FaAuthHeaderProvider auth = new FaAuthHeaderProvider(props, mapper);
        FactoryApiClient client = new FactoryApiClient(props, auth);

        var res = client.getTechSpecs(new TechSpecQuery(null, null, null, null, 1, 0));

        assertThat(res.path("totalCount").asInt()).isEqualTo(1);
        assertThat(tokenCalls.get()).isEqualTo(2);
        assertThat(apiCalls.get()).isEqualTo(2);
        assertThat(seenSubKey.get()).isEqualTo("sub-123");
        assertThat(seenTokenBody.get()).contains("client_id=cid-1", "client_secret=csec-1", "scope=api", "resource=res-1");
    }

    @Test
    void oauthBasicHeaderAuthAndErrorParsing() {
        AtomicReference<String> seenAuthHeader = new AtomicReference<>();
        server.createContext("/oauth2/token", ex -> {
            seenAuthHeader.set(ex.getRequestHeaders().getFirst("Authorization"));
            reply(ex, 400, "{\"error\":\"invalid_client\",\"error_description\":\"AADSTS7000215: Invalid client secret\"}");
        });

        FactoryApiProperties props = new FactoryApiProperties(
                base, "V1", ArrayParamStyle.REPEAT, Duration.ofSeconds(5), Duration.ofSeconds(5), false,
                Map.of(),
                new Auth(AuthType.OAUTH2_CLIENT_CREDENTIALS, "x-api-key", null, null, null, null,
                        base + "/oauth2/token", "cid-basic", "csec-basic", "api://x/.default", null, null, ClientAuthMethod.BASIC),
                new Sync("05:00", 48, 100, "Asia/Ho_Chi_Minh"),
                null);

        FaAuthHeaderProvider auth = new FaAuthHeaderProvider(props, mapper);

        assertThatThrownBy(auth::verifyToken)
                .isInstanceOf(FaAuthException.class)
                .hasMessageContaining("invalid_client")
                .hasMessageContaining("AADSTS7000215");

        String expectedBasic = "Basic " + Base64.getEncoder()
                .encodeToString("cid-basic:csec-basic".getBytes(StandardCharsets.UTF_8));
        assertThat(seenAuthHeader.get()).isEqualTo(expectedBasic);
    }

    @Test
    void extraHeaderPropertyBindingPreservesHyphensWithBrackets() {
        var props = new Binder(new MapConfigurationPropertySource(Map.of(
                "factory-api.base-url", "https://api.adidas.example",
                "factory-api.auth.type", "OAUTH2_CLIENT_CREDENTIALS",
                "factory-api.extra-headers.[Ocp-Apim-Subscription-Key]", "sub-999",
                "factory-api.extra-headers.[x-api-key]", "key-888")))
                .bind("factory-api", FactoryApiProperties.class)
                .get();
        assertThat(props.extraHeaders())
                .containsEntry("Ocp-Apim-Subscription-Key", "sub-999")
                .containsEntry("x-api-key", "key-888");
    }

    private static void reply(HttpExchange ex, int status, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(b);
        }
    }
}
