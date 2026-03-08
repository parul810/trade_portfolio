package com.demo.trade_portfolio.controller;

import com.demo.trade_portfolio.entity.PositionEntity;
import com.demo.trade_portfolio.repository.PositionRepository;
import com.demo.trade_portfolio.service.RedisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/positions")
public class PositionController {

    private static final Logger log = LoggerFactory.getLogger(PositionController.class);

    private final RedisService redisService;
    private final PositionRepository positionRepository;

    public PositionController(RedisService redisService, PositionRepository positionRepository) {
        this.redisService       = redisService;
        this.positionRepository = positionRepository;
    }

    // All positions for an account
    @GetMapping("/{accountId}")
    public ResponseEntity<Map<String, Map<String, Object>>> getPositions(@PathVariable String accountId) {
        // Redis path
        try {
            Set<String> symbols = redisService.getAccountSymbols(accountId);
            if (symbols != null && !symbols.isEmpty()) {
                Map<String, Map<String, Object>> positions = symbols.stream()
                        .collect(Collectors.toMap(
                                symbol -> symbol,
                                symbol -> toStringKeyMap(redisService.getPosition(accountId, symbol))
                        ));
                return ResponseEntity.ok(positions);
            }
        } catch (Exception e) {
            log.warn("PositionController: Redis unavailable for accountId={}, falling back to DB", accountId);
        }

        // PostgreSQL fallback
        List<PositionEntity> rows = positionRepository.findByAccountId(accountId);
        if (rows.isEmpty()) {
            return ResponseEntity.ok(Map.of());
        }
        Map<String, Map<String, Object>> positions = rows.stream()
                .collect(Collectors.toMap(
                        PositionEntity::getSymbol,
                        p -> {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("netQuantity", String.valueOf(p.getNetQuantity()));
                            m.put("avgCost", p.getAvgCost().toPlainString());
                            m.put("dataSource", "database");
                            return m;
                        }
                ));
        return ResponseEntity.ok(positions);
    }

    // Single position for account + symbol
    @GetMapping("/{accountId}/{symbol}")
    public ResponseEntity<Map<String, Object>> getPosition(@PathVariable String accountId,
                                                           @PathVariable String symbol) {
        // Redis path
        try {
            Map<Object, Object> position = redisService.getPosition(accountId, symbol);
            if (!position.isEmpty()) {
                return ResponseEntity.ok(toStringKeyMap(position));
            }
        } catch (Exception e) {
            log.warn("PositionController: Redis unavailable for accountId={} symbol={}, falling back to DB",
                    accountId, symbol);
        }

        // PostgreSQL fallback
        return positionRepository.findByAccountIdAndSymbol(accountId, symbol)
                .map(p -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("netQuantity", String.valueOf(p.getNetQuantity()));
                    m.put("avgCost", p.getAvgCost().toPlainString());
                    m.put("dataSource", "database");
                    return ResponseEntity.ok(m);
                })
                .orElse(ResponseEntity.notFound().build());
    }

    private Map<String, Object> toStringKeyMap(Map<Object, Object> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((k, v) -> result.put(String.valueOf(k), v));
        return result;
    }
}
