package com.demo.trade_portfolio.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.web.client.RestTemplate;

@Configuration
public class KafkaConfig {

    @Value("${app.kafka.topics.trades-raw}")
    private String tradesRawTopic;

    @Value("${app.kafka.topics.prices-live}")
    private String pricesLiveTopic;

    @Value("${app.kafka.topics.trades-dlq}")
    private String tradesDlqTopic;

    @Bean
    public NewTopic tradesRawTopic() {
        return TopicBuilder.name(tradesRawTopic)
                .partitions(2)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic pricesLiveTopic() {
        return TopicBuilder.name(pricesLiveTopic)
                .partitions(5)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic tradesDlqTopic() {
        return TopicBuilder.name(tradesDlqTopic)
                .partitions(1)
                .replicas(1)
                .build();
    }

    /**
     * On final failure (after 3 retries with 2s between each),
     * publishes the original message to trades.dlq.topic with
     * diagnostic headers (original topic, partition, offset, exception).
     */
    @Bean
    public DefaultErrorHandler tradeErrorHandler(KafkaTemplate<String, Object> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, ex) -> new TopicPartition(tradesDlqTopic, 0)
        );

        // 3 retries, 2 seconds apart — then publish to DLQ
        FixedBackOff backOff = new FixedBackOff(2000L, 3L);

        return new DefaultErrorHandler(recoverer, backOff);
    }

    /**
     * Registers the error handler on the listener container factory
     * used by all @KafkaListener methods.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, Object> kafkaListenerContainerFactory(
            ConsumerFactory<String, Object> consumerFactory,
            DefaultErrorHandler tradeErrorHandler) {

        ConcurrentKafkaListenerContainerFactory<String, Object> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(tradeErrorHandler);
        return factory;
    }

    @Bean
    public RestTemplate restTemplate() {
        return new RestTemplate();
    }
}
