package com.goodlifecoder.groupware;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 전자결재 서비스(approval-service) Spring Boot 진입점.
 *
 * @author 문경완
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ApprovalApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApprovalApplication.class, args);
    }
}