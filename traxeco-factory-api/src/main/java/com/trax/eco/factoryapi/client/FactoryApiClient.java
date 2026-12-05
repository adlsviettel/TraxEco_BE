package com.trax.eco.factoryapi.client;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.databind.JsonNode;
import com.trax.eco.factoryapi.config.FactoryApiProperties;
import com.trax.eco.factoryapi.config.FactoryApiProperties.ArrayParamStyle;
import com.trax.eco.factoryapi.config.FactoryApiProperties.AuthType;

/** HTTP client gọi adidas Factory API (swagger v1.1.1). Tự refresh token & retry 1 lần nếu gặp 401. */
@Component
public class FactoryApiClient {

    private static final Logger log = LoggerFactory.getLogger(FactoryApiClient.class);

    private final FactoryApiProperties props;
    private final FaAuthHeaderProvider auth;
    private final RestClient restClient;

    public FactoryApiClient(FactoryApiProperties props, FaAuthHeaderProvider auth) {
        this.props = props;
        this.auth = auth;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(props.connectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(props.readTimeout());
        RestClient.Builder b = RestClient.builder().requestFactory(factory);
        if (StringUtils.hasText(props.acceptVersion())) {
            b.defaultHeader("Accept-Version", props.acceptVersion().trim());
        }
        this.restClient = b.build();
    }

    /** Xây dựng URI cho GET /tech-specs (dùng chung cho cả gọi API và ghi trace). */
    public URI buildTechSpecsUri(TechSpecQuery q) {
        UriComponentsBuilder uri = base().path("/tech-specs");
        addArray(uri, "recipeId", q.recipeIds());
        addArray(uri, "poNumber", q.poNumbers());
        if (StringUtils.hasText(q.createdAtStart())) uri.queryParam("createdAtStart", q.createdAtStart());
        if (StringUtils.hasText(q.createdAtEnd())) uri.queryParam("createdAtEnd", q.createdAtEnd());
        if (q.limit() != null) uri.queryParam("limit", q.limit());
        if (q.offset() != null) uri.queryParam("offset", q.offset());
        return uri.encode().build().toUri();
    }

    /** Header mô phỏng (đã ẩn secret/token) để ghi trace phục vụ dev kiểm tra. */
    public Map<String, String> safeRequestHeaders() {
        Map<String, String> h = new java.util.LinkedHashMap<>();
        h.put("Accept", "application/hal+json");
        if (StringUtils.hasText(props.acceptVersion())) {
            h.put("Accept-Version", props.acceptVersion().trim());
        }
        if (auth.type() == AuthType.OAUTH2_CLIENT_CREDENTIALS || auth.type() == AuthType.BEARER) {
            h.put("Authorization", "Bearer ***");
        } else if (auth.type() == AuthType.BASIC) {
            h.put("Authorization", "Basic ***");
        } else if (auth.type() == AuthType.API_KEY) {
            h.put(props.auth().apiKeyHeader(), "***");
        }
        for (String k : props.extraHeaders().keySet()) {
            h.put(k, "***");
        }
        return h;
    }

    /** GET /tech-specs */
    public JsonNode getTechSpecs(TechSpecQuery q) {
        return getTechSpecsTraced(q).body();
    }

    /** GET /tech-specs kèm đầy đủ thông tin trace (URL, HTTP status, latency). */
    public TechSpecsResponse getTechSpecsTraced(TechSpecQuery q) {
        URI target = buildTechSpecsUri(q);
        return withOAuthRetry(() -> {
            long t0 = System.currentTimeMillis();
            log.info("[FactoryAPI] GET {}", target);
            ResponseEntity<JsonNode> entity = restClient.get()
                    .uri(target)
                    .headers(auth::apply)
                    .accept(MediaType.valueOf("application/hal+json"))
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        throw toUpstream(res.getStatusCode().value(),
                                StreamUtils.copyToString(res.getBody(), StandardCharsets.UTF_8));
                    })
                    .toEntity(JsonNode.class);
            long ms = System.currentTimeMillis() - t0;
            JsonNode body = entity.getBody();
            int total = body == null ? -1 : body.path("totalCount").asInt(-1);
            log.info("[FactoryAPI] <- HTTP {} ({}ms, totalCount={})", entity.getStatusCode().value(), ms, total);
            return new TechSpecsResponse("GET", target.toString(), entity.getStatusCode().value(), ms, body);
        });
    }

    /** GET /tech-docs/{poNumber} -> ZIP */
    public BinaryFile getTechDocZip(String poNumber, Boolean onlyP8N, Boolean dispatch) {
        UriComponentsBuilder uri = base().path("/tech-docs/{poNumber}");
        if (onlyP8N != null) uri.queryParam("onlyP8N", onlyP8N);
        if (dispatch != null) uri.queryParam("dispatch", dispatch);
        URI target = uri.encode().buildAndExpand(Map.of("poNumber", poNumber)).toUri();
        return download(target, MediaType.valueOf("application/zip"), "TechDoc_" + poNumber + ".zip");
    }

    /** GET /p8n-docs/{recipeId} -> PDF */
    public BinaryFile getP8nPdf(String recipeId) {
        URI target = base().path("/p8n-docs/{recipeId}").encode()
                .buildAndExpand(Map.of("recipeId", recipeId)).toUri();
        return download(target, MediaType.APPLICATION_PDF, "P8N_" + recipeId + ".pdf");
    }

    private BinaryFile download(URI target, MediaType expected, String fallbackName) {
        return withOAuthRetry(() -> {
            log.info("[FactoryAPI] GET {}", target);
            ResponseEntity<byte[]> res = restClient.get()
                    .uri(target)
                    .headers(auth::apply)
                    .accept(expected)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, r) -> {
                        throw toUpstream(r.getStatusCode().value(),
                                StreamUtils.copyToString(r.getBody(), StandardCharsets.UTF_8));
                    })
                    .toEntity(byte[].class);
            HttpHeaders h = res.getHeaders();
            String filename = fallbackName;
            ContentDisposition cd = h.getContentDisposition();
            if (StringUtils.hasText(cd.getFilename())) {
                filename = cd.getFilename();
            }
            MediaType type = h.getContentType() != null ? h.getContentType() : expected;
            byte[] body = res.getBody() != null ? res.getBody() : new byte[0];
            return new BinaryFile(body, type, filename);
        });
    }

    private <T> T withOAuthRetry(Supplier<T> call) {
        try {
            return call.get();
        } catch (FaUpstreamException e) {
            if (e.getStatus() == 401 && auth.type() == AuthType.OAUTH2_CLIENT_CREDENTIALS) {
                log.info("[FactoryAPI] Received 401 — refreshing OAuth2 token and retrying once");
                auth.invalidateToken();
                return call.get();
            }
            throw e;
        }
    }

    private UriComponentsBuilder base() {
        return UriComponentsBuilder.fromUriString(props.baseUrl().trim().replaceAll("/+$", ""));
    }

    private void addArray(UriComponentsBuilder uri, String name, List<String> values) {
        if (values == null || values.isEmpty()) return;
        String key = props.arrayParamStyle() == ArrayParamStyle.BRACKETS ? name + "[]" : name;
        for (String v : values) uri.queryParam(key, v);
    }

    private FaUpstreamException toUpstream(int status, String body) {
        if (status == 401) auth.invalidateToken();
        log.warn("[FactoryAPI] error {}: {}", status, body == null ? "" : body.substring(0, Math.min(500, body.length())));
        return new FaUpstreamException(status, body);
    }

    public record TechSpecQuery(List<String> recipeIds, List<String> poNumbers, String createdAtStart,
            String createdAtEnd, Integer limit, Integer offset) {
    }

    public record TechSpecsResponse(String method, String url, int status, long latencyMs, JsonNode body) {
    }

    public record BinaryFile(byte[] data, MediaType contentType, String filename) {
    }
}
