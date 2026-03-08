package com.demo.trade_portfolio.seeder;

import com.demo.trade_portfolio.model.kafka.TradeEvent;
import com.demo.trade_portfolio.producer.TradeEventProducer;
import com.demo.trade_portfolio.repository.TradeRepository;
import com.demo.trade_portfolio.service.RedisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Runs once on first startup.
 * Creates 10 portfolio managers with 100 accounts and seeds BUY trades for each.
 * All trades go through Kafka → TradeConsumer pipeline — no direct DB or Redis writes.
 * Idempotent: checks trades table row count — skips if data already exists.
 * No Redis dependency at startup.
 */
@Component
@Order(1)
public class DataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    @Value("${app.supported-symbols}")
    private List<String> symbols;

    // Fallback prices if Redis has no price data yet
    private static final Map<String, BigDecimal> FALLBACK_PRICES = Map.ofEntries(
            Map.entry("AAPL",  new BigDecimal("182.00")),
            Map.entry("MSFT",  new BigDecimal("410.00")),
            Map.entry("GOOGL", new BigDecimal("174.00")),
            Map.entry("NVDA",  new BigDecimal("875.00")),
            Map.entry("META",  new BigDecimal("500.00")),
            Map.entry("AMZN",  new BigDecimal("185.00")),
            Map.entry("JPM",   new BigDecimal("197.00")),
            Map.entry("GS",    new BigDecimal("430.00")),
            Map.entry("BAC",   new BigDecimal("38.00")),
            Map.entry("MS",    new BigDecimal("95.00")),
            Map.entry("BNPQY", new BigDecimal("32.00")),
            Map.entry("TSLA",  new BigDecimal("244.00")),
            Map.entry("NFLX",  new BigDecimal("610.00")),
            Map.entry("DIS",   new BigDecimal("112.00")),
            Map.entry("XOM",   new BigDecimal("114.00")),
            Map.entry("JNJ",   new BigDecimal("158.00"))
    );

    // 10 portfolio managers — each owns 10 accounts
    private static final Map<String, String> MANAGERS = Map.of(
            "PM-001", "Sarah Chen",
            "PM-002", "James Park",
            "PM-003", "Priya Nair",
            "PM-004", "Marcus Webb",
            "PM-005", "Li Wei",
            "PM-006", "Fatima Al-Syed",
            "PM-007", "Tom Brennan",
            "PM-008", "Yuki Tanaka",
            "PM-009", "Elena Rossi",
            "PM-010", "David Okafor"
    );

    private final TradeRepository tradeRepository;
    private final RedisService redisService;
    private final TradeEventProducer tradeEventProducer;

    @Value("${app.seed.delay-ms:10000}")
    private long seedDelayMs;

    public DataSeeder(TradeRepository tradeRepository,
                      RedisService redisService,
                      TradeEventProducer tradeEventProducer) {
        this.tradeRepository    = tradeRepository;
        this.redisService       = redisService;
        this.tradeEventProducer = tradeEventProducer;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {

        // Step 1: Guard — skip if trades table already has data (PostgreSQL check, no Redis)
        if (tradeRepository.count() > 0) {
            log.info("DataSeeder: trades table already populated, skipping");
            return;
        }

        // Step 2: Wait for price feed to populate Redis
        log.info("DataSeeder: waiting {}ms for price feed to start...", seedDelayMs);
        Thread.sleep(seedDelayMs);

        // Step 3: Write manager → account mappings to Redis
        // Wrapped in try/catch — these are cache writes; failure here does not block seeding
        log.info("DataSeeder: writing manager-account mappings...");
        List<String> managerIds = new ArrayList<>(MANAGERS.keySet());
        Collections.sort(managerIds);

        for (int i = 0; i < managerIds.size(); i++) {
            String managerId = managerIds.get(i);
            int startAccount = i * 10 + 1;
            int endAccount   = startAccount + 9;

            for (int accountNum = startAccount; accountNum <= endAccount; accountNum++) {
                String accountId = String.format("ACC-%03d", accountNum);
                try {
                    redisService.addManagerAccount(managerId, accountId);
                    redisService.setAccountManager(accountId, managerId);
                } catch (Exception e) {
                    log.warn("DataSeeder: Redis unavailable — manager mapping not cached for {}", accountId);
                }
            }
        }

        // Step 4: Seed trades for all 100 accounts
        log.info("DataSeeder: publishing seed trades for 100 accounts...");
        int totalPublished = 0;

        for (int accountNum = 1; accountNum <= 100; accountNum++) {
            String accountId = String.format("ACC-%03d", accountNum);

            // Use account number as random seed — same symbols chosen on every run
            Random random = new Random(accountNum);

            // Each account holds 3, 4, or 5 symbols
            int symbolCount = 3 + random.nextInt(3);
            List<String> shuffled = new ArrayList<>(symbols);
            Collections.shuffle(shuffled, random);
            List<String> selectedSymbols = shuffled.subList(0, symbolCount);

            for (String symbol : selectedSymbols) {
                // Quantity: random multiple of 10 between 50 and 500
                int quantity = (random.nextInt(46) + 5) * 10;

                // Use real price from Redis if available, else fallback
                BigDecimal price;
                try {
                    Map<Object, Object> priceData = redisService.getPrice(symbol);
                    price = priceData.isEmpty()
                            ? FALLBACK_PRICES.get(symbol)
                            : new BigDecimal((String) priceData.get("price"));
                } catch (Exception e) {
                    price = FALLBACK_PRICES.get(symbol);
                }

                TradeEvent event = new TradeEvent(
                        UUID.randomUUID().toString(),
                        accountId,
                        symbol,
                        "BUY",
                        quantity,
                        price,
                        Instant.now().toString()
                );

                tradeEventProducer.publish(event);
                log.info("Seeded {} {} qty={} price={}", accountId, symbol, quantity, price);
                totalPublished++;

                // Small pause to avoid overwhelming the Kafka broker
                Thread.sleep(50);
            }
        }

        log.info("DataSeeder complete — published {} trade events to Kafka", totalPublished);
    }
}
