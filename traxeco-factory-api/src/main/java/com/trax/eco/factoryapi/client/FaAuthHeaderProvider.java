package com.trax.eco.factoryapi.client;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.factoryapi.config.FactoryApiProperties;
import com.trax.eco.factoryapi.config.FactoryApiProperties.Auth;
import com.trax.eco.factoryapi.config.FactoryApiProperties.ClientAuthMethod;

/**
 * Gắn xác thực + các gateway header phụ vào mọi request gửi tới adidas Factory API.
 * Hỗ trợ: NONE, API_KEY, BEARER, BASIC, OAUTH2_CLIENT_CREDENTIALS (Azure AD v1/v2, BODY hoặc BASIC),
 * kèm extra-headers (vd: Ocp-Apim-Subscription-Key / x-api-key đi kèm Bearer token).
 */
@Component
public class FaAuthHeaderProvider {

    private static final Logger log = LoggerFactory.getLogger(FaAuthHeaderProvider.class);
    private static final long EXPIRY_SAFETY_SECONDS = 60;

    public record TokenCheck(boolean ok, long latencyMs, long expiresInSeconds) {
    }

    private final FactoryApiProperties props;
    private final Auth auth;
    private final RestClient tokenClient;
    private final ObjectMapper mapper;

    private volatile String cachedToken;
    private volatile Instant cachedTokenExpiry = Instant.EPOCH;
    private volatile long lastExpiresIn;

    public FaAuthHeaderProvider(FactoryApiProperties props, ObjectMapper mapper) {
        this.props = props;
        this.auth = props.auth();
        this.mapper = mapper;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(props.connectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory rf = new JdkClientHttpRequestFactory(httpClient);
        rf.setReadTimeout(props.connectTimeout().multipliedBy(3));
        this.tokenClient = RestClient.builder().requestFactory(rf).build();
    }

    public FactoryApiProperties.AuthType type() {
        return auth.type();
    }

    public void apply(HttpHeaders headers) {
        switch (auth.type()) {
            case NONE -> { /* không gắn gì */ }
            case API_KEY -> headers.set(auth.apiKeyHeader(), require(auth.apiKey(), "factory-api.auth.api-key"));
            case BEARER -> headers.setBearerAuth(require(auth.bearerToken(), "factory-api.auth.bearer-token"));
            case BASIC -> {
                String raw = require(auth.username(), "factory-api.auth.username") + ":"
                        + require(auth.password(), "factory-api.auth.password");
                headers.set(HttpHeaders.AUTHORIZATION, "Basic " + base64(raw));
            }
            case OAUTH2_CLIENT_CREDENTIALS -> {
                headers.setBearerAuth(getOAuthToken(false));
                // Nếu gateway yêu cầu thêm API key / subscription key đi kèm OAuth2
                if (StringUtils.hasText(auth.apiKey()) && StringUtils.hasText(auth.apiKeyHeader())) {
                    headers.set(auth.apiKeyHeader().trim(), auth.apiKey().trim());
                }
            }
        }
        // Extra gateway headers (vd: Ocp-Apim-Subscription-Key, x-api-key...)
        props.extraHeaders().forEach((k, v) -> {
            if (StringUtils.hasText(k) && StringUtils.hasText(v)) {
                headers.set(k.trim(), v.trim());
            }
        });
    }

    public void invalidateToken() {
        cachedToken = null;
        cachedTokenExpiry = Instant.EPOCH;
    }

    /** Kiểm tra bước lấy OAuth2 token (luôn lấy token mới để xác minh credentials hiện tại). */
    public TokenCheck verifyToken() {
        long t0 = System.currentTimeMillis();
        getOAuthToken(true);
        return new TokenCheck(true, System.currentTimeMillis() - t0, lastExpiresIn);
    }

    private synchronized String getOAuthToken(boolean forceRefresh) {
        if (!forceRefresh && cachedToken != null && Instant.now().isBefore(cachedTokenExpiry)) {
            return cachedToken;
        }
        String tokenUrl = require(auth.tokenUrl(), "factory-api.auth.token-url").trim();
        String clientId = require(auth.clientId(), "factory-api.auth.client-id").trim();
        String clientSecret = require(auth.clientSecret(), "factory-api.auth.client-secret").trim();
        ClientAuthMethod method = auth.clientAuthMethod() == null ? ClientAuthMethod.BODY : auth.clientAuthMethod();

        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        if (method == ClientAuthMethod.BODY) {
            form.add("client_id", clientId);
            form.add("client_secret", clientSecret);
        }
        if (StringUtils.hasText(auth.scope())) {
            form.add("scope", auth.scope().trim());
        }
        if (StringUtils.hasText(auth.resource())) {
            form.add("resource", auth.resource().trim());
        }
        if (StringUtils.hasText(auth.audience())) {
            form.add("audience", auth.audience().trim());
        }

        log.info("[FactoryAPI] Requesting OAuth2 token from {} (method={})", tokenUrl, method);
        RestClient.RequestBodySpec req = tokenClient.post()
                .uri(tokenUrl)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON);
        if (method == ClientAuthMethod.BASIC) {
            req = req.header(HttpHeaders.AUTHORIZATION, "Basic " + base64(clientId + ":" + clientSecret));
        }

        String raw = req.body(form)
                .retrieve()
                .onStatus(HttpStatusCode::isError, (r, res) -> {
                    String errBody = StreamUtils.copyToString(res.getBody(), StandardCharsets.UTF_8);
                    throw parseTokenError(res.getStatusCode().value(), errBody);
                })
                .body(String.class);

        Map<?, ?> body;
        try {
            body = mapper.readValue(raw == null ? "" : raw, Map.class);
        } catch (Exception e) {
            throw new FaAuthException(502, "invalid_json",
                    "OAuth2 Token URL không trả về JSON hợp lệ (kiểm tra lại token-url)", raw);
        }
        if (body == null || body.get("access_token") == null || body.get("access_token").toString().isBlank()) {
            throw new FaAuthException(502, "missing_token",
                    "OAuth2 response không có trường access_token", raw);
        }

        long expiresIn = parseExpiresIn(body.get("expires_in"));
        cachedToken = body.get("access_token").toString();
        lastExpiresIn = expiresIn;
        cachedTokenExpiry = Instant.now().plusSeconds(Math.max(30, expiresIn - EXPIRY_SAFETY_SECONDS));
        return cachedToken;
    }

    private FaAuthException parseTokenError(int status, String errBody) {
        String code = null;
        String desc = null;
        try {
            JsonNode n = mapper.readTree(errBody);
            if (n.hasNonNull("error")) code = n.get("error").asText();
            if (n.hasNonNull("error_description")) desc = n.get("error_description").asText();
            else if (n.hasNonNull("message")) desc = n.get("message").asText();
        } catch (Exception ignored) {
            /* không phải JSON */
        }
        String summary = (code != null ? code + ": " : "")
                + (desc != null ? desc : (errBody == null || errBody.isBlank() ? "HTTP " + status : errBody));
        if (summary.length() > 500) summary = summary.substring(0, 500) + "...";
        log.warn("[FactoryAPI] OAuth2 token error {}: {}", status, summary);
        return new FaAuthException(status, code, "Lỗi lấy OAuth2 token (" + status + "): " + summary, errBody);
    }

    static long parseExpiresIn(Object val) {
        if (val instanceof Number n) return n.longValue();
        if (val != null) {
            try {
                return Long.parseLong(val.toString().trim());
            } catch (NumberFormatException ignored) {
                /* fallback */
            }
        }
        return 300;
    }

    private static String base64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String require(String value, String key) {
        if (!StringUtils.hasText(value)) {
            throw new FaConfigException("Thiếu cấu hình: " + key + " (config/factory-api.properties)");
        }
        return value;
    }
}
