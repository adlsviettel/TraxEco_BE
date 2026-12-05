package com.trax.eco.factoryapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.factoryapi.client.FaUpstreamException;
import com.trax.eco.factoryapi.client.FactoryApiClient;
import com.trax.eco.factoryapi.client.FactoryApiClient.TechSpecQuery;
import com.trax.eco.factoryapi.client.FactoryApiClient.TechSpecsResponse;
import com.trax.eco.factoryapi.config.FactoryApiProperties;
import com.trax.eco.factoryapi.repository.FaSyncRepository;
import com.trax.eco.factoryapi.repository.FaTechSpecRepository;

/** Tự thử lại khi adidas lỗi tạm thời 502/503/504; lỗi khác thì dừng ngay. */
class FaSyncServiceRetryTest {

    private FactoryApiClient client;
    private FaSyncService service;
    private final TechSpecQuery query = new TechSpecQuery(null, null, "2026-01-01T00:00:00Z", "2026-01-02T00:00:00Z", 100, 0);
    private final TechSpecsResponse ok = new TechSpecsResponse("GET", "https://x/tech-specs", 200, 10, null);

    @BeforeEach
    void setUp() {
        client = mock(FactoryApiClient.class);
        service = new FaSyncService(client, new TechSpecNormalizer(), mock(FaTechSpecRepository.class),
                mock(FaSyncRepository.class), mock(FactoryApiProperties.class), mock(FaImageStorageService.class),
                new ObjectMapper(), mock(PlatformTransactionManager.class));
        service.retryBaseDelayMs = 1;
    }

    @Test
    void retriesTransient503ThenSucceeds() {
        when(client.getTechSpecsTraced(any()))
                .thenThrow(new FaUpstreamException(503, "External Dependency Failed"))
                .thenThrow(new FaUpstreamException(502, "Bad Gateway"))
                .thenReturn(ok);
        assertThat(service.fetchPageWithRetry(query, 1L)).isSameAs(ok);
        verify(client, times(3)).getTechSpecsTraced(any());
    }

    @Test
    void givesUpAfterThreeAttempts() {
        when(client.getTechSpecsTraced(any())).thenThrow(new FaUpstreamException(504, "timeout"));
        assertThatThrownBy(() -> service.fetchPageWithRetry(query, 1L))
                .isInstanceOf(FaUpstreamException.class);
        verify(client, times(3)).getTechSpecsTraced(any());
    }

    @Test
    void doesNotRetryClientErrors() {
        when(client.getTechSpecsTraced(any())).thenThrow(new FaUpstreamException(403, "Forbidden"));
        assertThatThrownBy(() -> service.fetchPageWithRetry(query, 1L))
                .isInstanceOf(FaUpstreamException.class);
        verify(client, times(1)).getTechSpecsTraced(any());
    }
}
