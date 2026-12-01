CREATE OR REPLACE VIEW user_portfolio_performance AS
WITH RECURSIVE ordered AS (
    SELECT
        t.user_id, t.asset_id, t.exchange_id, t.transaction_type,
        t.net_amount, t.gross_amount, t.total_spent_usd, t.realized_pnl,
        ROW_NUMBER() OVER (
            PARTITION BY t.user_id, t.asset_id
            ORDER BY t.transaction_date NULLS FIRST, t.id
        ) AS position
    FROM transactions t
), balances AS (
    SELECT
        user_id, asset_id, 0::bigint AS position,
        '{}'::jsonb AS exchange_quantities,
        0::numeric AS asset_quantity,
        0::numeric AS asset_basis
    FROM ordered
    WHERE position = 1

    UNION ALL

    SELECT
        b.user_id, b.asset_id, o.position,
        jsonb_set(b.exchange_quantities, ARRAY[o.exchange_id::text], to_jsonb(next_pair.quantity)),
        b.asset_quantity + next_pair.quantity - previous_pair.quantity,
        CASE
            WHEN b.asset_quantity + next_pair.quantity - previous_pair.quantity = 0 THEN 0::numeric
            WHEN o.transaction_type = 'BUY' THEN b.asset_basis + o.total_spent_usd
            ELSE b.asset_basis - (o.total_spent_usd - COALESCE(o.realized_pnl, 0))
        END
    FROM balances b
    JOIN ordered o
      ON o.user_id = b.user_id AND o.asset_id = b.asset_id
     AND o.position = b.position + 1
    CROSS JOIN LATERAL (
        SELECT COALESCE((b.exchange_quantities ->> o.exchange_id::text)::numeric, 0) AS quantity
    ) previous_pair
    CROSS JOIN LATERAL (
        SELECT CASE
            WHEN o.transaction_type = 'BUY' THEN previous_pair.quantity + o.net_amount
            WHEN previous_pair.quantity > 0
                 AND ABS(previous_pair.quantity - o.gross_amount) <= 0.000000000001
                 AND ABS(previous_pair.quantity - o.gross_amount) <= previous_pair.quantity * 0.000001
                THEN 0::numeric
            ELSE previous_pair.quantity - o.gross_amount
        END AS quantity
    ) next_pair
), latest AS (
    SELECT DISTINCT ON (user_id, asset_id)
        user_id, asset_id, exchange_quantities, asset_quantity, asset_basis
    FROM balances
    ORDER BY user_id, asset_id, position DESC
), exchange_balances AS (
    SELECT
        l.user_id, l.asset_id, q.key::uuid AS exchange_id,
        q.value::numeric AS current_balance,
        l.asset_basis
    FROM latest l
    CROSS JOIN LATERAL jsonb_each_text(l.exchange_quantities) q
), positive_balances AS (
    SELECT
        eb.*,
        SUM(CASE WHEN eb.current_balance > 0 THEN eb.current_balance ELSE 0::numeric END)
            OVER (PARTITION BY eb.user_id, eb.asset_id) AS positive_quantity
    FROM exchange_balances eb
), positions AS (
    SELECT
        pb.user_id, pb.asset_id, pb.exchange_id, pb.current_balance,
        CASE WHEN pb.current_balance > 0 AND pb.positive_quantity > 0
             THEN pb.asset_basis * pb.current_balance / pb.positive_quantity
             ELSE 0::numeric
        END AS total_invested_usd
    FROM positive_balances pb
)
SELECT
    p.user_id, a.symbol, e.name AS exchange,
    p.current_balance, p.total_invested_usd,
    CASE WHEN p.current_balance > 0
         THEN p.total_invested_usd / p.current_balance
         ELSE 0::numeric
    END AS avg_buy_price
FROM positions p
JOIN assets a ON a.id = p.asset_id
JOIN exchanges e ON e.id = p.exchange_id;
