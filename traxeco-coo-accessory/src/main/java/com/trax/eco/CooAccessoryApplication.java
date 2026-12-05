package com.trax.eco;

import java.security.Security;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "com.trax.eco")
@EnableScheduling
public class CooAccessoryApplication {

    public static void main(String[] args) {
        Security.setProperty("jdk.tls.disabledAlgorithms", "");
        System.setProperty("spring.jpa.hibernate.ddl-auto", "none");
        SpringApplication.run(CooAccessoryApplication.class, args);
    }
}
