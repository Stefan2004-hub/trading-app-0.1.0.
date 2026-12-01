package com.trading.dto.portfolio;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record PortfolioSummaryResponse(
    BigDecimal totalInvestedUsd,
    BigDecimal totalCurrentValueUsd,
    BigDecimal totalUnrealizedPnlUsd,
    BigDecimal totalUnrealizedPnlPercent,
    BigDecimal totalRealizedPnlUsd,
    BigDecimal totalPnlUsd,
    BigDecimal totalPnlPercent,
    Map<String, BigDecimal> totalPnlPercentByAsset,
    Map<String, BigDecimal> totalPnlPercentByExchange,
    Map<String, BigDecimal> unrealizedPnlPercentByAsset,
    Map<String, BigDecimal> unrealizedPnlPercentByExchange,
    List<PortfolioAssetPerformanceResponse> assets
) {
}
