package com.demo.trade_portfolio.service;

import com.demo.trade_portfolio.entity.PositionEntity;
import com.demo.trade_portfolio.repository.PositionRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/**
 * Handles position UPSERT in PostgreSQL.
 * BUY  → increases net quantity and recalculates average cost
 * SELL → decreases net quantity (avg cost unchanged)
 */
@Service
public class PositionService {

    private final PositionRepository positionRepository;
    private final EntityManager entityManager;

    public PositionService(PositionRepository positionRepository,
                           EntityManager entityManager) {
        this.positionRepository = positionRepository;
        this.entityManager      = entityManager;
    }

    public PositionEntity updatePosition(String accountId, String symbol,
                                         String side, int quantity, BigDecimal price) {

            if ("SELL".equals(side)) {
                        return processSell(accountId, symbol, quantity);
                    } else {
                        return processBuy(accountId, symbol, quantity, price);
                    }
    }

    private PositionEntity processBuy(String accountId, String symbol,
                                       int quantity, BigDecimal price) {
        
        PositionEntity pos = positionRepository
                .findByAccountIdAndSymbol(accountId, symbol)
                .orElseGet(() -> {
                    PositionEntity newPos = new PositionEntity();
                    newPos.setAccountId(accountId);
                    newPos.setSymbol(symbol);
                    newPos.setNetQuantity(0);
                    newPos.setAvgCost(BigDecimal.ZERO);
                    return newPos;
                });

        int newTotalQty = pos.getNetQuantity() + quantity;
        // Weighted average: (oldQty * oldAvg + newQty * newPrice) / totalQty
        BigDecimal newAvgCost = (pos.getAvgCost().multiply(BigDecimal.valueOf(quantity))
                .add(price.multiply(BigDecimal.valueOf(quantity))))
                .divide(BigDecimal.valueOf(newTotalQty), 4, RoundingMode.HALF_UP);

        pos.setNetQuantity(newTotalQty);
        pos.setAvgCost(newAvgCost);
        pos.setLastUpdated(LocalDateTime.now());
        return positionRepository.save(pos);
    }

    private PositionEntity processSell(String accountId, String symbol, int quantity) {

        // PESSIMISTIC_WRITE = SELECT FOR UPDATE in SQL.
        // Acquires an exclusive row lock — any other transaction trying to lock
        // the same row will BLOCK here until this transaction commits or rolls back.
        // Two concurrent SELLs for the same account+symbol cannot both read
        // the same quantity — one waits, then sees the already-reduced quantity.
        PositionEntity.PositionId id = new PositionEntity.PositionId();
        id.setAccountId(accountId);
        id.setSymbol(symbol);

        PositionEntity pos = entityManager.find(
                PositionEntity.class, id, LockModeType.PESSIMISTIC_WRITE);

        if (pos == null) {
            throw new IllegalArgumentException(
                    "No position held for symbol: " + symbol + " on account: " + accountId);
        }

        if (pos.getNetQuantity() < quantity) {
            throw new IllegalArgumentException(
                    "Insufficient position for SELL. Held: " + pos.getNetQuantity() +
                    ", Requested: " + quantity + ", Symbol: " + symbol);
        }

        pos.setNetQuantity(pos.getNetQuantity() - quantity);
        pos.setLastUpdated(LocalDateTime.now());
        return positionRepository.save(pos);
    }
}
