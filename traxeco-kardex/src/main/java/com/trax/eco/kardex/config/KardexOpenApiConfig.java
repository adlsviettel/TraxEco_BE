package com.trax.eco.kardex.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class KardexOpenApiConfig {

    public static final String API_KEY_SCHEME = "apiKeyAuth";

    @Bean
    @Primary
    public OpenAPI kardexOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("TraxEco Kardex PowerPick API")
                        .description("Overview reports (Inbound, Pick, Inventory) from PowerPick DB via Linked Server 192.168.1.248")
                        .version("1.0.0")
                        .contact(new Contact().name("TraxEco Team")))
                .addSecurityItem(new SecurityRequirement().addList(API_KEY_SCHEME))
                .components(new Components()
                        .addSecuritySchemes(API_KEY_SCHEME,
                                new SecurityScheme()
                                        .name("X-API-KEY")
                                        .type(SecurityScheme.Type.APIKEY)
                                        .in(SecurityScheme.In.HEADER)
                                        .description("Shared Integration API Key (X-API-KEY)")));
    }
}
