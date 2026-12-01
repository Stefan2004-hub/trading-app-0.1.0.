import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { useAssetSpotPrices } from '../hooks/useAssetSpotPrices';
import type { AssetPriceState } from '../hooks/useAssetSpotPrices';
import type { AssetSummary, DashboardGroupingMode, PortfolioAssetPerformance, SortDirection } from '../types/trading';
import { formatNumber, formatUsd } from '../utils/format';

interface OpenPortfolioSectionProps {
  assetSummary: AssetSummary[];
  performance: PortfolioAssetPerformance[];
  groupingMode: DashboardGroupingMode;
}

function formatPercent(value: number): string {
  return `${formatNumber(value.toFixed(2))}%`;
}

function spotUnrealizedPercent(marketValue: number | null, remainingBasis: number): number | null {
  if (marketValue === null || !Number.isFinite(marketValue) || !Number.isFinite(remainingBasis) || remainingBasis <= 0) {
    return null;
  }
  return ((marketValue - remainingBasis) / remainingBasis) * 100;
}

function displayUnrealizedPercent(value: number | null): { text: string; className: string } {
  if (value === null || !Number.isFinite(value)) {
    return { text: '—', className: '' };
  }
  return {
    text: `${new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(value)}%`,
    className: value > 0 ? 'pnl-positive' : value < 0 ? 'pnl-negative' : ''
  };
}

interface BasePerformanceRow {
  symbol: string;
  exchange: string;
  currentBalance: number;
  totalInvestedUsd: number;
  realizedPnlUsd: number;
}

interface AssetViewRow {
  assetName: string;
  symbol: string;
  netAmount: number;
  usdInvested: number;
  realizedProfit: number;
  currentPrice: number | null;
  currentValue: number | null;
  unrealizedPercent: number | null;
  priceState?: AssetPriceState;
}

interface ExchangeViewRow {
  exchangeName: string;
  usdInvested: number;
  totalValueUsd: number | null;
  realizedProfitUsd: number;
  portfolioPercent: number | null;
  unrealizedPercent: number | null;
}

interface SortColumn<Key> {
  key: Key;
  label: string;
}

interface PortfolioSort<Key> {
  key: Key;
  direction: SortDirection;
}

const assetColumns = [
  { key: 'symbol', label: 'Asset' },
  { key: 'netAmount', label: 'Net Amount' },
  { key: 'usdInvested', label: 'USD Invested' },
  { key: 'currentPrice', label: 'Current Price' },
  { key: 'currentValue', label: 'Current Value' },
  { key: 'realizedProfit', label: 'Realized Profit' },
  { key: 'unrealizedPercent', label: 'Unrealized P&L %' }
] as const satisfies readonly SortColumn<keyof AssetViewRow>[];

const exchangeColumns = [
  { key: 'exchangeName', label: 'Exchange Name' },
  { key: 'usdInvested', label: 'USD Invested' },
  { key: 'totalValueUsd', label: 'Current Market Value' },
  { key: 'portfolioPercent', label: 'Percentage of Portfolio' },
  { key: 'realizedProfitUsd', label: 'Realized Profit' },
  { key: 'unrealizedPercent', label: 'Unrealized P&L %' }
] as const satisfies readonly SortColumn<keyof ExchangeViewRow>[];

function sortPortfolioRows<Key extends string, Row extends Record<Key, string | number | null>>(
  rows: readonly Row[],
  sort: PortfolioSort<Key>
): Row[] {
  return [...rows].sort((left, right) => {
    const a = left[sort.key];
    const b = right[sort.key];
    const aMissing = a === null || (typeof a === 'number' && !Number.isFinite(a));
    const bMissing = b === null || (typeof b === 'number' && !Number.isFinite(b));
    if (aMissing || bMissing) {
      return Number(aMissing) - Number(bMissing);
    }

    const comparison = typeof a === 'string' ? a.localeCompare(String(b)) : Number(a) - Number(b);
    return sort.direction === 'asc' ? comparison : -comparison;
  });
}

function PortfolioTableHeaders<Key extends string>({
  columns,
  sort,
  setSort
}: {
  columns: readonly SortColumn<Key>[];
  sort: PortfolioSort<Key>;
  setSort: (sort: PortfolioSort<Key>) => void;
}): JSX.Element {
  return (
    <thead>
      <tr>
        {columns.map(({ key, label }) => {
          const direction = sort.key === key ? sort.direction : undefined;
          return (
            <th key={key} scope="col" aria-sort={direction === 'asc' ? 'ascending' : direction === 'desc' ? 'descending' : undefined}>
              <button
                type="button"
                className="table-sort-header"
                onClick={() => setSort({ key, direction: direction === 'asc' ? 'desc' : 'asc' })}
              >
                {label} <span aria-hidden="true">{direction === 'asc' ? '↑' : direction === 'desc' ? '↓' : '↕'}</span>
              </button>
            </th>
          );
        })}
      </tr>
    </thead>
  );
}

export function OpenPortfolioSection({ assetSummary, performance, groupingMode }: OpenPortfolioSectionProps): JSX.Element {
  const [assetSort, setAssetSort] = useState<PortfolioSort<(typeof assetColumns)[number]['key']>>({
    key: 'symbol',
    direction: 'asc'
  });
  const [exchangeSort, setExchangeSort] = useState<PortfolioSort<(typeof exchangeColumns)[number]['key']>>({
    key: 'totalValueUsd',
    direction: 'desc'
  });

  const assetNameBySymbol = useMemo(() => {
    const map = new Map<string, string>();
    for (const row of assetSummary) {
      map.set(row.assetSymbol.toUpperCase(), row.assetName);
    }
    return map;
  }, [assetSummary]);

  const baseRows = useMemo<BasePerformanceRow[]>(() => {
    return performance.map((row) => ({
      symbol: row.symbol.toUpperCase(),
      exchange: row.exchange?.trim() || 'Unknown Exchange',
      currentBalance: Number.isFinite(Number(row.currentBalance)) ? Number(row.currentBalance) : 0,
      totalInvestedUsd: Number.isFinite(Number(row.totalInvestedUsd)) ? Number(row.totalInvestedUsd) : 0,
      realizedPnlUsd: Number.isFinite(Number(row.realizedPnlUsd)) ? Number(row.realizedPnlUsd) : 0
    }));
  }, [performance]);

  const symbols = useMemo(
    () => Array.from(new Set(baseRows.filter((row) => row.currentBalance > 0).map((row) => row.symbol))),
    [baseRows]
  );
  const pricesBySymbol = useAssetSpotPrices(symbols);

  const rowValuations = useMemo(() => {
    return baseRows.map((row) => {
      if (row.currentBalance <= 0) {
        return {
          ...row,
          currentPrice: null,
          priceState: undefined,
          currentValue: 0 as number | null
        };
      }

      const priceState = pricesBySymbol[row.symbol];
      const currentPrice =
        priceState?.status === 'success' && priceState.priceUsd && Number.isFinite(Number(priceState.priceUsd))
          ? Number(priceState.priceUsd)
          : null;

      return {
        ...row,
        currentPrice,
        priceState,
        currentValue: currentPrice === null ? null : row.currentBalance * currentPrice
      };
    });
  }, [baseRows, pricesBySymbol]);

  const totalInvested = useMemo(
    () => rowValuations.reduce((sum, row) => sum + row.totalInvestedUsd, 0),
    [rowValuations]
  );

  const assetRows = useMemo<AssetViewRow[]>(() => {
    const grouped = new Map<
      string,
      {
        assetName: string;
        symbol: string;
        netAmount: number;
        usdInvested: number;
        realizedProfit: number;
        currentPrice: number | null;
        currentValueSum: number;
        hasUnknownOpenValue: boolean;
      }
    >();

    for (const row of rowValuations) {
      const existing = grouped.get(row.symbol);
      const next =
        existing ?? {
          assetName: assetNameBySymbol.get(row.symbol) ?? row.symbol,
          symbol: row.symbol,
          netAmount: 0,
          usdInvested: 0,
          realizedProfit: 0,
          currentPrice: null,
          currentValueSum: 0,
          hasUnknownOpenValue: false
        };

      next.netAmount += row.currentBalance;
      next.usdInvested += row.totalInvestedUsd;
      next.realizedProfit += row.realizedPnlUsd;
      if (row.currentBalance > 0) {
        if (row.currentValue === null) {
          next.hasUnknownOpenValue = true;
        } else {
          next.currentValueSum += row.currentValue;
        }
        if (row.currentPrice !== null) {
          next.currentPrice = row.currentPrice;
        }
      }
      grouped.set(row.symbol, next);
    }

    return Array.from(grouped.values(), (row) => {
      const currentValue = row.hasUnknownOpenValue ? null : row.currentValueSum;
      return {
        assetName: row.assetName,
        symbol: row.symbol,
        netAmount: row.netAmount,
        usdInvested: row.usdInvested,
        realizedProfit: row.realizedProfit,
        currentPrice: row.currentPrice,
        currentValue,
        unrealizedPercent: spotUnrealizedPercent(currentValue, row.usdInvested),
        priceState: pricesBySymbol[row.symbol]
      };
    });
  }, [assetNameBySymbol, pricesBySymbol, rowValuations]);

  const exchangeRows = useMemo<ExchangeViewRow[]>(() => {
    const grouped = new Map<
      string,
      {
        exchangeName: string;
        usdInvested: number;
        totalValueSum: number;
        realizedProfitUsd: number;
        hasUnknownOpenValue: boolean;
        hasOpen: boolean;
      }
    >();

    for (const row of rowValuations) {
      const existing = grouped.get(row.exchange);
      const next =
        existing ?? {
          exchangeName: row.exchange,
          usdInvested: 0,
          totalValueSum: 0,
          realizedProfitUsd: 0,
          hasUnknownOpenValue: false,
          hasOpen: false
        };

      next.usdInvested += row.totalInvestedUsd;
      next.realizedProfitUsd += row.realizedPnlUsd;
      if (row.currentBalance > 0) {
        next.hasOpen = true;
        if (row.currentValue === null) {
          next.hasUnknownOpenValue = true;
        } else {
          next.totalValueSum += row.currentValue;
        }
      }
      grouped.set(row.exchange, next);
    }

    const activeRows = Array.from(grouped.values()).filter((row) => row.hasOpen);
    const hasUnknownAny = activeRows.some((row) => row.hasUnknownOpenValue);
    const globalValue = hasUnknownAny ? null : activeRows.reduce((sum, row) => sum + row.totalValueSum, 0);

    return activeRows.map((row) => {
      const totalValueUsd = row.hasUnknownOpenValue ? null : row.totalValueSum;
      const portfolioPercent =
        totalValueUsd === null || globalValue === null || globalValue <= 0 ? null : (totalValueUsd / globalValue) * 100;
      return {
        exchangeName: row.exchangeName,
        usdInvested: row.usdInvested,
        totalValueUsd,
        realizedProfitUsd: row.realizedProfitUsd,
        portfolioPercent,
        unrealizedPercent: spotUnrealizedPercent(totalValueUsd, row.usdInvested)
      };
    });
  }, [rowValuations]);

  const globalMarketValue = useMemo(() => {
    if (exchangeRows.some((row) => row.totalValueUsd === null)) {
      return null;
    }
    return exchangeRows.reduce((sum, row) => sum + (row.totalValueUsd ?? 0), 0);
  }, [exchangeRows]);

  const activeAssetCount = useMemo(() => assetRows.filter((row) => row.netAmount > 0).length, [assetRows]);
  const activeExchangeCount = exchangeRows.length;

  const totalAssetValueForDebug = useMemo(() => {
    const openAssetRows = assetRows.filter((row) => row.netAmount > 0);
    if (openAssetRows.some((row) => row.currentValue === null)) {
      return null;
    }
    return openAssetRows.reduce((sum, row) => sum + (row.currentValue ?? 0), 0);
  }, [assetRows]);
  const totalExchangeValueForDebug = useMemo(() => {
    if (exchangeRows.some((row) => row.totalValueUsd === null)) {
      return null;
    }
    return exchangeRows.reduce((sum, row) => sum + (row.totalValueUsd ?? 0), 0);
  }, [exchangeRows]);
  const totalExchangeInvestedForDebug = useMemo(
    () => exchangeRows.reduce((sum, row) => sum + row.usdInvested, 0),
    [exchangeRows]
  );
  const hasCalculationDrift =
    totalAssetValueForDebug !== null &&
    totalExchangeValueForDebug !== null &&
    Math.abs(totalAssetValueForDebug - totalExchangeValueForDebug) > 0.01;
  const hasInvestedDrift = Math.abs(totalInvested - totalExchangeInvestedForDebug) > 0.01;
  const hasAnyDrift = hasCalculationDrift || hasInvestedDrift;

  const summaryClassName =
    globalMarketValue === null
      ? ''
      : globalMarketValue >= totalInvested
        ? 'pnl-positive'
        : 'pnl-negative';
  const portfolioUnrealizedPercent = displayUnrealizedPercent(spotUnrealizedPercent(globalMarketValue, totalInvested));

  return (
    <section className="history-panel history-panel-prominent">
      <h3>Portfolio Summary</h3>
      <div className="cards-grid portfolio-summary-cards">
        <div className="metric-card">
          <h3>Total Invested</h3>
          <p>{formatUsd(String(totalInvested))}</p>
        </div>
        <div className="metric-card">
          <h3>Current Market Value</h3>
          <p className={summaryClassName}>
            {globalMarketValue === null ? '---' : formatUsd(String(globalMarketValue))}
          </p>
        </div>
        <div className="metric-card">
          <h3>Active Assets</h3>
          <p>{activeAssetCount}</p>
        </div>
        <div className="metric-card">
          <h3>Active Exchanges</h3>
          <p>{activeExchangeCount}</p>
        </div>
        <div className="metric-card" aria-describedby="win-loss-explanation">
          <h3>Unrealized P&amp;L %</h3>
          <p className={portfolioUnrealizedPercent.className}>{portfolioUnrealizedPercent.text}</p>
        </div>
      </div>
      <p id="win-loss-explanation" className="portfolio-metric-explanation">
        Unrealized P&amp;L % compares the displayed spot market value with the remaining cost basis. Values are calculated before rounding the displayed dollar amounts.
      </p>

      {groupingMode === 'ASSET' && assetRows.length === 0 ? <p>No portfolio history yet.</p> : null}
      {groupingMode === 'EXCHANGE' && exchangeRows.length === 0 ? <p>No open positions by exchange yet.</p> : null}

      {groupingMode === 'ASSET' && assetRows.length > 0 ? (
        <div className="table-wrap">
          <table>
            <PortfolioTableHeaders columns={assetColumns} sort={assetSort} setSort={setAssetSort} />
            <tbody>
              {sortPortfolioRows(assetRows, assetSort).map((row) => {
                const diff =
                  row.currentValue === null || !Number.isFinite(row.currentValue)
                    ? null
                    : row.currentValue - row.usdInvested;
                const valueClassName = diff === null ? '' : diff >= 0 ? 'pnl-positive' : 'pnl-negative';
                const realizedClassName =
                  row.realizedProfit > 0 ? 'pnl-positive' : row.realizedProfit < 0 ? 'pnl-negative' : '';
                const unrealizedPercent = displayUnrealizedPercent(row.unrealizedPercent);

                return (
                  <tr key={row.symbol}>
                    <td>
                      <Link
                        className="inline-link-button"
                        title={row.assetName}
                        to={`/transactions?${new URLSearchParams({ assetSymbol: row.symbol })}`}
                      >
                        {row.symbol}
                      </Link>
                    </td>
                    <td>{formatNumber(String(row.netAmount))}</td>
                    <td>{formatUsd(String(row.usdInvested))}</td>
                    <td>
                      {row.netAmount === 0
                        ? '---'
                        : !row.priceState || row.priceState.status === 'loading'
                          ? <span className="table-price-loading" aria-label="Loading current price" />
                          : row.priceState.status === 'error' || row.currentPrice === null
                            ? '---'
                            : formatUsd(String(row.currentPrice))}
                    </td>
                    <td className={valueClassName}>
                      {row.currentValue === null ? '---' : formatUsd(String(row.currentValue))}
                    </td>
                    <td className={realizedClassName}>{formatUsd(String(row.realizedProfit))}</td>
                    <td className={unrealizedPercent.className}>{unrealizedPercent.text}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      ) : null}

      {groupingMode === 'EXCHANGE' && exchangeRows.length > 0 ? (
        <div className="table-wrap">
          <table>
            <PortfolioTableHeaders columns={exchangeColumns} sort={exchangeSort} setSort={setExchangeSort} />
            <tbody>
              {sortPortfolioRows(exchangeRows, exchangeSort).map((row) => {
                const realizedClassName =
                  row.realizedProfitUsd > 0 ? 'pnl-positive' : row.realizedProfitUsd < 0 ? 'pnl-negative' : '';
                const unrealizedPercent = displayUnrealizedPercent(row.unrealizedPercent);
                return (
                  <tr key={row.exchangeName}>
                    <td>{row.exchangeName}</td>
                    <td>{formatUsd(String(row.usdInvested))}</td>
                    <td>{row.totalValueUsd === null ? '---' : formatUsd(String(row.totalValueUsd))}</td>
                    <td>{row.portfolioPercent === null ? '---' : formatPercent(row.portfolioPercent)}</td>
                    <td className={realizedClassName}>{formatUsd(String(row.realizedProfitUsd))}</td>
                    <td className={unrealizedPercent.className}>{unrealizedPercent.text}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      ) : null}

      <div className={`dashboard-debug-footer${hasAnyDrift ? ' mismatch' : ''}`}>
        <span>Total Asset Value: {totalAssetValueForDebug === null ? '---' : formatUsd(String(totalAssetValueForDebug))}</span>
        <span>Total Exchange Value: {totalExchangeValueForDebug === null ? '---' : formatUsd(String(totalExchangeValueForDebug))}</span>
        <span>Total Invested (Card): {formatUsd(String(totalInvested))}</span>
        <span>Total Exchange Invested: {formatUsd(String(totalExchangeInvestedForDebug))}</span>
      </div>
    </section>
  );
}
