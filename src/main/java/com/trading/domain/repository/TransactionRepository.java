package com.trading.domain.repository;

import com.trading.domain.entity.Transaction;
import com.trading.domain.entity.Asset;
import com.trading.domain.projection.UserAssetLatestPriceProjection;
import com.trading.domain.projection.UserAssetRealizedPnlProjection;
import com.trading.domain.projection.UserAssetSummaryProjection;
import com.trading.domain.projection.SellOpportunityProjection;
import com.trading.domain.projection.UserPortfolioPerformanceProjection;
import com.trading.domain.enums.TransactionType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.time.OffsetDateTime;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, UUID>, TransactionRepositoryCustom {

    List<Transaction> findAllByUser_IdOrderByTransactionDateDesc(UUID userId);

    List<Transaction> findAllByUser_IdAndAsset_IdOrderByTransactionDateDesc(UUID userId, UUID assetId);

    List<Transaction> findAllByUser_IdAndAsset_IdAndTransactionTypeOrderByTransactionDateDesc(
        UUID userId,
        UUID assetId,
        TransactionType transactionType
    );

    List<Transaction> findAllByUser_IdAndIdIn(UUID userId, Collection<UUID> ids);

    Optional<Transaction> findByIdAndUser_Id(UUID transactionId, UUID userId);

    @Query(
        """
            select distinct tx.asset
            from Transaction tx
            where tx.user.id = :userId
              and tx.transactionType = com.trading.domain.enums.TransactionType.BUY
            """
    )
    List<Asset> findDistinctInvestedAssetsByUserId(@Param("userId") UUID userId);

    @Query(
        """
            select min(tx.transactionDate)
            from Transaction tx
            where tx.user.id = :userId
              and tx.asset.id = :assetId
              and tx.transactionType = com.trading.domain.enums.TransactionType.BUY
            """
    )
    OffsetDateTime findEarliestBuyTransactionDate(
        @Param("userId") UUID userId,
        @Param("assetId") UUID assetId
    );

    @Query(
        value = """
            SELECT
                upp.user_id AS userId,
                upp.symbol AS symbol,
                upp.exchange AS exchange,
                upp.current_balance AS currentBalance,
                upp.total_invested_usd AS totalInvestedUsd,
                upp.avg_buy_price AS avgBuyPrice
            FROM user_portfolio_performance upp
            WHERE upp.user_id = :userId
            """,
        nativeQuery = true
    )
    List<UserPortfolioPerformanceProjection> findPortfolioPerformanceByUserId(@Param("userId") UUID userId);

    @Query(
        value = """
            SELECT DISTINCT ON (a.symbol, e.name)
                a.symbol AS symbol,
                e.name AS exchange,
                t.unit_price_usd AS latestUnitPriceUsd
            FROM transactions t
            JOIN assets a ON a.id = t.asset_id
            JOIN exchanges e ON e.id = t.exchange_id
            WHERE t.user_id = :userId
            ORDER BY a.symbol, e.name, t.transaction_date DESC, t.id DESC
            """,
        nativeQuery = true
    )
    List<UserAssetLatestPriceProjection> findLatestUnitPricesByUserId(@Param("userId") UUID userId);

    @Query(
        value = """
            SELECT
                a.symbol AS symbol,
                e.name AS exchange,
                COALESCE(SUM(t.realized_pnl), 0) AS realizedPnl
            FROM transactions t
            JOIN assets a ON a.id = t.asset_id
            JOIN exchanges e ON e.id = t.exchange_id
            WHERE t.user_id = :userId
            GROUP BY a.symbol, e.name
            """,
        nativeQuery = true
    )
    List<UserAssetRealizedPnlProjection> findRealizedPnlByUserId(@Param("userId") UUID userId);

    @Query(
        value = """
            WITH positions AS (
                SELECT
                    symbol,
                    SUM(current_balance) AS net_quantity,
                    SUM(total_invested_usd) AS total_invested
                FROM user_portfolio_performance
                WHERE user_id = :userId
                GROUP BY symbol
            ), realized AS (
                SELECT
                    a.symbol,
                    SUM(COALESCE(t.realized_pnl, 0)) AS realized_pnl
                FROM transactions t
                JOIN assets a ON a.id = t.asset_id
                WHERE t.user_id = :userId
                  AND t.transaction_type = 'SELL'
                GROUP BY a.symbol
            )
            SELECT
                a.name AS assetName,
                a.symbol AS assetSymbol,
                p.net_quantity AS netQuantity,
                p.total_invested AS totalInvested,
                COALESCE(r.realized_pnl, 0) AS totalRealizedProfit
            FROM positions p
            JOIN assets a ON a.symbol = p.symbol
            LEFT JOIN realized r ON r.symbol = p.symbol
            WHERE p.net_quantity <> 0 OR COALESCE(r.realized_pnl, 0) <> 0
            ORDER BY a.symbol
            """,
        nativeQuery = true
    )
    List<UserAssetSummaryProjection> findAssetSummariesByUserId(@Param("userId") UUID userId);

    @Query(
        value = """
            SELECT
                so.user_id AS userId,
                so.transaction_id AS transactionId,
                so.symbol AS symbol,
                so.asset_name AS assetName,
                so.transaction_type AS transactionType,
                so.buy_price AS buyPrice,
                so.coin_amount AS coinAmount,
                so.threshold_percent AS thresholdPercent,
                so.target_sell_price AS targetSellPrice
            FROM sell_opportunities so
            WHERE so.user_id = :userId
            """,
        nativeQuery = true
    )
    List<SellOpportunityProjection> findSellOpportunitiesByUserId(@Param("userId") UUID userId);
}
