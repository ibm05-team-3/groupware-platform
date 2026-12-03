package com.goodlifecoder.groupware;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * [클래스] PayrollApplication — 급여 서비스의 독립 실행 진입점.
 * 호출하는 쪽: Gradle bootRun 또는 실행 JAR / 호출하는 대상: Spring Boot 자동 설정과 하위 패키지.
 * Config 설정을 읽고 DB 연결, Eureka 등록, JWT 검증 필터, Actuator를 구성한다.
 */
@SpringBootApplication
public class PayrollApplication {

    /** 실행 인자 → Spring 환경 → 급여 서비스 컨텍스트. 설정·DB 연결 오류는 기동 실패로 드러난다. */
    public static void main(String[] args) {
        SpringApplication.run(PayrollApplication.class, args);
    }
}
