package com.trading.controller;

import com.trading.service.backup.BackupService;
import com.trading.dto.portfolio.PortfolioAssetPerformanceResponse;
import com.trading.dto.portfolio.PortfolioSummaryResponse;
import com.trading.dto.portfolio.AssetSummaryDTO;
import com.trading.security.UserPrincipal;
import com.trading.service.lookup.AssetService;
import com.trading.service.lookup.ExchangeService;
import com.trading.service.lookup.LookupService;
import com.trading.service.lookup.PricePeakService;
import com.trading.service.portfolio.PortfolioService;
import com.trading.service.strategy.BuyStrategyService;
import com.trading.service.strategy.SellStrategyService;
import com.trading.service.strategy.StrategyAlertService;
import com.trading.service.marketalert.MarketAlertService;
import com.trading.service.transaction.AccumulationTradeService;
import com.trading.service.transaction.TransactionService;
import com.trading.service.user.UserPreferenceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
    "spring.autoconfigure.exclude="
        + "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
        + "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,"
        + "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc
class PortfolioControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PortfolioService portfolioService;

    @MockBean
    private TransactionService transactionService;
    
    
    @MockBean
    private AccumulationTradeService accumulationTradeService;

    @MockBean
    private SellStrategyService sellStrategyService;

    @MockBean
    private BuyStrategyService buyStrategyService;

    @MockBean
    private StrategyAlertService strategyAlertService;
    @MockBean
    private MarketAlertService marketAlertService;

    @MockBean
    private AssetService assetService;

    @MockBean
    private ExchangeService exchangeService;

    @MockBean
    private LookupService lookupService;

    @MockBean
    private PricePeakService pricePeakService;

    @MockBean
    private UserPreferenceService userPreferenceService;

    @Test
    void summaryEndpointReturnsUserScopedData() throws Exception {
        UUID userId = UUID.randomUUID();
        Authentication auth = authenticationFor(userId);

        PortfolioSummaryResponse summary = new PortfolioSummaryResponse(
            new BigDecimal("64000"),
            new BigDecimal("69600"),
            new BigDecimal("5600"),
            new BigDecimal("8.75"),
            new BigDecimal("1300"),
            new BigDecimal("6900"),
            new BigDecimal("10.78125"),
            Map.of("BTC", new BigDecimal("12.5")),
            Map.of("Binance", new BigDecimal("12.5")),
            nullablePercentages("BTC", "CLOSED", new BigDecimal("10")),
            nullablePercentages("Binance", "Retired", new BigDecimal("10")),
            List.of(assetRow())
        );
        when(portfolioService.getSummary(userId)).thenReturn(summary);

        mockMvc.perform(get("/api/portfolio/summary").with(authentication(auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalInvestedUsd").value(64000))
            .andExpect(jsonPath("$.totalCurrentValueUsd").value(69600))
            .andExpect(jsonPath("$.totalPnlPercent").value(10.78125))
            .andExpect(jsonPath("$.totalPnlPercentByAsset.BTC").value(12.5))
            .andExpect(jsonPath("$.totalPnlPercentByExchange.Binance").value(12.5))
            .andExpect(jsonPath("$.totalUnrealizedPnlPercent").value(8.75))
            .andExpect(jsonPath("$.unrealizedPnlPercentByAsset.BTC").value(10))
            .andExpect(jsonPath("$.unrealizedPnlPercentByAsset.CLOSED").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.unrealizedPnlPercentByExchange.Binance").value(10))
            .andExpect(jsonPath("$.unrealizedPnlPercentByExchange.Retired").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.assets[0].symbol").value("BTC"))
            .andExpect(jsonPath("$.assets[0].unrealizedPnlPercent").value(10))
            .andExpect(jsonPath("$.assets[0].totalPnlPercent").value(12.5));

        verify(portfolioService).getSummary(eq(userId));
    }

    @Test
    void summaryEndpointSerializesUnavailableUnrealizedPercentagesAsNull() throws Exception {
        UUID userId = UUID.randomUUID();
        when(portfolioService.getSummary(userId)).thenReturn(new PortfolioSummaryResponse(
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null,
            new BigDecimal("-20"), new BigDecimal("-20"), BigDecimal.ZERO,
            Map.of("SOL", BigDecimal.ZERO), Map.of("Kraken", BigDecimal.ZERO),
            nullablePercentages("SOL", "CLOSED", null),
            nullablePercentages("Kraken", "Retired", null),
            List.of(new PortfolioAssetPerformanceResponse(
                "SOL", "Kraken", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null,
                new BigDecimal("-20"), new BigDecimal("-20"), BigDecimal.ZERO
            ))
        ));

        mockMvc.perform(get("/api/portfolio/summary").with(authentication(authenticationFor(userId))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalUnrealizedPnlPercent").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.unrealizedPnlPercentByAsset.SOL").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.unrealizedPnlPercentByExchange.Kraken").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.assets[0].unrealizedPnlPercent").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void performanceEndpointReturnsUserScopedData() throws Exception {
        UUID userId = UUID.randomUUID();
        Authentication auth = authenticationFor(userId);

        when(portfolioService.getPerformance(userId)).thenReturn(List.of(assetRow()));

        mockMvc.perform(get("/api/portfolio/performance").with(authentication(auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].symbol").value("BTC"))
            .andExpect(jsonPath("$[0].currentBalance").value(1.2))
            .andExpect(jsonPath("$[0].unrealizedPnlUsd").value(6000))
            .andExpect(jsonPath("$[0].totalPnlPercent").value(12.5));

        verify(portfolioService).getPerformance(eq(userId));
    }

    @Test
    void assetSummaryEndpointReturnsUserScopedData() throws Exception {
        UUID userId = UUID.randomUUID();
        Authentication auth = authenticationFor(userId);

        when(portfolioService.getAssetSummary(userId)).thenReturn(
            List.of(new AssetSummaryDTO("Bitcoin", "BTC", new BigDecimal("0"), new BigDecimal("0"), new BigDecimal("1300")))
        );

        mockMvc.perform(get("/api/portfolio/asset-summary").with(authentication(auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].assetSymbol").value("BTC"))
            .andExpect(jsonPath("$[0].totalRealizedProfit").value(1300));

        verify(portfolioService).getAssetSummary(eq(userId));
    }

    @Test
    void portfolioEndpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/portfolio/summary"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/portfolio/performance"))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/portfolio/asset-summary"))
            .andExpect(status().isUnauthorized());
    }
    @MockBean
    private BackupService backupService;


    private static Authentication authenticationFor(UUID userId) {
        UserPrincipal principal = new UserPrincipal(
            userId,
            "trader@example.com",
            "N/A",
            List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }

    private static Map<String, BigDecimal> nullablePercentages(String openKey, String closedKey, BigDecimal value) {
        Map<String, BigDecimal> percentages = new LinkedHashMap<>();
        percentages.put(openKey, value);
        percentages.put(closedKey, null);
        return percentages;
    }

    private static PortfolioAssetPerformanceResponse assetRow() {
        return new PortfolioAssetPerformanceResponse(
            "BTC",
            "Binance",
            new BigDecimal("1.2"),
            new BigDecimal("60000"),
            new BigDecimal("50000"),
            new BigDecimal("55000"),
            new BigDecimal("66000"),
            new BigDecimal("6000"),
            new BigDecimal("10.0"),
            new BigDecimal("1500"),
            new BigDecimal("7500"),
            new BigDecimal("12.5")
        );
    }
}
