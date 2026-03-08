package com.demo.trade_portfolio;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class TradePortfolioApplication {

	public static void main(String[] args) {
		SpringApplication.run(TradePortfolioApplication.class, args);
	}

}
