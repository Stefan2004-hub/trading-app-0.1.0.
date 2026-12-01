package com.trading.service.portfolio;

import com.trading.domain.projection.UserAssetLatestPriceProjection;
import com.trading.domain.projection.UserAssetRealizedPnlProjection;
import com.trading.domain.projection.UserAssetSummaryProjection;
import com.trading.domain.projection.UserPortfolioPerformanceProjection;
import com.trading.domain.repository.TransactionRepository;
import com.trading.dto.portfolio.AssetSummaryDTO;
import com.trading.dto.portfolio.PortfolioAssetPerformanceResponse;
import com.trading.dto.portfolio.PortfolioSummaryResponse;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class PortfolioServiceImpl implements PortfolioService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final TransactionRepository transactionRepository;

    public PortfolioServiceImpl(TransactionRepository transactionRepository) {
        this.transactionRepository = transactionRepository;
    }

    @Override
    public PortfolioSummaryResponse getSummary(UUID userId) {
        Objects.requireNonNull(userId, "userId is required");
        List<PortfolioAssetPerformanceResponse> performance = getPerformance(userId);

        BigDecimal totalInvested = performance.stream()
            .map(PortfolioAssetPerformanceResponse::totalInvestedUsd)
            .reduce(ZERO, BigDecimal::add);
        BigDecimal totalCurrentValue = performance.stream()
            .map(PortfolioAssetPerformanceResponse::currentValueUsd)
            .reduce(ZERO, BigDecimal::add);
        BigDecimal totalUnrealized = performance.stream()
            .map(PortfolioAssetPerformanceResponse::unrealizedPnlUsd)
            .reduce(ZERO, BigDecimal::add);
        BigDecimal totalRealized = performance.stream()
            .map(PortfolioAssetPerformanceResponse::realizedPnlUsd)
            .reduce(ZERO, BigDecimal::add);
        BigDecimal totalPnl = totalUnrealized.add(totalRealized);
        BigDecimal openBasis = performance.stream()
            .filter(row -> row.currentBalance().compareTo(ZERO) > 0)
            .map(PortfolioAssetPerformanceResponse::totalInvestedUsd)
            .reduce(ZERO, BigDecimal::add);
        BigDecimal openUnrealized = performance.stream()
            .filter(row -> row.currentBalance().compareTo(ZERO) > 0)
            .map(PortfolioAssetPerformanceResponse::unrealizedPnlUsd)
            .reduce(ZERO, BigDecimal::add);

        return new PortfolioSummaryResponse(
            totalInvested,
            totalCurrentValue,
            totalUnrealized,
            unrealizedPercentage(openUnrealized, openBasis),
            totalRealized,
            totalPnl,
            percentage(totalPnl, totalInvested),
            groupedPercentages(performance, row -> row.symbol().toUpperCase(Locale.ROOT)),
            groupedPercentages(performance, row -> exchangeLabel(row.exchange())),
            groupedUnrealizedPercentages(performance, row -> row.symbol().toUpperCase(Locale.ROOT)),
            groupedUnrealizedPercentages(performance, row -> exchangeLabel(row.exchange())),
            performance
        );
    }

    @Override
    public List<PortfolioAssetPerformanceResponse> getPerformance(UUID userId) {
        Objects.requireNonNull(userId, "userId is required");

        List<UserPortfolioPerformanceProjection> rows = transactionRepository.findPortfolioPerformanceByUserId(userId);
        Map<String, BigDecimal> latestPrices = transactionRepository.findLatestUnitPricesByUserId(userId).stream()
            .collect(
                Collectors.toMap(
                    row -> key(row.getSymbol(), row.getExchange()),
                    UserAssetLatestPriceProjection::getLatestUnitPriceUsd,
                    (first, ignored) -> first
                )
            );
        Map<String, BigDecimal> realizedPnlByAsset = transactionRepository.findRealizedPnlByUserId(userId).stream()
            .collect(
                Collectors.toMap(
                    row -> key(row.getSymbol(), row.getExchange()),
                    UserAssetRealizedPnlProjection::getRealizedPnl,
                    BigDecimal::add
                )
            );

        return rows.stream()
            .map(row -> toPerformanceRow(row, latestPrices, realizedPnlByAsset))
            .toList();
    }

    @Override
    @Cacheable(cacheNames = "portfolioAssetSummary", key = "#userId")
    public List<AssetSummaryDTO> getAssetSummary(UUID userId) {
        Objects.requireNonNull(userId, "userId is required");
        return transactionRepository.findAssetSummariesByUserId(userId).stream()
            .map(PortfolioServiceImpl::toAssetSummary)
            .toList();
    }

    private static PortfolioAssetPerformanceResponse toPerformanceRow(
        UserPortfolioPerformanceProjection row,
        Map<String, BigDecimal> latestPrices,
        Map<String, BigDecimal> realizedPnlByAsset
    ) {
        BigDecimal currentBalance = nullSafe(row.getCurrentBalance());
        BigDecimal totalInvested = nullSafe(row.getTotalInvestedUsd());
        BigDecimal avgBuyPrice = nullSafe(row.getAvgBuyPrice());

        String assetKey = key(row.getSymbol(), row.getExchange());
        BigDecimal currentUnitPrice = latestPrices.getOrDefault(assetKey, avgBuyPrice);
        BigDecimal currentValue = currentBalance.multiply(currentUnitPrice);
        BigDecimal unrealizedPnl = currentValue.subtract(totalInvested);
        BigDecimal unrealizedPnlPercent = currentBalance.compareTo(ZERO) > 0
            ? unrealizedPercentage(unrealizedPnl, totalInvested) : null;
        BigDecimal realizedPnl = nullSafe(realizedPnlByAsset.get(assetKey));
        BigDecimal totalPnl = unrealizedPnl.add(realizedPnl);

        return new PortfolioAssetPerformanceResponse(
            row.getSymbol(),
            row.getExchange(),
            currentBalance,
            totalInvested,
            avgBuyPrice,
            currentUnitPrice,
            currentValue,
            unrealizedPnl,
            unrealizedPnlPercent,
            realizedPnl,
            totalPnl,
            percentage(totalPnl, totalInvested)
        );
    }

    private static Map<String, BigDecimal> groupedPercentages(
        List<PortfolioAssetPerformanceResponse> performance,
        Function<PortfolioAssetPerformanceResponse, String> groupKey
    ) {
        Map<String, BigDecimal[]> totals = new LinkedHashMap<>();
        for (PortfolioAssetPerformanceResponse row : performance) {
            BigDecimal[] amounts = totals.computeIfAbsent(groupKey.apply(row), ignored -> new BigDecimal[] { ZERO, ZERO });
            amounts[0] = amounts[0].add(row.totalPnlUsd());
            amounts[1] = amounts[1].add(row.totalInvestedUsd());
        }

        Map<String, BigDecimal> percentages = new LinkedHashMap<>();
        totals.forEach((key, amounts) -> percentages.put(key, percentage(amounts[0], amounts[1])));
        return percentages;
    }

    private static Map<String, BigDecimal> groupedUnrealizedPercentages(
        List<PortfolioAssetPerformanceResponse> performance,
        Function<PortfolioAssetPerformanceResponse, String> groupKey
    ) {
        Map<String, BigDecimal[]> totals = new LinkedHashMap<>();
        for (PortfolioAssetPerformanceResponse row : performance) {
            BigDecimal[] amounts = totals.computeIfAbsent(groupKey.apply(row), ignored -> new BigDecimal[] { ZERO, ZERO });
            if (row.currentBalance().compareTo(ZERO) > 0) {
                amounts[0] = amounts[0].add(row.unrealizedPnlUsd());
                amounts[1] = amounts[1].add(row.totalInvestedUsd());
            }
        }

        Map<String, BigDecimal> percentages = new LinkedHashMap<>();
        totals.forEach((key, amounts) -> percentages.put(key, unrealizedPercentage(amounts[0], amounts[1])));
        return percentages;
    }

    private static String exchangeLabel(String exchange) {
        return exchange == null || exchange.isBlank() ? "Unknown Exchange" : exchange.trim();
    }

    private static BigDecimal nullSafe(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private static AssetSummaryDTO toAssetSummary(UserAssetSummaryProjection row) {
        return new AssetSummaryDTO(
            row.getAssetName(),
            row.getAssetSymbol(),
            nullSafe(row.getNetQuantity()),
            nullSafe(row.getTotalInvested()),
            nullSafe(row.getTotalRealizedProfit())
        );
    }

    private static String key(String symbol, String exchange) {
        return symbol + "::" + exchange;
    }

    private static BigDecimal percentage(BigDecimal value, BigDecimal base) {
        if (base == null || base.compareTo(ZERO) == 0) {
            return ZERO;
        }
        return value.divide(base, 8, RoundingMode.HALF_UP).multiply(HUNDRED);
    }

    private static BigDecimal unrealizedPercentage(BigDecimal value, BigDecimal base) {
        return base.compareTo(ZERO) == 0 ? null : percentage(value, base);
    }
}
