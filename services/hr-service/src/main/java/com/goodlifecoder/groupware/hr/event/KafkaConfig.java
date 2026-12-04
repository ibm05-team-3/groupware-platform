package com.goodlifecoder.groupware.hr.event;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/** Kafka 메시지 형식: 키 = tenant_id 문자열, 값 = proto 바이트 (Boot 기본값은 값도 문자열이라 바꾼다) */
@Configuration
public class KafkaConfig {

    @Bean
    DefaultKafkaProducerFactoryCustomizer protobufValueSerializer() {
        return factory -> factory.updateConfigs(Map.of(
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class));
    }
}
