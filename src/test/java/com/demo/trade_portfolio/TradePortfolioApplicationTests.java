package com.demo.trade_portfolio;

import com.demo.trade_portfolio.seeder.DataSeeder;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;

@SpringBootTest
@EmbeddedKafka(
        partitions = 1,
        bootstrapServersProperty = "spring.kafka.bootstrap-servers",
        topics = {"trades.raw.topic", "prices.live.topic"}
)
class TradePortfolioApplicationTests {

    @MockBean
    StringRedisTemplate stringRedisTemplate;

    @MockBean
    DataSeeder dataSeeder;

    @Test
    void contextLoads() {
    }

}
