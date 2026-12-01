package com.trading.service.portfolio;

import com.trading.domain.projection.UserAssetLatestPriceProjection;
import com.trading.domain.projection.UserAssetRealizedPnlProjection;
import com.trading.domain.projection.UserAssetSummaryProjection;
import com.trading.dto.portfolio.AssetSummaryDTO;
import com.trading.domain.projection.UserPortfolioPerformanceProjection;
import com.trading.domain.repository.TransactionRepository;
import com.trading.dto.portfolio.PortfolioAssetPerformanceResponse;
import com.trading.dto.portfolio.PortfolioSummaryResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PortfolioServiceImplTest {

    @Mock
    private TransactionRepository transactionRepository;

    @InjectMocks
    private PortfolioServiceImpl portfolioService;

    @Test
    void getPerformanceCalculatesInvestedCurrentAndUnrealizedMetrics() {
        UUID userId = UUID.randomUUID();

        when(transactionRepository.findPortfolioPerformanceByUserId(userId)).thenReturn(
            List.of(
                new PortfolioProjectionRow("BTC", "Binance", "1.2", "60000", "50000")
            )
        );
        when(transactionRepository.findLatestUnitPricesByUserId(userId)).thenReturn(
            List.of(
                new LatestPriceRow("BTC", "Binance", "55000")
            )
        );
        when(transactionRepository.findRealizedPnlByUserId(userId)).thenReturn(
            List.of(
                new RealizedPnlRow("BTC", "Binance", "1500")
            )
        );

        List<PortfolioAssetPerformanceResponse> response = portfolioService.getPerformance(userId);
        PortfolioAssetPerformanceResponse row = response.get(0);

        assertEquals(1, response.size());
        assertEquals(0, row.currentBalance().compareTo(new BigDecimal("1.2")));
        assertEquals(0, row.totalInvestedUsd().compareTo(new BigDecimal("60000")));
        assertEquals(0, row.currentUnitPriceUsd().compareTo(new BigDecimal("55000")));
        assertEquals(0, row.currentValueUsd().compareTo(new BigDecimal("66000.0")));
        assertEquals(0, row.unrealizedPnlUsd().compareTo(new BigDecimal("6000.0")));
        assertEquals(0, row.unrealizedPnlPercent().compareTo(new BigDecimal("10.00000000")));
        assertEquals(0, row.realizedPnlUsd().compareTo(new BigDecimal("1500")));
        assertEquals(0, row.totalPnlUsd().compareTo(new BigDecimal("7500.0")));
        assertEquals(0, row.totalPnlPercent().compareTo(new BigDecimal("12.5")));
    }

    @Test
    void getSummaryAggregatesPerformanceRows() {
        UUID userId = UUID.randomUUID();

        when(transactionRepository.findPortfolioPerformanceByUserId(userId)).thenReturn(
            List.of(
                new PortfolioProjectionRow("BTC", "Binance", "1.2", "60000", "50000"),
                new PortfolioProjectionRow("ETH", "Coinbase", "2", "4000", "2000")
            )
        );
        when(transactionRepository.findLatestUnitPricesByUserId(userId)).thenReturn(
            List.of(
                new LatestPriceRow("BTC", "Binance", "55000"),
                new LatestPriceRow("ETH", "Coinbase", "1800")
            )
        );
        when(transactionRepository.findRealizedPnlByUserId(userId)).thenReturn(
            List.of(
                new RealizedPnlRow("BTC", "Binance", "1500"),
                new RealizedPnlRow("ETH", "Coinbase", "-200")
            )
        );

        PortfolioSummaryResponse summary = portfolioService.getSummary(userId);

        assertEquals(0, summary.totalInvestedUsd().compareTo(new BigDecimal("64000")));
        assertEquals(0, summary.totalCurrentValueUsd().compareTo(new BigDecimal("69600.0")));
        assertEquals(0, summary.totalUnrealizedPnlUsd().compareTo(new BigDecimal("5600.0")));
        assertEquals(0, summary.totalUnrealizedPnlPercent().compareTo(new BigDecimal("8.75000000")));
        assertEquals(0, summary.totalRealizedPnlUsd().compareTo(new BigDecimal("1300")));
        assertEquals(0, summary.totalPnlUsd().compareTo(new BigDecimal("6900.0")));
        assertEquals(0, summary.totalPnlPercent().compareTo(new BigDecimal("10.78125")));
        assertEquals(0, summary.totalPnlPercentByAsset().get("BTC").compareTo(new BigDecimal("12.5")));
        assertEquals(0, summary.totalPnlPercentByAsset().get("ETH").compareTo(new BigDecimal("-15")));
        assertEquals(0, summary.totalPnlPercentByExchange().get("Binance").compareTo(new BigDecimal("12.5")));
        assertEquals(0, summary.totalPnlPercentByExchange().get("Coinbase").compareTo(new BigDecimal("-15")));
        assertEquals(0, summary.unrealizedPnlPercentByAsset().get("BTC").compareTo(new BigDecimal("10")));
        assertEquals(0, summary.unrealizedPnlPercentByExchange().get("Coinbase").compareTo(new BigDecimal("-10")));
        assertEquals(2, summary.assets().size());
    }

    @Test
    void assetGroupDividesSummedPnlBySummedInvestedAndIncludesClosedRealizedPnl() {
        UUID userId = UUID.randomUUID();
        when(transactionRepository.findPortfolioPerformanceByUserId(userId)).thenReturn(List.of(
            new PortfolioProjectionRow("btc", "Binance", "1", "100", "100"),
            new PortfolioProjectionRow("BTC", "Coinbase", "1", "300", "300"),
            new PortfolioProjectionRow("BTC", "   ", "0", "0", "0")
        ));
        when(transactionRepository.findLatestUnitPricesByUserId(userId)).thenReturn(List.of(
            new LatestPriceRow("btc", "Binance", "125"),
            new LatestPriceRow("BTC", "Coinbase", "270")
        ));
        when(transactionRepository.findRealizedPnlByUserId(userId)).thenReturn(List.of(
            new RealizedPnlRow("BTC", "   ", "10")
        ));

        PortfolioSummaryResponse summary = portfolioService.getSummary(userId);

        assertEquals(0, summary.totalPnlPercentByAsset().get("BTC").compareTo(new BigDecimal("1.25")));
        assertEquals(0, summary.totalPnlPercent().compareTo(new BigDecimal("1.25")));
        assertEquals(0, summary.assets().get(1).totalPnlPercent().compareTo(new BigDecimal("-10")));
        assertEquals(0, summary.assets().get(2).totalPnlUsd().compareTo(new BigDecimal("10")));
        assertEquals(0, summary.assets().get(2).totalPnlPercent().compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.totalPnlPercentByExchange().get("Unknown Exchange").compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.totalUnrealizedPnlPercent().compareTo(new BigDecimal("-1.25")));
        assertEquals(0, summary.unrealizedPnlPercentByAsset().get("BTC").compareTo(new BigDecimal("-1.25")));
        assertNull(summary.unrealizedPnlPercentByExchange().get("Unknown Exchange"));
        assertNull(summary.assets().get(2).unrealizedPnlPercent());
    }

    @Test
    void exchangeGroupDividesSummedPnlBySummedInvestedAndIncludesClosedRealizedPnl() {
        UUID userId = UUID.randomUUID();
        when(transactionRepository.findPortfolioPerformanceByUserId(userId)).thenReturn(List.of(
            new PortfolioProjectionRow("BTC", " Binance ", "1", "100", "100"),
            new PortfolioProjectionRow("ETH", "Binance", "1", "300", "300"),
            new PortfolioProjectionRow("SOL", "Binance", "0", "0", "0")
        ));
        when(transactionRepository.findLatestUnitPricesByUserId(userId)).thenReturn(List.of(
            new LatestPriceRow("BTC", " Binance ", "125"),
            new LatestPriceRow("ETH", "Binance", "270")
        ));
        when(transactionRepository.findRealizedPnlByUserId(userId)).thenReturn(List.of(
            new RealizedPnlRow("SOL", "Binance", "10")
        ));

        PortfolioSummaryResponse summary = portfolioService.getSummary(userId);

        assertEquals(1, summary.totalPnlPercentByExchange().size());
        assertEquals(0, summary.totalPnlPercentByExchange().get("Binance").compareTo(new BigDecimal("1.25")));
        assertEquals(0, summary.unrealizedPnlPercentByExchange().get("Binance").compareTo(new BigDecimal("-1.25")));
        assertEquals(0, summary.assets().get(2).totalPnlPercent().compareTo(BigDecimal.ZERO));
    }

    @Test
    void emptyPortfolioReturnsZeroPercentAndEmptyGroups() {
        UUID userId = UUID.randomUUID();
        when(transactionRepository.findPortfolioPerformanceByUserId(userId)).thenReturn(List.of());
        when(transactionRepository.findLatestUnitPricesByUserId(userId)).thenReturn(List.of());
        when(transactionRepository.findRealizedPnlByUserId(userId)).thenReturn(List.of());

        PortfolioSummaryResponse summary = portfolioService.getSummary(userId);

        assertEquals(0, summary.totalPnlPercent().compareTo(BigDecimal.ZERO));
        assertNull(summary.totalUnrealizedPnlPercent());
        assertEquals(0, summary.unrealizedPnlPercentByAsset().size());
        assertEquals(0, summary.unrealizedPnlPercentByExchange().size());
        assertEquals(0, summary.totalPnlPercentByAsset().size());
        assertEquals(0, summary.totalPnlPercentByExchange().size());
    }

    @Test
    void closedResidueRowsKeepRealizedPnlInSummaryWithZeroPercentages() {
        UUID userId = UUID.randomUUID();
        when(transactionRepository.findPortfolioPerformanceByUserId(userId)).thenReturn(List.of(
            new PortfolioProjectionRow("Link", "Coinbase", "0", "0", "0"),
            new PortfolioProjectionRow("Zec", "Gateio", "0", "0", "0")
        ));
        when(transactionRepository.findLatestUnitPricesByUserId(userId)).thenReturn(List.of());
        when(transactionRepository.findRealizedPnlByUserId(userId)).thenReturn(List.of(
            new RealizedPnlRow("Link", "Coinbase", "-2.8462"),
            new RealizedPnlRow("Zec", "Gateio", "1.296499999999999530")
        ));

        PortfolioSummaryResponse summary = portfolioService.getSummary(userId);

        assertEquals(0, summary.totalInvestedUsd().compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.totalCurrentValueUsd().compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.totalPnlUsd().compareTo(new BigDecimal("-1.549700000000000470")));
        assertEquals(0, summary.totalPnlPercent().compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.totalPnlPercentByAsset().get("LINK").compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.totalPnlPercentByAsset().get("ZEC").compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.assets().get(0).totalPnlUsd().compareTo(new BigDecimal("-2.8462")));
        assertEquals(0, summary.assets().get(1).totalPnlUsd().compareTo(new BigDecimal("1.296499999999999530")));
        assertEquals(0, summary.assets().get(0).totalPnlPercent().compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.assets().get(1).totalPnlPercent().compareTo(BigDecimal.ZERO));
        assertNull(summary.totalUnrealizedPnlPercent());
        assertNull(summary.unrealizedPnlPercentByAsset().get("LINK"));
        assertNull(summary.unrealizedPnlPercentByExchange().get("Coinbase"));
        assertNull(summary.assets().get(0).unrealizedPnlPercent());
    }

    @Test
    void unrealizedPercentagesUseSummedOpenBasisDespiteLargeRealizedLossAndClosedGroups() {
        UUID userId = UUID.randomUUID();
        when(transactionRepository.findPortfolioPerformanceByUserId(userId)).thenReturn(List.of(
            new PortfolioProjectionRow("BTC", "Binance", "1", "100", "100"),
            new PortfolioProjectionRow("BTC", "Coinbase", "1", "300", "300"),
            new PortfolioProjectionRow("ETH", "Binance", "1", "200", "200"),
            new PortfolioProjectionRow("SOL", "Kraken", "0", "0", "0")
        ));
        when(transactionRepository.findLatestUnitPricesByUserId(userId)).thenReturn(List.of(
            new LatestPriceRow("BTC", "Binance", "150"),
            new LatestPriceRow("BTC", "Coinbase", "270"),
            new LatestPriceRow("ETH", "Binance", "200")
        ));
        when(transactionRepository.findRealizedPnlByUserId(userId)).thenReturn(List.of(
            new RealizedPnlRow("BTC", "Binance", "-10000"),
            new RealizedPnlRow("SOL", "Kraken", "30")
        ));

        PortfolioSummaryResponse summary = portfolioService.getSummary(userId);

        assertEquals(0, summary.totalUnrealizedPnlPercent().compareTo(new BigDecimal("3.33333300")));
        assertEquals(0, summary.unrealizedPnlPercentByAsset().get("BTC").compareTo(new BigDecimal("5")));
        assertEquals(0, summary.unrealizedPnlPercentByAsset().get("ETH").compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.unrealizedPnlPercentByExchange().get("Binance").compareTo(new BigDecimal("16.66666700")));
        assertEquals(0, summary.unrealizedPnlPercentByExchange().get("Coinbase").compareTo(new BigDecimal("-10")));
        assertNull(summary.unrealizedPnlPercentByAsset().get("SOL"));
        assertNull(summary.unrealizedPnlPercentByExchange().get("Kraken"));
        assertEquals(0, summary.assets().get(2).unrealizedPnlPercent().compareTo(BigDecimal.ZERO));
        assertEquals(0, summary.totalRealizedPnlUsd().compareTo(new BigDecimal("-9970")));
        assertEquals(0, summary.totalPnlUsd().compareTo(new BigDecimal("-9950")));
    }

    @Test
    void openHoldingWithZeroRemainingBasisHasUnavailableUnrealizedPercent() {
        UUID userId = UUID.randomUUID();
        when(transactionRepository.findPortfolioPerformanceByUserId(userId)).thenReturn(List.of(
            new PortfolioProjectionRow("BTC", "Binance", "1", "0", "25")
        ));
        when(transactionRepository.findLatestUnitPricesByUserId(userId)).thenReturn(List.of());
        when(transactionRepository.findRealizedPnlByUserId(userId)).thenReturn(List.of());

        PortfolioSummaryResponse summary = portfolioService.getSummary(userId);

        assertEquals(0, summary.totalUnrealizedPnlUsd().compareTo(new BigDecimal("25")));
        assertNull(summary.totalUnrealizedPnlPercent());
        assertNull(summary.unrealizedPnlPercentByAsset().get("BTC"));
        assertNull(summary.unrealizedPnlPercentByExchange().get("Binance"));
        assertNull(summary.assets().get(0).unrealizedPnlPercent());
    }

    @Test
    void getAssetSummaryReturnsAggregatedRows() {
        UUID userId = UUID.randomUUID();

        when(transactionRepository.findAssetSummariesByUserId(userId)).thenReturn(
            List.of(
                new AssetSummaryRow("Bitcoin", "BTC", "1.2", "60000", "1500"),
                new AssetSummaryRow("Ethereum", "ETH", "0", "0", "-200")
            )
        );

        List<AssetSummaryDTO> response = portfolioService.getAssetSummary(userId);

        assertEquals(2, response.size());
        assertEquals("Bitcoin", response.get(0).assetName());
        assertEquals("BTC", response.get(0).assetSymbol());
        assertEquals(0, response.get(0).netQuantity().compareTo(new BigDecimal("1.2")));
        assertEquals(0, response.get(0).totalInvested().compareTo(new BigDecimal("60000")));
        assertEquals(0, response.get(0).totalRealizedProfit().compareTo(new BigDecimal("1500")));
        assertEquals("ETH", response.get(1).assetSymbol());
        assertEquals(0, response.get(1).totalRealizedProfit().compareTo(new BigDecimal("-200")));
    }

    private record PortfolioProjectionRow(
        String symbol,
        String exchange,
        BigDecimal currentBalance,
        BigDecimal totalInvestedUsd,
        BigDecimal avgBuyPrice
    ) implements UserPortfolioPerformanceProjection {
        private PortfolioProjectionRow(String symbol, String exchange, String currentBalance, String totalInvestedUsd, String avgBuyPrice) {
            this(symbol, exchange, new BigDecimal(currentBalance), new BigDecimal(totalInvestedUsd), new BigDecimal(avgBuyPrice));
        }

        @Override
        public UUID getUserId() {
            return null;
        }

        @Override
        public String getSymbol() {
            return symbol;
        }

        @Override
        public String getExchange() {
            return exchange;
        }

        @Override
        public BigDecimal getCurrentBalance() {
            return currentBalance;
        }

        @Override
        public BigDecimal getTotalInvestedUsd() {
            return totalInvestedUsd;
        }

        @Override
        public BigDecimal getAvgBuyPrice() {
            return avgBuyPrice;
        }
    }

    private record LatestPriceRow(
        String symbol,
        String exchange,
        BigDecimal latestUnitPriceUsd
    ) implements UserAssetLatestPriceProjection {
        private LatestPriceRow(String symbol, String exchange, String latestUnitPriceUsd) {
            this(symbol, exchange, new BigDecimal(latestUnitPriceUsd));
        }

        @Override
        public String getSymbol() {
            return symbol;
        }

        @Override
        public String getExchange() {
            return exchange;
        }

        @Override
        public BigDecimal getLatestUnitPriceUsd() {
            return latestUnitPriceUsd;
        }
    }

    private record RealizedPnlRow(
        String symbol,
        String exchange,
        BigDecimal realizedPnl
    ) implements UserAssetRealizedPnlProjection {
        private RealizedPnlRow(String symbol, String exchange, String realizedPnl) {
            this(symbol, exchange, new BigDecimal(realizedPnl));
        }

        @Override
        public String getSymbol() {
            return symbol;
        }

        @Override
        public String getExchange() {
            return exchange;
        }

        @Override
        public BigDecimal getRealizedPnl() {
            return realizedPnl;
        }
    }

    private record AssetSummaryRow(
        String assetName,
        String assetSymbol,
        BigDecimal netQuantity,
        BigDecimal totalInvested,
        BigDecimal totalRealizedProfit
    ) implements UserAssetSummaryProjection {
        private AssetSummaryRow(
            String assetName,
            String assetSymbol,
            String netQuantity,
            String totalInvested,
            String totalRealizedProfit
        ) {
            this(
                assetName,
                assetSymbol,
                new BigDecimal(netQuantity),
                new BigDecimal(totalInvested),
                new BigDecimal(totalRealizedProfit)
            );
        }

        @Override
        public String getAssetName() {
            return assetName;
        }

        @Override
        public String getAssetSymbol() {
            return assetSymbol;
        }

        @Override
        public BigDecimal getNetQuantity() {
            return netQuantity;
        }

        @Override
        public BigDecimal getTotalInvested() {
            return totalInvested;
        }

        @Override
        public BigDecimal getTotalRealizedProfit() {
            return totalRealizedProfit;
        }
    }
}
