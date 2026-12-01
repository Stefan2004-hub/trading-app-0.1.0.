package com.trading.domain.repository;

import com.trading.domain.entity.AccumulationTrade;
import com.trading.domain.entity.Asset;
import com.trading.domain.entity.Exchange;
import com.trading.domain.entity.PricePeak;
import com.trading.domain.entity.Transaction;
import com.trading.domain.entity.User;
import com.trading.domain.enums.AccumulationTradeStatus;
import com.trading.domain.enums.AuthProvider;
import com.trading.domain.enums.TransactionType;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class RepositoryPostgresIntegrationTest {

    private static EmbeddedPostgres postgres;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private AccumulationTradeRepository accumulationTradeRepository;

    @Autowired
    private PricePeakRepository pricePeakRepository;

    @AfterAll
    static void stopPostgres() throws IOException {
        if (postgres != null) {
            postgres.close();
        }
    }

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        ensurePostgresStarted();
        registry.add("spring.datasource.url", () -> postgres.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("app.historical.enabled", () -> false);
    }

    private static void ensurePostgresStarted() {
        if (postgres == null) {
            try {
                postgres = EmbeddedPostgres.builder().start();
            } catch (IOException exception) {
                throw new RuntimeException("Failed to start embedded Postgres", exception);
            }
        }
    }

    @Test
    void portfolioClearsBothRoundingResidueSignsAndKeepsRealizedPnl() {
        User user = persistUser("portfolio-residue");
        Asset link = persistAsset("LINK", "Chainlink Residue");
        Asset zec = persistAsset("ZEC", "Zcash Residue");
        Exchange coinbase = persistExchange("Coinbase Residue", "CBR");
        Exchange gateio = persistExchange("Gateio Residue", "GTR");

        persistTransaction(user, link, coinbase, TransactionType.BUY,
            "1", "1", "10", "10.000000000000000789", "2026-01-02T10:00:00Z");
        persistPortfolioSell(user, link, coinbase,
            "0.999999999999999917", "0.999999999999999917", "7.1538", "7.1538",
            "-2.8462", "2026-01-03T10:00:00Z");
        persistTransaction(user, zec, gateio, TransactionType.BUY,
            "1", "1", "10", "10", "2026-01-02T10:00:00Z");
        persistPortfolioSell(user, zec, gateio,
            "1.000000000000000001", "1.000000000000000001", "11.2965", "11.2965",
            "1.296499999999999530", "2026-01-03T10:00:00Z");

        assertRawPortfolioResidual(user, link, coinbase,
            "0.000000000000000083", "0.000000000000000789");
        assertRawPortfolioResidual(user, zec, gateio,
            "-0.000000000000000001", "-0.000000000000000470");

        var performance = transactionRepository.findPortfolioPerformanceByUserId(user.getId());
        assertEquals(2, performance.size());
        for (var row : performance) {
            assertEquals(0, row.getCurrentBalance().compareTo(BigDecimal.ZERO));
            assertEquals(0, row.getTotalInvestedUsd().compareTo(BigDecimal.ZERO));
            assertEquals(0, row.getAvgBuyPrice().compareTo(BigDecimal.ZERO));
        }

        var summaries = transactionRepository.findAssetSummariesByUserId(user.getId());
        assertEquals(2, summaries.size());
        assertEquals(0, summaries.get(0).getNetQuantity().compareTo(BigDecimal.ZERO));
        assertEquals(0, summaries.get(0).getTotalInvested().compareTo(BigDecimal.ZERO));
        assertEquals(0, summaries.get(0).getTotalRealizedProfit().compareTo(new BigDecimal("-2.8462")));
        assertEquals(0, summaries.get(1).getNetQuantity().compareTo(BigDecimal.ZERO));
        assertEquals(0, summaries.get(1).getTotalInvested().compareTo(BigDecimal.ZERO));
        assertEquals(0, summaries.get(1).getTotalRealizedProfit().compareTo(new BigDecimal("1.296499999999999530")));
    }

    @Test
    void portfolioKeepsAssetFeePartialHoldingAndResetsBeforeReentry() {
        User user = persistUser("portfolio-partial");
        Asset partial = persistAsset("PART", "Partial Asset");
        Asset reentry = persistAsset("RENT", "Reentry Asset");
        Exchange exchange = persistExchange("Portfolio Exchange", "PFX");

        persistTransaction(user, partial, exchange, TransactionType.BUY,
            "1", "1", "100", "100", "2026-01-02T10:00:00Z");
        Transaction assetFeeSell = persistPortfolioSell(user, partial, exchange,
            "0.4", "0.39", "150", "60", "20", "2026-01-03T10:00:00Z");
        assetFeeSell.setFeeAmount(new BigDecimal("0.01"));
        assetFeeSell.setFeeCurrency("PART");
        entityManager.flush();

        persistTransaction(user, reentry, exchange, TransactionType.BUY,
            "1", "1", "10", "10", "2026-01-02T10:00:00Z");
        persistPortfolioSell(user, reentry, exchange,
            "0.999999999999999917", "0.999999999999999917", "12", "12", "2",
            "2026-01-03T10:00:00Z");
        persistTransaction(user, reentry, exchange, TransactionType.BUY,
            "0.25", "0.25", "20", "5", "2026-01-04T10:00:00Z");

        var performance = transactionRepository.findPortfolioPerformanceByUserId(user.getId());
        var partialRow = performance.stream().filter(row -> row.getSymbol().equals("PART")).findFirst().orElseThrow();
        var reentryRow = performance.stream().filter(row -> row.getSymbol().equals("RENT")).findFirst().orElseThrow();
        assertEquals(0, partialRow.getCurrentBalance().compareTo(new BigDecimal("0.6")));
        assertEquals(0, partialRow.getTotalInvestedUsd().compareTo(new BigDecimal("60")));
        assertEquals(0, reentryRow.getCurrentBalance().compareTo(new BigDecimal("0.25")));
        assertEquals(0, reentryRow.getTotalInvestedUsd().compareTo(new BigDecimal("5")));

        var summaries = transactionRepository.findAssetSummariesByUserId(user.getId());
        assertEquals(2, summaries.size());
        assertEquals(0, summaries.get(0).getNetQuantity().compareTo(new BigDecimal("0.6")));
        assertEquals(0, summaries.get(1).getNetQuantity().compareTo(new BigDecimal("0.25")));
    }

    @Test
    void portfolioClosesOnlyTheExitedExchangeForAnAsset() {
        User user = persistUser("portfolio-exchanges");
        Asset asset = persistAsset("PAIR", "Paired Asset");
        Exchange first = persistExchange("Pair First", "PFI");
        Exchange second = persistExchange("Pair Second", "PSE");

        persistTransaction(user, asset, first, TransactionType.BUY,
            "1", "1", "10", "10", "2026-01-02T10:00:00Z");
        persistPortfolioSell(user, asset, first,
            "0.999999999999999917", "0.999999999999999917", "12", "12", "2",
            "2026-01-03T10:00:00Z");
        persistTransaction(user, asset, second, TransactionType.BUY,
            "0.4", "0.4", "20", "8", "2026-01-04T10:00:00Z");

        var performance = transactionRepository.findPortfolioPerformanceByUserId(user.getId());
        var exited = performance.stream().filter(row -> row.getExchange().equals("Pair First")).findFirst().orElseThrow();
        var active = performance.stream().filter(row -> row.getExchange().equals("Pair Second")).findFirst().orElseThrow();
        assertEquals(0, exited.getCurrentBalance().compareTo(BigDecimal.ZERO));
        assertEquals(0, exited.getTotalInvestedUsd().compareTo(BigDecimal.ZERO));
        assertEquals(0, active.getCurrentBalance().compareTo(new BigDecimal("0.4")));
        assertEquals(0, active.getTotalInvestedUsd().compareTo(new BigDecimal("8")));

        var summary = transactionRepository.findAssetSummariesByUserId(user.getId()).get(0);
        assertEquals(0, summary.getNetQuantity().compareTo(new BigDecimal("0.4")));
        assertEquals(0, summary.getTotalInvested().compareTo(new BigDecimal("8")));
        assertEquals(0, summary.getTotalRealizedProfit().compareTo(new BigDecimal("2")));
    }

    @Test
    void portfolioPreservesAssetWideBasisWhenFirstExchangeCloses() {
        User user = persistUser("portfolio-shared-basis");
        Asset asset = persistAsset("SHRD", "Shared Basis Asset");
        Exchange first = persistExchange("Shared First", "SHF");
        Exchange second = persistExchange("Shared Second", "SHS");

        persistTransaction(user, asset, first, TransactionType.BUY,
            "1", "1", "100", "100", "2026-01-02T10:00:00Z");
        persistTransaction(user, asset, second, TransactionType.BUY,
            "1", "1", "300", "300", "2026-01-03T10:00:00Z");
        persistPortfolioSell(user, asset, first,
            "1", "1", "150", "150", "-50", "2026-01-04T10:00:00Z");

        var performance = transactionRepository.findPortfolioPerformanceByUserId(user.getId());
        var closed = performance.stream().filter(row -> row.getExchange().equals("Shared First")).findFirst().orElseThrow();
        var active = performance.stream().filter(row -> row.getExchange().equals("Shared Second")).findFirst().orElseThrow();
        assertEquals(0, closed.getCurrentBalance().compareTo(BigDecimal.ZERO));
        assertEquals(0, closed.getTotalInvestedUsd().compareTo(BigDecimal.ZERO));
        assertEquals(0, active.getCurrentBalance().compareTo(BigDecimal.ONE));
        assertEquals(0, active.getTotalInvestedUsd().compareTo(new BigDecimal("200")));
        assertEquals(0, active.getAvgBuyPrice().compareTo(new BigDecimal("200")));

        var summary = transactionRepository.findAssetSummariesByUserId(user.getId()).get(0);
        assertEquals(0, summary.getNetQuantity().compareTo(BigDecimal.ONE));
        assertEquals(0, summary.getTotalInvested().compareTo(new BigDecimal("200")));
        assertEquals(0, summary.getTotalRealizedProfit().compareTo(new BigDecimal("-50")));
    }

    @Test
    void portfolioAllocatesAssetBasisByActiveExchangeQuantity() {
        User user = persistUser("portfolio-allocated-basis");
        Asset asset = persistAsset("ALOC", "Allocated Basis Asset");
        Exchange first = persistExchange("Allocated First", "ALF");
        Exchange second = persistExchange("Allocated Second", "ALS");

        persistTransaction(user, asset, first, TransactionType.BUY,
            "1", "1", "100", "100", "2026-01-02T10:00:00Z");
        persistTransaction(user, asset, second, TransactionType.BUY,
            "1", "1", "300", "300", "2026-01-03T10:00:00Z");
        persistPortfolioSell(user, asset, first,
            "0.5", "0.5", "150", "75", "-25", "2026-01-04T10:00:00Z");

        var performance = transactionRepository.findPortfolioPerformanceByUserId(user.getId());
        var firstRow = performance.stream().filter(row -> row.getExchange().equals("Allocated First")).findFirst().orElseThrow();
        var secondRow = performance.stream().filter(row -> row.getExchange().equals("Allocated Second")).findFirst().orElseThrow();
        assertEquals(0, firstRow.getCurrentBalance().compareTo(new BigDecimal("0.5")));
        assertEquals(0, firstRow.getTotalInvestedUsd().compareTo(new BigDecimal("100")));
        assertEquals(0, secondRow.getCurrentBalance().compareTo(BigDecimal.ONE));
        assertEquals(0, secondRow.getTotalInvestedUsd().compareTo(new BigDecimal("200")));

        var summary = transactionRepository.findAssetSummariesByUserId(user.getId()).get(0);
        assertEquals(0, summary.getNetQuantity().compareTo(new BigDecimal("1.5")));
        assertEquals(0, summary.getTotalInvested().compareTo(new BigDecimal("300")));
        assertEquals(0, summary.getTotalRealizedProfit().compareTo(new BigDecimal("-25")));
    }

    @Test
    void portfolioDoesNotInflatePositiveExchangeBasisWithNegativeExchangeBalance() {
        User user = persistUser("portfolio-mixed-sign");
        Asset asset = persistAsset("MIXD", "Mixed Sign Asset");
        Exchange seller = persistExchange("Mixed Seller", "MXS");
        Exchange holder = persistExchange("Mixed Holder", "MXH");

        persistTransaction(user, asset, holder, TransactionType.BUY,
            "2", "2", "100", "200", "2026-01-02T10:00:00Z");
        persistPortfolioSell(user, asset, seller,
            "1", "1", "150", "150", "50", "2026-01-03T10:00:00Z");

        var performance = transactionRepository.findPortfolioPerformanceByUserId(user.getId());
        assertEquals(2, performance.size());
        var sellerRow = performance.stream().filter(row -> row.getExchange().equals("Mixed Seller")).findFirst().orElseThrow();
        var holderRow = performance.stream().filter(row -> row.getExchange().equals("Mixed Holder")).findFirst().orElseThrow();
        assertEquals(0, sellerRow.getCurrentBalance().compareTo(new BigDecimal("-1")));
        assertEquals(0, sellerRow.getTotalInvestedUsd().compareTo(BigDecimal.ZERO));
        assertEquals(0, holderRow.getCurrentBalance().compareTo(new BigDecimal("2")));
        assertEquals(0, holderRow.getTotalInvestedUsd().compareTo(new BigDecimal("100")));

        var summary = transactionRepository.findAssetSummariesByUserId(user.getId()).get(0);
        assertEquals(0, summary.getNetQuantity().compareTo(BigDecimal.ONE));
        assertEquals(0, summary.getTotalInvested().compareTo(new BigDecimal("100")));
        assertEquals(0, summary.getTotalRealizedProfit().compareTo(new BigDecimal("50")));
    }

    @Test
    void portfolioDistributesBasisAcrossPositiveExchangesDespiteNegativeBalance() {
        User user = persistUser("portfolio-three-exchanges");
        Asset asset = persistAsset("THRE", "Three Exchange Asset");
        Exchange seller = persistExchange("Three Seller", "THS");
        Exchange first = persistExchange("Three First", "THF");
        Exchange second = persistExchange("Three Second", "THT");

        persistTransaction(user, asset, first, TransactionType.BUY,
            "2", "2", "100", "200", "2026-01-02T10:00:00Z");
        persistTransaction(user, asset, second, TransactionType.BUY,
            "1", "1", "100", "100", "2026-01-03T10:00:00Z");
        persistPortfolioSell(user, asset, seller,
            "1", "1", "150", "150", "50", "2026-01-04T10:00:00Z");

        var performance = transactionRepository.findPortfolioPerformanceByUserId(user.getId());
        assertEquals(3, performance.size());
        var sellerRow = performance.stream().filter(row -> row.getExchange().equals("Three Seller")).findFirst().orElseThrow();
        var firstRow = performance.stream().filter(row -> row.getExchange().equals("Three First")).findFirst().orElseThrow();
        var secondRow = performance.stream().filter(row -> row.getExchange().equals("Three Second")).findFirst().orElseThrow();
        assertEquals(0, sellerRow.getCurrentBalance().compareTo(new BigDecimal("-1")));
        assertEquals(0, sellerRow.getTotalInvestedUsd().compareTo(BigDecimal.ZERO));
        assertEquals(0, firstRow.getCurrentBalance().compareTo(new BigDecimal("2")));
        assertEquals(0, secondRow.getCurrentBalance().compareTo(BigDecimal.ONE));
        BigDecimal pooledBasis = new BigDecimal("200");
        BigDecimal allocatedBasis = firstRow.getTotalInvestedUsd().add(secondRow.getTotalInvestedUsd());
        assertTrue(allocatedBasis.subtract(pooledBasis).abs().compareTo(new BigDecimal("0.000000000000000001")) <= 0);
        assertTrue(firstRow.getTotalInvestedUsd().subtract(secondRow.getTotalInvestedUsd().multiply(new BigDecimal("2")))
            .abs().compareTo(new BigDecimal("0.000000000000000001")) <= 0);

        var summary = transactionRepository.findAssetSummariesByUserId(user.getId()).get(0);
        assertEquals(0, summary.getNetQuantity().compareTo(new BigDecimal("2")));
        assertTrue(summary.getTotalInvested().subtract(pooledBasis).abs()
            .compareTo(new BigDecimal("0.000000000000000001")) <= 0);
        assertEquals(0, summary.getTotalRealizedProfit().compareTo(new BigDecimal("50")));
    }

    @Test
    void portfolioReportsZeroBasisWhenNoExchangeHasPositiveBalance() {
        User user = persistUser("portfolio-no-positive-balance");
        Asset asset = persistAsset("NONE", "No Positive Balance Asset");
        Exchange seller = persistExchange("Only Seller", "OLS");

        persistPortfolioSell(user, asset, seller,
            "1", "1", "150", "150", "50", "2026-01-03T10:00:00Z");

        var row = transactionRepository.findPortfolioPerformanceByUserId(user.getId()).get(0);
        assertEquals(0, row.getCurrentBalance().compareTo(new BigDecimal("-1")));
        assertEquals(0, row.getTotalInvestedUsd().compareTo(BigDecimal.ZERO));
        assertEquals(0, row.getAvgBuyPrice().compareTo(BigDecimal.ZERO));
    }

    @Test
    void tinyPartialSaleKeepsRemainingQuantityAndBasis() {
        User user = persistUser("portfolio-tiny-partial");
        Asset asset = persistAsset("TINY", "Tiny Partial Asset");
        Exchange exchange = persistExchange("Tiny Exchange", "TNE");

        persistTransaction(user, asset, exchange, TransactionType.BUY,
            "0.000000000001", "0.000000000001", "100000000000", "0.1", "2026-01-02T10:00:00Z");
        persistPortfolioSell(user, asset, exchange,
            "0.0000000000001", "0.0000000000001", "200000000000", "0.02", "0.01",
            "2026-01-03T10:00:00Z");

        var row = transactionRepository.findPortfolioPerformanceByUserId(user.getId()).get(0);
        assertEquals(0, row.getCurrentBalance().compareTo(new BigDecimal("0.0000000000009")));
        assertEquals(0, row.getTotalInvestedUsd().compareTo(new BigDecimal("0.09")));
        var summary = transactionRepository.findAssetSummariesByUserId(user.getId()).get(0);
        assertEquals(0, summary.getNetQuantity().compareTo(new BigDecimal("0.0000000000009")));
        assertEquals(0, summary.getTotalInvested().compareTo(new BigDecimal("0.09")));
    }

    @Test
    void findOpenTransactionsAllowsNullFiltersAndPreservesNestedSort() {
        User user = persistUser("tx-null");
        User otherUser = persistUser("tx-other");
        Asset ada = persistAsset("ADN0", "Cardano Null");
        Asset btc = persistAsset("BTN0", "Bitcoin Null");
        Exchange binance = persistExchange("Binance Null", "BNN0");
        Exchange kraken = persistExchange("Kraken Null", "KRN0");

        Transaction first = persistTransaction(
            user,
            ada,
            binance,
            TransactionType.BUY,
            "10",
            "10",
            "1.20",
            "12.0",
            "2026-01-02T10:00:00Z"
        );
        Transaction second = persistTransaction(
            user,
            btc,
            kraken,
            TransactionType.BUY,
            "1",
            "1",
            "50000",
            "50000",
            "2026-01-03T10:00:00Z"
        );
        persistTransaction(
            otherUser,
            btc,
            kraken,
            TransactionType.BUY,
            "2",
            "2",
            "51000",
            "102000",
            "2026-01-04T10:00:00Z"
        );

        Transaction matchedBuy = persistTransaction(user, ada, binance, TransactionType.BUY,
            "1", "1", "5", "5", "2026-01-05T10:00:00Z");
        Transaction matchedSell = persistTransaction(user, ada, binance, TransactionType.SELL,
            "1", "1", "6", "6", "2026-01-06T10:00:00Z");
        persistTransaction(user, ada, binance, TransactionType.SELL,
            "2", "2", "5", "10", "2026-01-07T10:00:00Z");

        var sort = Sort.by(
            Sort.Order.asc("exchange.name"),
            Sort.Order.asc("asset.symbol"),
            Sort.Order.desc("transactionDate")
        );
        Set<UUID> matchedIds = Set.of(matchedBuy.getId(), matchedSell.getId());
        var firstPage = transactionRepository.findOpenTransactions(
            user.getId(), null, null, null, matchedIds, PageRequest.of(0, 1, sort),
            null
        );
        var secondPage = transactionRepository.findOpenTransactions(
            user.getId(), null, null, null, matchedIds, PageRequest.of(1, 1, sort),
            null
        );

        assertEquals(2, firstPage.getTotalElements());
        assertEquals(2, firstPage.getTotalPages());
        assertEquals(2, secondPage.getTotalElements());
        assertEquals(List.of(first.getId()), firstPage.getContent().stream().map(Transaction::getId).toList());
        assertEquals(List.of(second.getId()), secondPage.getContent().stream().map(Transaction::getId).toList());
    }

    @Test
    void findOpenTransactionsSupportsIndependentDateBoundsAndSearch() {
        User user = persistUser("tx-date");
        Asset btc = persistAsset("BTCD", "Bitcoin Date");
        Exchange coinbase = persistExchange("Coinbase Date", "CBD");

        Transaction beforeWindow = persistTransaction(
            user,
            btc,
            coinbase,
            TransactionType.BUY,
            "1",
            "1",
            "40000",
            "40000",
            "2025-12-31T23:00:00Z"
        );
        Transaction insideWindow = persistTransaction(
            user,
            btc,
            coinbase,
            TransactionType.BUY,
            "1",
            "1",
            "41000",
            "41000",
            "2026-01-01T12:00:00Z"
        );
        Transaction afterWindow = persistTransaction(
            user,
            btc,
            coinbase,
            TransactionType.BUY,
            "1",
            "1",
            "42000",
            "42000",
            "2026-01-03T12:00:00Z"
        );

        var fromOnlyPage = transactionRepository.findOpenTransactions(
            user.getId(),
            null,
            OffsetDateTime.parse("2026-01-01T00:00:00Z"),
            null,
            Set.of(),
            PageRequest.of(0, 20, Sort.by(Sort.Order.asc("transactionDate"))),
            null
        );
        var toOnlyPage = transactionRepository.findOpenTransactions(
            user.getId(),
            null,
            null,
            OffsetDateTime.parse("2026-01-02T00:00:00Z"),
            Set.of(),
            PageRequest.of(0, 20, Sort.by(Sort.Order.asc("transactionDate"))),
            null
        );
        var filteredPage = transactionRepository.findOpenTransactions(
            user.getId(),
            "%bit%",
            OffsetDateTime.parse("2026-01-01T00:00:00Z"),
            OffsetDateTime.parse("2026-01-02T00:00:00Z"),
            Set.of(),
            PageRequest.of(0, 20, Sort.by(Sort.Order.asc("transactionDate"))),
            null
        );

        assertEquals(List.of(insideWindow.getId(), afterWindow.getId()), fromOnlyPage.getContent().stream().map(Transaction::getId).toList());
        assertEquals(List.of(beforeWindow.getId(), insideWindow.getId()), toOnlyPage.getContent().stream().map(Transaction::getId).toList());
        assertEquals(List.of(insideWindow.getId()), filteredPage.getContent().stream().map(Transaction::getId).toList());
    }

    @Test
    void openTransactionsSortTimestampsBeforePaginatingExactAssetResults() {
        User user = persistUser("tx-exact");
        Asset btc = persistAsset("BTCX", "Bitcoin Exact");
        Asset wrapped = persistAsset("WBTCX", "Wrapped Bitcoin Exact");
        Exchange exchange = persistExchange("Exact Exchange", "BTCX");

        Transaction older = persistTransaction(user, btc, exchange, TransactionType.BUY,
            "1", "1", "10", "10", "2026-02-13T01:00:00+05:00");
        Transaction newer = persistTransaction(user, btc, exchange, TransactionType.BUY,
            "1", "1", "10", "10", "2026-02-12T21:00:00Z");
        persistTransaction(user, wrapped, exchange, TransactionType.BUY,
            "1", "1", "10", "10", "2026-02-14T00:00:00Z");

        var sort = Sort.by(Sort.Order.desc("transactionDate").nullsLast(), Sort.Order.asc("id"));
        var firstPage = transactionRepository.findOpenTransactions(
            user.getId(), null, null, null, Set.of(), PageRequest.of(0, 1, sort), "BTCX"
        );
        var secondPage = transactionRepository.findOpenTransactions(
            user.getId(), null, null, null, Set.of(), PageRequest.of(1, 1, sort), "BTCX"
        );

        assertEquals(2, firstPage.getTotalElements());
        assertEquals(2, secondPage.getTotalElements());
        assertEquals(List.of(newer.getId()), firstPage.getContent().stream().map(Transaction::getId).toList());
        assertEquals(List.of(older.getId()), secondPage.getContent().stream().map(Transaction::getId).toList());
    }

    @Test
    void summarizeByAssetAndStatusReturnsGroupedRowsWithoutNullableFilters() {
        User user = persistUser("acc-summary");
        Asset ada = persistAsset("ADAS", "Ada Summary");
        Asset btc = persistAsset("BTCS", "Bitcoin Summary");
        Exchange exchange = persistExchange("Summary Exchange", "SUM");

        Transaction adaExit = persistTransaction(
            user,
            ada,
            exchange,
            TransactionType.SELL,
            "1.0",
            "1.0",
            "2.0",
            "2.0",
            "2026-02-01T10:00:00Z"
        );
        Transaction adaReentry = persistTransaction(
            user,
            ada,
            exchange,
            TransactionType.BUY,
            "1.1",
            "1.1",
            "1.8",
            "1.98",
            "2026-02-02T10:00:00Z"
        );
        Transaction btcExit = persistTransaction(
            user,
            btc,
            exchange,
            TransactionType.SELL,
            "2.0",
            "2.0",
            "5.0",
            "10.0",
            "2026-02-03T10:00:00Z"
        );
        Transaction btcReentry = persistTransaction(
            user,
            btc,
            exchange,
            TransactionType.BUY,
            "2.4",
            "2.4",
            "4.0",
            "9.6",
            "2026-02-04T10:00:00Z"
        );
        persistAccumulationTrade(user, ada, adaExit, adaReentry, AccumulationTradeStatus.CLOSED, "1.0", "1.1");
        persistAccumulationTrade(user, btc, btcExit, btcReentry, AccumulationTradeStatus.CLOSED, "2.0", "2.4");

        List<UUID> assetIds = accumulationTradeRepository.summarizeByAssetAndStatus(
            user.getId(),
            AccumulationTradeStatus.CLOSED
        ).stream().map(row -> row.getAssetId()).toList();

        assertEquals(Set.of(ada.getId(), btc.getId()), new HashSet<>(assetIds));
    }

    @Test
    void summarizeByAssetAndStatusAndAssetIdFiltersToSingleAsset() {
        User user = persistUser("acc-asset");
        Asset ada = persistAsset("ADAF", "Ada Filter");
        Asset btc = persistAsset("BTCF", "Bitcoin Filter");
        Exchange exchange = persistExchange("Filter Exchange", "FIL");

        Transaction adaExit = persistTransaction(
            user,
            ada,
            exchange,
            TransactionType.SELL,
            "1.5",
            "1.5",
            "2.0",
            "3.0",
            "2026-03-01T10:00:00Z"
        );
        Transaction adaReentry = persistTransaction(
            user,
            ada,
            exchange,
            TransactionType.BUY,
            "1.7",
            "1.7",
            "1.7",
            "2.89",
            "2026-03-02T10:00:00Z"
        );
        Transaction btcExit = persistTransaction(
            user,
            btc,
            exchange,
            TransactionType.SELL,
            "3.0",
            "3.0",
            "4.0",
            "12.0",
            "2026-03-03T10:00:00Z"
        );
        Transaction btcReentry = persistTransaction(
            user,
            btc,
            exchange,
            TransactionType.BUY,
            "3.2",
            "3.2",
            "3.8",
            "12.16",
            "2026-03-04T10:00:00Z"
        );
        persistAccumulationTrade(user, ada, adaExit, adaReentry, AccumulationTradeStatus.CLOSED, "1.5", "1.7");
        persistAccumulationTrade(user, btc, btcExit, btcReentry, AccumulationTradeStatus.CLOSED, "3.0", "3.2");

        var rows = accumulationTradeRepository.summarizeByAssetAndStatusAndAssetId(
            user.getId(),
            AccumulationTradeStatus.CLOSED,
            btc.getId()
        );

        assertEquals(1, rows.size());
        assertEquals(btc.getId(), rows.get(0).getAssetId());
        assertEquals(0, rows.get(0).getTotalAccumulationDelta().compareTo(new BigDecimal("0.2")));
    }

    @Test
    void findByUserIdAndSearchMatchesRowsWithoutNullableNullGuard() {
        User user = persistUser("peak-search");
        Asset matchAsset = persistAsset("MATX", "Matching Asset");
        Asset otherAsset = persistAsset("ELSE", "Else Asset");
        Transaction lastBuy = persistTransaction(
            user,
            matchAsset,
            persistExchange("Peak Exchange", "PEX"),
            TransactionType.BUY,
            "1",
            "1",
            "10",
            "10",
            "2026-04-01T10:00:00Z"
        );
        PricePeak triggeredPeak = pricePeakRepository.findByUser_IdAndAsset_Id(user.getId(), matchAsset.getId())
            .orElseThrow();
        triggeredPeak.setPeakPrice(new BigDecimal("11.5"));
        triggeredPeak.setPeakTimestamp(OffsetDateTime.parse("2026-04-02T10:00:00Z"));
        triggeredPeak.setUpdatedAt(OffsetDateTime.parse("2026-04-02T10:00:00Z"));
        entityManager.persistAndFlush(triggeredPeak);
        persistPricePeak(user, otherAsset, null, "2.5", "2026-04-03T10:00:00Z");

        List<PricePeak> rows = pricePeakRepository.findByUser_IdAndSearch(user.getId(), "%mat%");

        assertEquals(1, rows.size());
        assertEquals(matchAsset.getId(), rows.get(0).getAsset().getId());
    }

    private User persistUser(String suffix) {
        User user = new User();
        user.setEmail(suffix + "@example.com");
        user.setUsername(suffix);
        user.setPasswordHash("hash");
        user.setAuthProvider(AuthProvider.LOCAL);
        user.setEnabled(Boolean.TRUE);
        user.setCreatedAt(OffsetDateTime.parse("2026-01-01T00:00:00Z"));
        user.setUpdatedAt(OffsetDateTime.parse("2026-01-01T00:00:00Z"));
        return entityManager.persistAndFlush(user);
    }

    private Asset persistAsset(String symbol, String name) {
        Asset asset = new Asset();
        asset.setSymbol(symbol);
        asset.setName(name);
        return entityManager.persistAndFlush(asset);
    }

    private Exchange persistExchange(String name, String symbol) {
        Exchange exchange = new Exchange();
        exchange.setName(name);
        exchange.setSymbol(symbol);
        return entityManager.persistAndFlush(exchange);
    }

    private Transaction persistTransaction(
        User user,
        Asset asset,
        Exchange exchange,
        TransactionType type,
        String grossAmount,
        String netAmount,
        String unitPriceUsd,
        String totalSpentUsd,
        String transactionDate
    ) {
        Transaction transaction = new Transaction();
        transaction.setUser(user);
        transaction.setAsset(asset);
        transaction.setExchange(exchange);
        transaction.setTransactionType(type);
        transaction.setGrossAmount(new BigDecimal(grossAmount));
        transaction.setNetAmount(new BigDecimal(netAmount));
        transaction.setUnitPriceUsd(new BigDecimal(unitPriceUsd));
        transaction.setTotalSpentUsd(new BigDecimal(totalSpentUsd));
        transaction.setTransactionDate(OffsetDateTime.parse(transactionDate));
        return entityManager.persistAndFlush(transaction);
    }

    private Transaction persistPortfolioSell(
        User user,
        Asset asset,
        Exchange exchange,
        String grossAmount,
        String netAmount,
        String unitPriceUsd,
        String totalSpentUsd,
        String realizedPnl,
        String transactionDate
    ) {
        Transaction sell = persistTransaction(user, asset, exchange, TransactionType.SELL,
            grossAmount, netAmount, unitPriceUsd, totalSpentUsd, transactionDate);
        sell.setRealizedPnl(new BigDecimal(realizedPnl));
        entityManager.flush();
        return sell;
    }

    private void assertRawPortfolioResidual(
        User user,
        Asset asset,
        Exchange exchange,
        String quantity,
        String costBasis
    ) {
        Object[] raw = (Object[]) entityManager.getEntityManager().createNativeQuery("""
            SELECT
                SUM(CASE WHEN transaction_type = 'BUY' THEN net_amount ELSE -gross_amount END)::text,
                SUM(CASE WHEN transaction_type = 'BUY' THEN total_spent_usd
                         ELSE -(total_spent_usd - COALESCE(realized_pnl, 0)) END)::text
            FROM transactions
            WHERE user_id = :userId AND asset_id = :assetId AND exchange_id = :exchangeId
            """)
            .setParameter("userId", user.getId())
            .setParameter("assetId", asset.getId())
            .setParameter("exchangeId", exchange.getId())
            .getSingleResult();
        assertEquals(quantity, raw[0]);
        assertEquals(costBasis, raw[1]);
    }

    private AccumulationTrade persistAccumulationTrade(
        User user,
        Asset asset,
        Transaction exitTransaction,
        Transaction reentryTransaction,
        AccumulationTradeStatus status,
        String oldCoinAmount,
        String newCoinAmount
    ) {
        AccumulationTrade trade = new AccumulationTrade();
        trade.setUser(user);
        trade.setAsset(asset);
        trade.setExitTransaction(exitTransaction);
        trade.setReentryTransaction(reentryTransaction);
        trade.setStatus(status);
        trade.setOldCoinAmount(new BigDecimal(oldCoinAmount));
        trade.setNewCoinAmount(new BigDecimal(newCoinAmount));
        trade.setExitPriceUsd(exitTransaction.getUnitPriceUsd());
        trade.setReentryPriceUsd(reentryTransaction.getUnitPriceUsd());
        trade.setCreatedAt(OffsetDateTime.parse("2026-02-01T00:00:00Z"));
        trade.setClosedAt(OffsetDateTime.parse("2026-02-02T00:00:00Z"));
        return entityManager.persistAndFlush(trade);
    }

    private PricePeak persistPricePeak(
        User user,
        Asset asset,
        Transaction lastBuyTransaction,
        String peakPrice,
        String peakTimestamp
    ) {
        PricePeak peak = new PricePeak();
        peak.setUser(user);
        peak.setAsset(asset);
        peak.setLastBuyTransaction(lastBuyTransaction);
        peak.setPeakPrice(new BigDecimal(peakPrice));
        peak.setPeakTimestamp(OffsetDateTime.parse(peakTimestamp));
        peak.setActive(Boolean.TRUE);
        peak.setCreatedAt(OffsetDateTime.parse("2026-04-01T00:00:00Z"));
        peak.setUpdatedAt(OffsetDateTime.parse("2026-04-01T00:00:00Z"));
        return entityManager.persistAndFlush(peak);
    }
}
