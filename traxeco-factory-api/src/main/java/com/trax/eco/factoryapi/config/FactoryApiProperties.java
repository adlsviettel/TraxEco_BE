package com.trax.eco.factoryapi.config;

import java.time.Duration;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "factory-api")
public record FactoryApiProperties(
        @DefaultValue("http://localhost:4010") String baseUrl,
        @DefaultValue("V1") String acceptVersion,
        @DefaultValue("REPEAT") ArrayParamStyle arrayParamStyle,
        @DefaultValue("10s") Duration connectTimeout,
        @DefaultValue("120s") Duration readTimeout,
        @DefaultValue("false") boolean allowDispatch,
        Map<String, String> extraHeaders,
        @DefaultValue Auth auth,
        @DefaultValue Sync sync,
        @DefaultValue Image image) {

    public FactoryApiProperties {
        extraHeaders = extraHeaders == null ? Map.of() : Map.copyOf(extraHeaders);
    }

    public enum ArrayParamStyle { REPEAT, BRACKETS }

    public enum AuthType { NONE, API_KEY, BEARER, BASIC, OAUTH2_CLIENT_CREDENTIALS }

    /** Cách gửi client_id + client_secret tới OAuth2 Token URL: trong form BODY (mặc định, Azure AD) hoặc header BASIC. */
    public enum ClientAuthMethod { BODY, BASIC }

    public record Auth(
            @DefaultValue("NONE") AuthType type,
            @DefaultValue("x-api-key") String apiKeyHeader,
            String apiKey,
            String bearerToken,
            String username,
            String password,
            String tokenUrl,
            String clientId,
            String clientSecret,
            String scope,
            String resource,
            String audience,
            @DefaultValue("BODY") ClientAuthMethod clientAuthMethod) {
    }

    public record Sync(
            @DefaultValue("05:00") String defaultTimes,
            @DefaultValue("48") int defaultWindowHours,
            @DefaultValue("100") int defaultPageSize,
            @DefaultValue("Asia/Ho_Chi_Minh") String zone) {
    }

    public record Image(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("http://192.168.1.248/techpack_upload.php") String uploadUrl,
            @DefaultValue("http://192.168.1.248/TechPackImg") String publicBaseUrl,
            @DefaultValue("/TechPackImg") String publicPrefix,
            @DefaultValue("10s") Duration timeout) {
    }

    public boolean isMock() {
        String u = baseUrl == null ? "" : baseUrl.toLowerCase();
        return u.contains("://localhost") || u.contains("://127.0.0.1");
    }
}
