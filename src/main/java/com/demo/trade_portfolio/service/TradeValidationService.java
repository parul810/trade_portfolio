package com.demo.trade_portfolio.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Validates incoming trade requests before they enter Kafka.
 */
@Service
public class TradeValidationService {

    @Value("${app.supported-symbols}")
    private List<String> supportedSymbols;

    public void validateSymbol(String symbol) {
        if (!supportedSymbols.contains(symbol)) {
            throw new IllegalArgumentException("Unsupported symbol: " + symbol +
                    ". Supported: " + supportedSymbols);
        }
    }

    public void validateQuantity(int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than 0");
        }
    }
}
