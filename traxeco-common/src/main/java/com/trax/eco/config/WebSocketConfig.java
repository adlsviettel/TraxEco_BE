package com.trax.eco.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.support.AbstractMessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        // These are endpoints the client can subscribe to.
        config.enableSimpleBroker("/topic");
        // These are endpoints the client can send messages to.
        config.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Raw WebSocket endpoint for modern clients
        registry.addEndpoint("/ws-qc")
                .setAllowedOriginPatterns("*");

        // Fallback option
        registry.addEndpoint("/ws-qc-sockjs")
                .setAllowedOriginPatterns("*")
                .withSockJS();
    }

    /**
     * Bridges STOMP /topic/** broadcasts from child microservices (8101..8109)
     * to the Core Gateway (8200) so WebSocket clients connected to :8200 receive
     * all real-time events without changing any frontend WebSocket URL.
     */
    @Bean
    public BeanPostProcessor brokerChannelGatewayBridge(
            @Value("${server.port:8200}") int serverPort,
            @Value("${traxeco.gateway.port:8200}") int gatewayPort) {
        return new BeanPostProcessor() {
            private final HttpClient httpClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(2))
                    .build();
            private final ObjectMapper mapper = new ObjectMapper();

            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (serverPort != gatewayPort && "brokerChannel".equals(beanName) && bean instanceof AbstractMessageChannel channel) {
                    channel.addInterceptor(new ChannelInterceptor() {
                        @Override
                        public Message<?> preSend(Message<?> message, MessageChannel ch) {
                            String dest = SimpMessageHeaderAccessor.getDestination(message.getHeaders());
                            if (dest != null && dest.startsWith("/topic/")) {
                                Object rawPayload = message.getPayload();
                                String payloadText;
                                if (rawPayload instanceof byte[] bytes) {
                                    payloadText = new String(bytes, StandardCharsets.UTF_8);
                                } else if (rawPayload != null) {
                                    payloadText = rawPayload.toString();
                                } else {
                                    payloadText = "";
                                }
                                try {
                                    Map<String, String> body = new LinkedHashMap<>();
                                    body.put("destination", dest);
                                    body.put("payload", payloadText);
                                    String json = mapper.writeValueAsString(body);
                                    HttpRequest req = HttpRequest.newBuilder()
                                            .uri(URI.create("http://127.0.0.1:" + gatewayPort + "/api/internal/ws-broadcast"))
                                            .timeout(Duration.ofSeconds(2))
                                            .header("Content-Type", "application/json")
                                            .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                                            .build();
                                    httpClient.sendAsync(req, HttpResponse.BodyHandlers.discarding());
                                } catch (Exception ignored) {
                                }
                            }
                            return message;
                        }
                    });
                }
                return bean;
            }
        };
    }
}
