package com.trax.eco;

import java.security.Security;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ScanApplication {

    public static void main(String[] args) {
        // --- Fix TLS 1.0 for SQL Server 2008 ---
        Security.setProperty("jdk.tls.disabledAlgorithms", "");

        // --- Force critical JPA properties programmatically ---
        // This guarantees they take effect even if IntelliJ doesn't copy the updated yml to target/
        System.setProperty("spring.jpa.hibernate.ddl-auto", "none");

        SpringApplication.run(ScanApplication.class, args);
    }

}
