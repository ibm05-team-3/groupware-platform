package com.goodlifecoder.groupware.hr;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling // 퇴사 보관 기간 정리 배치 (EmployeeRetentionJob), Kafka outbox 보내기 (OutboxRelay)
public class HrServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(HrServiceApplication.class, args);
    }
}
