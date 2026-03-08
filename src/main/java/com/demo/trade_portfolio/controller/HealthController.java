package com.demo.trade_portfolio.controller;

import com.demo.trade_portfolio.service.RedisService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/health")
public class HealthController {

    private final RedisService redisService;

    @Value("${app.supported-symbols}")
    private List<String> supportedSymbols;

    public HealthController(RedisService redisService) {
        this.redisService = redisService;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> status = new HashMap<>();
        status.put("status", "UP");
        status.put("accountsSeeded", 100);

        // Probe Redis once — guards all subsequent Redis calls
        boolean redisUp;
        try {
            redisService.getPrice("AAPL");
            redisUp = true;
            status.put("redis", "UP");
        } catch (Exception e) {
            redisUp = false;
            status.put("redis", "DOWN: " + e.getMessage());
        }
        status.put("degradedMode", !redisUp);

        // Prices — empty map when Redis is DOWN
        Map<String, Object> prices = new HashMap<>();
        if (redisUp) {
            for (String symbol : supportedSymbols) {
                Map<Object, Object> priceData = redisService.getPrice(symbol);
                if (!priceData.isEmpty()) {
                    prices.put(symbol, Map.of(
                            "price",       priceData.getOrDefault("price", "N/A"),
                            "lastUpdated", priceData.getOrDefault("timestamp", "N/A")
                    ));
                } else {
                    prices.put(symbol, "No price data yet");
                }
            }
        }
        status.put("prices", prices);

        // Seeder flag — false when Redis is DOWN
        status.put("seederCompleted", redisUp && redisService.isSeederCompleted());

        return ResponseEntity.ok(status);
    }
}
