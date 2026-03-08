package com.demo.trade_portfolio.model.rest;

import java.math.BigDecimal;

public class Position {
    private String accountId;
    private String symbol;
    private int netQuantity;
    private BigDecimal avgCost;
    private String lastUpdated;

    public String getAccountId() { return accountId; }
    public void setAccountId(String accountId) { this.accountId = accountId; }

    public String getSymbol() { return symbol; }
    public void setSymbol(String symbol) { this.symbol = symbol; }

    public int getNetQuantity() { return netQuantity; }
    public void setNetQuantity(int netQuantity) { this.netQuantity = netQuantity; }

    public BigDecimal getAvgCost() { return avgCost; }
    public void setAvgCost(BigDecimal avgCost) { this.avgCost = avgCost; }

    public String getLastUpdated() { return lastUpdated; }
    public void setLastUpdated(String lastUpdated) { this.lastUpdated = lastUpdated; }
}
