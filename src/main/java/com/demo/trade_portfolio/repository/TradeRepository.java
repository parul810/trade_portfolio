package com.demo.trade_portfolio.repository;

import com.demo.trade_portfolio.entity.TradeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TradeRepository extends JpaRepository<TradeEntity, String> {
}
