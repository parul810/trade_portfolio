package com.demo.trade_portfolio.consumer;

import com.demo.trade_portfolio.model.kafka.PriceEvent;
import com.demo.trade_portfolio.service.RedisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Set;

/**
 * Listens to prices.live topic and:
 * 1. Stores latest price data in Redis (TTL 2 hours)
 * 2. Invalidates portfolio cache for all accounts holding that symbol
 */
@Service
public class PriceConsumer {

    private static final Logger log = LoggerFactory.getLogger(PriceConsumer.class);

    private final RedisService redisService;

    public PriceConsumer(RedisService redisService) {
        this.redisService = redisService;
    }

    @KafkaListener(topics = "${app.kafka.topics.prices-live}", groupId = "price-consumer-group", concurrency = "2")
    public void consume(PriceEvent event) {

        // Step 1: Save price to Redis
        redisService.savePrice(event.getSymbol(), Map.of(
                "price",     event.getPrice().toPlainString(),
                "open",      event.getOpen().toPlainString(),
                "high",      event.getHigh().toPlainString(),
                "low",       event.getLow().toPlainString(),
                "prevClose", event.getPrevClose().toPlainString(),
                "timestamp", event.getTimestamp(),
                "source",    event.getSource()
        ));

        // Step 2: Invalidate portfolio cache for all accounts holding this symbol
        Set<String> holders = redisService.getSymbolHolders(event.getSymbol());
        if (holders != null) {
            holders.forEach(redisService::invalidatePortfolio);
        }

        log.info("Price updated | symbol={} price={} invalidated {} portfolio caches",
                event.getSymbol(), event.getPrice(),
                holders != null ? holders.size() : 0);
    }
}
