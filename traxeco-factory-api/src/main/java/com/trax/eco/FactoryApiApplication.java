package com.trax.eco;

import java.security.Security;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import com.trax.eco.factoryapi.config.FactoryApiProperties;

/**
 * adidas Factory (Tech Doc) API module — Port 8210.
 * Gateway 8200 chuyển tiếp /api/factory-api/** sang đây (services-registry.json).
 */
@SpringBootApplication(scanBasePackages = "com.trax.eco")
@EnableConfigurationProperties(FactoryApiProperties.class)
public class FactoryApiApplication {

    public static void main(String[] args) {
        Security.setProperty("jdk.tls.disabledAlgorithms", "");
        System.setProperty("spring.jpa.hibernate.ddl-auto", "none");
        SpringApplication.run(FactoryApiApplication.class, args);
    }
}
