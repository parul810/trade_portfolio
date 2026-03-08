package com.demo.trade_portfolio.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * All Redis operations live here.
 * Key naming convention:
 *   price:{symbol}            — latest price data
 *   pos:{accountId}:{symbol}  — position for an account+symbol
 *   portfolio:{accountId}     — cached portfolio valuation (TTL 30s)
 *   account:symbols:{id}      — set of symbols held by an account
 *   symbol:holders:{symbol}   — set of accounts holding a symbol
 */
@Service
public class RedisService {

    private final StringRedisTemplate redis;

    // Lua script for atomic SELL validation
    // Returns: -1 if no position, 0 if insufficient, 1 if approved
    private static final String SELL_VALIDATION_LUA =
            "local current = tonumber(redis.call('HGET', KEYS[1], 'netQuantity')) " +
            "if current == nil then return -1 end " +
            "if current < tonumber(ARGV[1]) then return 0 " +
            "else return 1 end";

    public RedisService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    // --- Price ---

    public void savePrice(String symbol, Map<String, String> fields) {
        String key = "price:" + symbol;
        redis.opsForHash().putAll(key, fields);
        redis.expire(key, Duration.ofHours(2));
    }

    public Map<Object, Object> getPrice(String symbol) {
        return redis.opsForHash().entries("price:" + symbol);
    }

    // --- Position ---

    public void savePosition(String accountId, String symbol, int netQuantity, String avgCost, String lastUpdated) {
        String key = "pos:" + accountId + ":" + symbol;
        redis.opsForHash().put(key, "netQuantity", String.valueOf(netQuantity));
        redis.opsForHash().put(key, "avgCost", avgCost);
        redis.opsForHash().put(key, "lastUpdated", lastUpdated);
    }

    public Map<Object, Object> getPosition(String accountId, String symbol) {
        return redis.opsForHash().entries("pos:" + accountId + ":" + symbol);
    }

    // --- Portfolio cache ---

    public void cachePortfolio(String accountId, String json) {
        redis.opsForValue().set("portfolio:" + accountId, json, Duration.ofSeconds(30));
    }

    public String getCachedPortfolio(String accountId) {
        return redis.opsForValue().get("portfolio:" + accountId);
    }

    public void invalidatePortfolio(String accountId) {
        redis.delete("portfolio:" + accountId);
    }

    // --- Symbol sets ---

    public void addAccountSymbol(String accountId, String symbol) {
        redis.opsForSet().add("account:symbols:" + accountId, symbol);
    }

    public void removeAccountSymbol(String accountId, String symbol) {
        redis.opsForSet().remove("account:symbols:" + accountId, symbol);
    }

    public Set<String> getAccountSymbols(String accountId) {
        return redis.opsForSet().members("account:symbols:" + accountId);
    }

    public void addSymbolHolder(String symbol, String accountId) {
        redis.opsForSet().add("symbol:holders:" + symbol, accountId);
    }

    public void removeSymbolHolder(String symbol, String accountId) {
        redis.opsForSet().remove("symbol:holders:" + symbol, accountId);
    }

    public Set<String> getSymbolHolders(String symbol) {
        return redis.opsForSet().members("symbol:holders:" + symbol);
    }

    // --- Manager / account mappings (written by DataSeeder) ---

    public void addManagerAccount(String managerId, String accountId) {
        redis.opsForSet().add("manager:accounts:" + managerId, accountId);
    }

    public Set<String> getManagerAccounts(String managerId) {
        return redis.opsForSet().members("manager:accounts:" + managerId);
    }

    public void setAccountManager(String accountId, String managerId) {
        redis.opsForValue().set("account:manager:" + accountId, managerId);
    }

    public String getAccountManager(String accountId) {
        return redis.opsForValue().get("account:manager:" + accountId);
    }

    // --- Seeder flag ---

    public boolean isSeederCompleted() {
        return "true".equals(redis.opsForValue().get("seeder:completed"));
    }

    public void markSeederCompleted() {
        redis.opsForValue().set("seeder:completed", "true");
    }

    // --- Atomic SELL validation via Lua ---

    public long validateSell(String accountId, String symbol, int requestedQty) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>(SELL_VALIDATION_LUA, Long.class);
        String positionKey = "pos:" + accountId + ":" + symbol;
        Long result = redis.execute(script, List.of(positionKey), String.valueOf(requestedQty));
        return result != null ? result : -1L;
    }
}
