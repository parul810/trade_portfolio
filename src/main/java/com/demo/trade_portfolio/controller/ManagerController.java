package com.demo.trade_portfolio.controller;

import com.demo.trade_portfolio.model.rest.PortfolioManager;
import com.demo.trade_portfolio.model.rest.PortfolioResponse;
import com.demo.trade_portfolio.service.ManagerService;
import com.demo.trade_portfolio.service.PortfolioService;
import com.demo.trade_portfolio.service.RedisService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/managers")
public class ManagerController {

    private final ManagerService managerService;
    private final PortfolioService portfolioService;
    private final RedisService redisService;

    public ManagerController(ManagerService managerService,
                             PortfolioService portfolioService,
                             RedisService redisService) {
        this.managerService   = managerService;
        this.portfolioService = portfolioService;
        this.redisService     = redisService;
    }

    // All 10 managers with their account lists
    @GetMapping
    public ResponseEntity<List<PortfolioManager>> getAllManagers() {
        return ResponseEntity.ok(managerService.getAllManagers());
    }

    // Single manager
    @GetMapping("/{managerId}")
    public ResponseEntity<PortfolioManager> getManager(@PathVariable String managerId) {
        if (!ManagerService.MANAGER_NAMES.containsKey(managerId)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(managerService.getManager(managerId));
    }

    // Full portfolio valuation for all accounts owned by this manager
    @GetMapping("/{managerId}/portfolio")
    public ResponseEntity<List<PortfolioResponse>> getManagerPortfolios(@PathVariable String managerId) {
        Set<String> accountIds = redisService.getManagerAccounts(managerId);
        if (accountIds == null || accountIds.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }

        List<PortfolioResponse> portfolios = new ArrayList<>();
        for (String accountId : accountIds.stream().sorted().toList()) {
            try {
                portfolios.add(portfolioService.computePortfolio(accountId));
            } catch (Exception e) {
                // Skip accounts that fail — don't break the whole response
            }
        }
        return ResponseEntity.ok(portfolios);
    }

    // Lightweight account summary — faster than full valuation
    @GetMapping("/{managerId}/accounts")
    public ResponseEntity<List<Map<String, Object>>> getManagerAccounts(@PathVariable String managerId) {
        Set<String> accountIds = redisService.getManagerAccounts(managerId);
        if (accountIds == null || accountIds.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }

        List<Map<String, Object>> accounts = accountIds.stream()
                .sorted()
                .map(accountId -> {
                    Set<String> symbols = redisService.getAccountSymbols(accountId);
                    return Map.<String, Object>of(
                            "accountId",   accountId,
                            "managerId",   managerId,
                            "symbolCount", symbols != null ? symbols.size() : 0
                    );
                })
                .toList();

        return ResponseEntity.ok(accounts);
    }
}
