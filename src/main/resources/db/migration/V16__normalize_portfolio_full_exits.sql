CREATE OR REPLACE VIEW user_portfolio_performance AS
WITH RECURSIVE ordered AS (
    SELECT
        t.user_id,
        t.asset_id,
        t.exchange_id,
        t.transaction_type,
        t.net_amount,
        t.gross_amount,
        t.total_spent_usd,
        t.realized_pnl,
        ROW_NUMBER() OVER (
            PARTITION BY t.user_id, t.asset_id, t.exchange_id
            ORDER BY t.transaction_date NULLS FIRST, t.id
        ) AS position
    FROM transactions t
), balances AS (
    SELECT
        o.user_id,
        o.asset_id,
        o.exchange_id,
        o.position,
        CASE
            WHEN o.transaction_type = 'BUY' THEN o.net_amount::numeric
            ELSE -o.gross_amount::numeric
        END AS current_balance,
        CASE
            WHEN o.transaction_type = 'BUY' THEN o.total_spent_usd::numeric
            ELSE -(o.total_spent_usd - COALESCE(o.realized_pnl, 0))::numeric
        END AS total_invested_usd
    FROM ordered o
    WHERE o.position = 1

    UNION ALL

    SELECT
        o.user_id,
        o.asset_id,
        o.exchange_id,
        o.position,
        CASE
            WHEN o.transaction_type = 'SELL'
                AND b.current_balance > 0
                AND ABS(b.current_balance - o.gross_amount) <= 0.000000000001
            THEN 0::numeric
            WHEN o.transaction_type = 'BUY' THEN b.current_balance + o.net_amount
            ELSE b.current_balance - o.gross_amount
        END AS current_balance,
        CASE
            WHEN o.transaction_type = 'SELL'
                AND b.current_balance > 0
                AND ABS(b.current_balance - o.gross_amount) <= 0.000000000001
            THEN 0::numeric
            WHEN o.transaction_type = 'BUY' THEN b.total_invested_usd + o.total_spent_usd
            ELSE b.total_invested_usd - (o.total_spent_usd - COALESCE(o.realized_pnl, 0))
        END AS total_invested_usd
    FROM balances b
    JOIN ordered o
      ON o.user_id = b.user_id
     AND o.asset_id = b.asset_id
     AND o.exchange_id = b.exchange_id
     AND o.position = b.position + 1
), latest AS (
    SELECT DISTINCT ON (user_id, asset_id, exchange_id)
        user_id,
        asset_id,
        exchange_id,
        current_balance,
        total_invested_usd
    FROM balances
    ORDER BY user_id, asset_id, exchange_id, position DESC
)
SELECT
    l.user_id,
    a.symbol,
    e.name AS exchange,
    l.current_balance,
    l.total_invested_usd,
    CASE
        WHEN l.current_balance > 0 THEN l.total_invested_usd / l.current_balance
        ELSE 0
    END AS avg_buy_price
FROM latest l
JOIN assets a ON a.id = l.asset_id
JOIN exchanges e ON e.id = l.exchange_id;
