package com.demo.trade_portfolio.consumer;

import com.demo.trade_portfolio.entity.PositionEntity;
import com.demo.trade_portfolio.entity.TradeEntity;
import com.demo.trade_portfolio.model.kafka.TradeEvent;
import com.demo.trade_portfolio.repository.TradeRepository;
import com.demo.trade_portfolio.service.PositionService;
import com.demo.trade_portfolio.service.RedisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Listens to trades.raw topic and:
 * 1. Persists trade to PostgreSQL — primary key violation catches duplicates
 * 2. Updates position in PostgreSQL
 * 3. Updates position cache in Redis
 * 4. Invalidates portfolio cache in Redis
 */
@Service
public class TradeConsumer {

    private static final Logger log = LoggerFactory.getLogger(TradeConsumer.class);

    private final TradeRepository tradeRepository;
    private final PositionService positionService;
    private final RedisService redisService;

    public TradeConsumer(TradeRepository tradeRepository,
                         PositionService positionService,
                         RedisService redisService) {
        this.tradeRepository = tradeRepository;
        this.positionService  = positionService;
        this.redisService     = redisService;
    }

    @KafkaListener(topics = "${app.kafka.topics.trades-raw}", groupId = "trading-group")
    @Transactional
    public void consume(TradeEvent event) {
        log.info("Trade received | tradeId={} account={} symbol={} side={} qty={}",
                event.getTradeId(), event.getAccountId(),
                event.getSymbol(), event.getSide(), event.getQuantity());

        // try {
        //     System.out.println(">>> SLEEPING - kill me now to test redelivery");
        //     Thread.sleep(15000); // 15 second window to kill the app
        // } catch (InterruptedException e) {
        //     Thread.currentThread().interrupt();
        // }

        // Step 1: Persist trade to PostgreSQL — primary key (trade_id) constraint
        // catches duplicates. Kafka at-least-once delivery can redeliver a message;
        // a second insert of the same tradeId will throw DataIntegrityViolationException.
        TradeEntity trade = new TradeEntity();
        trade.setTradeId(event.getTradeId());
        trade.setAccountId(event.getAccountId());
        trade.setSymbol(event.getSymbol());
        trade.setSide(event.getSide());
        trade.setQuantity(event.getQuantity());
        trade.setPrice(event.getPrice());
        trade.setStatus("PENDING");
        trade.setCreatedAt(LocalDateTime.now());
        try {
            tradeRepository.save(trade);
        } catch (DataIntegrityViolationException e) {
            log.warn("Duplicate trade ignored | tradeId={}", event.getTradeId());
            return;
        }

        // Step 2: Update position in PostgreSQL.
        // For SELL: PositionService acquires a PESSIMISTIC_WRITE (SELECT FOR UPDATE)
        // row lock on the position. This is the critical fix for the SELL race condition —
        // validation and deduction are atomic within this @Transactional boundary.
        // If two concurrent SELLs arrive, one will block at the lock; after the first
        // commits, the second sees the reduced quantity and rejects if insufficient.
        // For BUY: checks the position limit to catch duplicate BUYs that slipped
        // through without a clientOrderId.
        PositionEntity updatedPos;
        try {
            updatedPos = positionService.updatePosition(
                    event.getAccountId(), event.getSymbol(),
                    event.getSide(), event.getQuantity(), event.getPrice());
        } catch (IllegalArgumentException e) {
            // SELL insufficient position or BUY limit exceeded — record as REJECTED
            // and stop processing. The @Transactional will still commit the REJECTED
            // trade record so there is a full audit trail.
            trade.setStatus("REJECTED");
            trade.setRejectReason(e.getMessage());
            tradeRepository.save(trade);
            log.warn("Trade rejected | tradeId={} reason={}", event.getTradeId(), e.getMessage());
            return;
        }

        // Step 3: Mark trade as ACCEPTED now that position update succeeded
        trade.setStatus("ACCEPTED");
        tradeRepository.save(trade);

        // Step 4: Update position cache in Redis
        redisService.savePosition(
                event.getAccountId(),
                event.getSymbol(),
                updatedPos.getNetQuantity(),
                updatedPos.getAvgCost().toPlainString(),
                updatedPos.getLastUpdated().toString());

        // Step 5: Update symbol tracking sets in Redis
        if (updatedPos.getNetQuantity() > 0) {
            redisService.addAccountSymbol(event.getAccountId(), event.getSymbol());
            redisService.addSymbolHolder(event.getSymbol(), event.getAccountId());
        } else {
            // Position fully closed — remove from tracking sets
            redisService.removeAccountSymbol(event.getAccountId(), event.getSymbol());
            redisService.removeSymbolHolder(event.getSymbol(), event.getAccountId());
        }

        // Step 6: Invalidate cached portfolio so next request recomputes fresh
        redisService.invalidatePortfolio(event.getAccountId());

        log.info("Trade processed | tradeId={} newQty={}", event.getTradeId(), updatedPos.getNetQuantity());
    }
}
