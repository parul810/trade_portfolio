package com.demo.trade_portfolio.producer;

import com.demo.trade_portfolio.model.kafka.PriceEvent;
import com.demo.trade_portfolio.service.RedisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Fetches the previous day's price for each supported symbol from Massive.com
 * and publishes a PriceEvent to Kafka topic: prices.live
 */
@Service
public class PriceProducer {

    private static final Logger log = LoggerFactory.getLogger(PriceProducer.class);

    @Value("${app.kafka.topics.prices-live}")
    private String topic;

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final RestTemplate restTemplate;
    private final RedisService redisService;

    @Value("${massive.api.key}")
    private String apiKey;

    @Value("${massive.api.base-url}")
    private String baseUrl;

    @Value("${app.supported-symbols}")
    private List<String> supportedSymbols;

    public PriceProducer(KafkaTemplate<String, Object> kafkaTemplate,
                         RestTemplate restTemplate,
                         RedisService redisService) {
        this.kafkaTemplate = kafkaTemplate;
        this.restTemplate  = restTemplate;
        this.redisService  = redisService;
    }

    public void fetchAndPublishAll() {
        log.info("Price fetch started for {} symbols", supportedSymbols.size());

        for (String symbol : supportedSymbols) {
            try {
                fetchAndPublish(symbol);
                // Delay to accomodate API rate limit (5 req/min on free tier)
                Thread.sleep(12_000);
            } catch (Exception e) {
                log.error("Failed to fetch price for symbol={} reason={}", symbol, e.getMessage()); 
            }
        }
    }

    private void fetchAndPublish(String symbol) {
        String url = baseUrl + "/v2/aggs/ticker/" + symbol + "/prev?apiKey=" + apiKey;

        Map response = restTemplate.getForObject(url, Map.class);
        if (response == null || !response.containsKey("results")) {
            log.warn("No results from Massive.com for symbol={}", symbol);
            return;
        }

        List<Map<String, Object>> results = (List<Map<String, Object>>) response.get("results");
        if (results.isEmpty()) return;

        Map<String, Object> r = results.get(0);

        // Read previous close from Redis (set during last run)
        Map<Object, Object> existing = redisService.getPrice(symbol);
        BigDecimal prevClose = existing.isEmpty() ? BigDecimal.ZERO
                : new BigDecimal((String) existing.getOrDefault("price", "0"));

        PriceEvent event = new PriceEvent(
                symbol,
                toBigDecimal(r.get("c")),   // close
                toBigDecimal(r.get("o")),   // open
                toBigDecimal(r.get("h")),   // high
                toBigDecimal(r.get("l")),   // low
                prevClose,
                Instant.now().toString(),
                "massive.com"
        );

        kafkaTemplate.send(topic, symbol, event);
        log.info("Price published | symbol={} price={}", symbol, event.getPrice());
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return BigDecimal.ZERO;
    }
}
