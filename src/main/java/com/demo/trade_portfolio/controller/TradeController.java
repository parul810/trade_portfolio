package com.demo.trade_portfolio.controller;

import com.demo.trade_portfolio.model.kafka.TradeEvent;
import com.demo.trade_portfolio.producer.TradeEventProducer;
import com.demo.trade_portfolio.service.RedisService;
import com.demo.trade_portfolio.service.TradeValidationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/trades")
public class TradeController {

    private final TradeValidationService validationService;
    private final TradeEventProducer tradeEventProducer;
    private final RedisService redisService;

    public TradeController(TradeValidationService validationService,
                           TradeEventProducer tradeEventProducer,
                           RedisService redisService) {
        this.validationService  = validationService;
        this.tradeEventProducer = tradeEventProducer;
        this.redisService       = redisService;
    }

    @PostMapping
    public ResponseEntity<Map<String, String>> submitTrade(@Valid @RequestBody TradeRequest request) {
        try {
            // Validate symbol and quantity
            validationService.validateSymbol(request.getSymbol());
            validationService.validateQuantity(request.getQuantity());

            // Get current price from Redis (0 if price feed not yet populated)
            Map<Object, Object> priceData = redisService.getPrice(request.getSymbol());
            BigDecimal price = priceData.isEmpty() ? BigDecimal.ZERO
                    : new BigDecimal((String) priceData.get("price"));

            // Build and publish trade event to Kafka
            TradeEvent event = new TradeEvent(
                    UUID.randomUUID().toString(),
                    request.getAccountId(),
                    request.getSymbol(),
                    request.getSide().toUpperCase(),
                    request.getQuantity(),
                    price,
                    Instant.now().toString()
            );

            tradeEventProducer.publish(event);

            return ResponseEntity.accepted().body(Map.of(
                    "tradeId", event.getTradeId(),
                    "status", "ACCEPTED",
                    "message", "Trade submitted for processing"
            ));

        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of(
                    "tradeId", "null",
                    "status", "REJECTED",
                    "message", e.getMessage()
            ));
        }
    }

    // Request DTO
    public static class TradeRequest {
        @NotBlank(message = "accountId is required")
        private String accountId;

        @NotBlank(message = "symbol is required")
        private String symbol;

        @NotBlank(message = "side is required (BUY or SELL)")
        private String side;

        @Positive(message = "quantity must be greater than 0")
        private int quantity;

        public String getAccountId()      { return accountId; }
        public void setAccountId(String v){ this.accountId = v; }

        public String getSymbol()         { return symbol; }
        public void setSymbol(String v)   { this.symbol = v; }

        public String getSide()           { return side; }
        public void setSide(String v)     { this.side = v; }

        public int getQuantity()          { return quantity; }
        public void setQuantity(int v)    { this.quantity = v; }
    }
}
