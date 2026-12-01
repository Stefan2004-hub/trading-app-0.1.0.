import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type {
  AccumulationTradeItem,
  SortDirection,
  TradeFormPayload,
  TransactionColumnKey,
  TransactionSortBy,
  TransactionView,
  UpdateTransactionNetAmountPayload,
  UpdateTransactionPayload
} from '../types/trading';
import type { AssetOption, ExchangeOption, TransactionItem } from '../types/trading';
import { formatDateTime, formatNumber, formatPercent, formatUsd } from '../utils/format';
import { useAssetSpotPrices } from '../hooks/useAssetSpotPrices';
import { ConfirmDialog } from './ConfirmDialog';
import { EditTransactionModal } from './EditTransactionModal';
import { EditTransactionQuantityModal } from './EditTransactionQuantityModal';
import { SellTransactionModal } from './SellTransactionModal';

const ALL_COLUMNS: { key: TransactionColumnKey; label: string }[] = [
  { key: 'type', label: 'Type' },
  { key: 'asset', label: 'Asset' },
  { key: 'exchange', label: 'Exchange' },
  { key: 'amount', label: 'Amount' },
  { key: 'feeAmount', label: 'Fee Amount' },
  { key: 'feePercent', label: 'Fee %' },
  { key: 'price', label: 'Price' },
  { key: 'currentPrice', label: 'Current Price' },
  { key: 'unrealizedPnl', label: 'Unrealized P&L' },
  { key: 'pnlPercent', label: 'P&L %' },
  { key: 'usdInvested', label: 'USD Invested' },
  { key: 'remainingDollars', label: 'Remaining Dollars' },
  { key: 'realizedPnl', label: 'Realized PnL' },
  { key: 'date', label: 'Date' },
  { key: 'actions', label: 'Actions' }
];

const TOGGLEABLE_COLUMNS = ALL_COLUMNS.filter(
  (col) => col.key !== 'actions'
);

interface TransactionHistoryTableProps {
  transactions: TransactionItem[];
  loading: boolean;
  loadFailed: boolean;
  transactionView: TransactionView;
  onTransactionViewChange: (view: TransactionView) => void;
  accumulationTrades: AccumulationTradeItem[];
  assets: AssetOption[];
  exchanges: ExchangeOption[];
  onEditTransactionQuantity: (
    transactionId: string,
    payload: UpdateTransactionNetAmountPayload
  ) => Promise<boolean>;
  onEditTransaction: (transactionId: string, payload: UpdateTransactionPayload) => Promise<boolean>;
  onDeleteTransaction: (transactionId: string) => Promise<boolean>;
  onSellFromTransaction: (payload: TradeFormPayload) => Promise<boolean>;
  onOpenAccumulationTrade: (exitTransactionId: string) => Promise<boolean>;
  onCompleteAccumulationTrade: (payload: {
    accumulationTradeId: string;
    exitTransactionId: string;
    assetId: string;
    exchangeId: string;
  }) => void;
  visibleColumns: TransactionColumnKey[];
  onVisibleColumnsChange: (columns: TransactionColumnKey[]) => void;
  sortBy: TransactionSortBy;
  sortDirection: SortDirection;
  onSortChange: (sortBy: TransactionSortBy, sortDirection: SortDirection) => void;
}

function labelAsset(assetId: string, assets: AssetOption[]): string {
  return assets.find((item) => item.id === assetId)?.symbol ?? assetId;
}

function labelExchange(exchangeId: string, exchanges: ExchangeOption[]): string {
  return exchanges.find((item) => item.id === exchangeId)?.name ?? exchangeId;
}

function renderPnlPercent(value: number | null): JSX.Element | string {
  if (value === null || !Number.isFinite(value)) return '---';

  const className = value > 0 ? 'pnl-positive' : value < 0 ? 'pnl-negative' : '';
  return <span className={className}>{formatPercent(String(value))}</span>;
}

export function TransactionHistoryTable({
  transactions,
  loading,
  loadFailed,
  transactionView,
  onTransactionViewChange,
  accumulationTrades,
  assets,
  exchanges,
  onEditTransactionQuantity,
  onEditTransaction,
  onDeleteTransaction,
  onSellFromTransaction,
  onOpenAccumulationTrade,
  onCompleteAccumulationTrade,
  visibleColumns,
  onVisibleColumnsChange,
  sortBy,
  sortDirection,
  onSortChange
}: TransactionHistoryTableProps): JSX.Element {
  const [openMenuId, setOpenMenuId] = useState<string | null>(null);
  const [editQuantityTargetId, setEditQuantityTargetId] = useState<string | null>(null);
  const [editTargetId, setEditTargetId] = useState<string | null>(null);
  const [sellTargetId, setSellTargetId] = useState<string | null>(null);
  const [deleteTargetId, setDeleteTargetId] = useState<string | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [columnsOpen, setColumnsOpen] = useState(false);
  const columnsRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!openMenuId) {
      return;
    }

    function handleDocumentPointerDown(event: MouseEvent): void {
      const target = event.target;
      if (!(target instanceof Element)) {
        setOpenMenuId(null);
        return;
      }
      const rowMenuContainer = target.closest(`[data-actions-row-id="${openMenuId}"]`);
      if (rowMenuContainer) {
        return;
      }
      setOpenMenuId(null);
    }

    document.addEventListener('mousedown', handleDocumentPointerDown);
    return () => {
      document.removeEventListener('mousedown', handleDocumentPointerDown);
    };
  }, [openMenuId]);

  useEffect(() => {
    if (!columnsOpen) {
      return;
    }
    function handleDocumentPointerDown(event: MouseEvent): void {
      if (columnsRef.current && !columnsRef.current.contains(event.target as Node)) {
        setColumnsOpen(false);
      }
    }
    document.addEventListener('mousedown', handleDocumentPointerDown);
    return () => {
      document.removeEventListener('mousedown', handleDocumentPointerDown);
    };
  }, [columnsOpen]);

  const toggleColumn = useCallback((key: TransactionColumnKey): void => {
    if (key === 'actions') return;
    const next = visibleColumns.includes(key)
      ? visibleColumns.filter((c) => c !== key)
      : [...visibleColumns, key];
    onVisibleColumnsChange(next);
  }, [visibleColumns, onVisibleColumnsChange]);

  const handleDateHeaderClick = useCallback((): void => {
    if (sortBy === 'date' && sortDirection === 'desc') {
      onSortChange('date', 'asc');
    } else {
      onSortChange('date', 'desc');
    }
  }, [sortBy, sortDirection, onSortChange]);

  const editQuantityTransaction = useMemo(
    () => transactions.find((item) => item.id === editQuantityTargetId) ?? null,
    [editQuantityTargetId, transactions]
  );
  const editTransaction = useMemo(
    () => transactions.find((item) => item.id === editTargetId) ?? null,
    [editTargetId, transactions]
  );
  const sellTransaction = useMemo(
    () => transactions.find((item) => item.id === sellTargetId) ?? null,
    [sellTargetId, transactions]
  );
  const deleteTransaction = useMemo(
    () => transactions.find((item) => item.id === deleteTargetId) ?? null,
    [deleteTargetId, transactions]
  );
  const assetSymbolById = useMemo(() => {
    const map = new Map<string, string>();
    for (const asset of assets) {
      map.set(asset.id, asset.symbol);
    }
    return map;
  }, [assets]);
  const symbolsToPrice = useMemo(
    () =>
      Array.from(
        new Set(
          transactions
            .map((tx) => assetSymbolById.get(tx.assetId))
            .filter((symbol): symbol is string => Boolean(symbol))
        )
      ),
    [assetSymbolById, transactions]
  );
  const pricesBySymbol = useAssetSpotPrices(symbolsToPrice);
  const transactionsById = useMemo(() => {
    const map = new Map<string, TransactionItem>();
    for (const tx of transactions) {
      map.set(tx.id, tx);
    }
    return map;
  }, [transactions]);
  const openAccumulationByExitTransactionId = useMemo(() => {
    const map = new Map<string, AccumulationTradeItem>();
    for (const trade of accumulationTrades) {
      if (trade.status === 'OPEN') {
        map.set(trade.exitTransactionId, trade);
      }
    }
    return map;
  }, [accumulationTrades]);
  const rowsToRender = useMemo(() => {
    if (transactionView === 'OPEN') {
      return transactions.map((tx) => ({ tx, groupClassName: '' }));
    }

    const visited = new Set<string>();
    const groupedRows: Array<{ tx: TransactionItem; groupClassName: string }> = [];

    for (const tx of transactions) {
      if (visited.has(tx.id)) {
        continue;
      }

      const matchId = tx.matchedTransactionId;
      const matchTx = matchId ? transactionsById.get(matchId) : null;
      if (tx.matched && matchTx) {
        const buyTx = tx.transactionType === 'BUY' ? tx : matchTx;
        const sellTx = tx.transactionType === 'SELL' ? tx : matchTx;
        groupedRows.push({ tx: buyTx, groupClassName: 'matched-group-start' });
        groupedRows.push({ tx: sellTx, groupClassName: 'matched-group-end' });
        visited.add(buyTx.id);
        visited.add(sellTx.id);
      }
    }

    return groupedRows;
  }, [transactionView, transactions, transactionsById]);

  async function confirmDelete(): Promise<void> {
    if (!deleteTargetId) {
      return;
    }
    setDeleting(true);
    const ok = await onDeleteTransaction(deleteTargetId);
    setDeleting(false);
    if (ok) {
      setDeleteTargetId(null);
    }
  }

  function getRowComputedValues(tx: TransactionItem): {
    symbol: string | undefined;
    priceState: ReturnType<typeof useAssetSpotPrices>[string] | undefined;
    unrealizedPnlValue: number | null;
    pnlPercent: number | null;
    remainingDollarsValue: number | null;
    remainingClassName: string;
  } {
    const symbol = assetSymbolById.get(tx.assetId);
    const priceState = symbol ? pricesBySymbol[symbol.toUpperCase()] : undefined;
    const currentPriceValue =
      priceState && priceState.status === 'success' && priceState.priceUsd ? Number(priceState.priceUsd) : null;
    const quantityValue = Number(tx.netAmount);
    const isOpenBuy = tx.transactionType === 'BUY' && !tx.matched;
    const remainingDollarsValue =
      isOpenBuy && currentPriceValue !== null && Number.isFinite(currentPriceValue) && Number.isFinite(quantityValue)
        ? currentPriceValue * quantityValue
        : null;
    const usdInvestedValue = Number(tx.totalSpentUsd ?? NaN);
    const unrealizedPnlValue =
      remainingDollarsValue !== null && Number.isFinite(usdInvestedValue)
        ? remainingDollarsValue - usdInvestedValue
        : null;
    const pnlPercent = transactionView === 'OPEN'
      ? unrealizedPnlValue !== null && usdInvestedValue > 0
        ? (unrealizedPnlValue / usdInvestedValue) * 100
        : null
      : tx.transactionType === 'SELL' && tx.realizedPnlPercent != null
        ? Number(tx.realizedPnlPercent)
        : null;
    const remainingClassName =
      remainingDollarsValue === null || !Number.isFinite(usdInvestedValue)
        ? ''
        : remainingDollarsValue >= usdInvestedValue
          ? 'pnl-positive'
          : 'pnl-negative';

    return { symbol, priceState, unrealizedPnlValue, pnlPercent, remainingDollarsValue, remainingClassName };
  }

  const pnlPercentLabel = transactionView === 'OPEN' ? 'Unrealized P&L %' : 'Realized P&L %';

  return (
    <>
      <section className="history-panel history-panel-prominent">
          <div className="transaction-table-header">
            <h3>Transactions</h3>
            <div className="transaction-table-header-right">
              <div className="columns-dropdown-container" ref={columnsRef}>
                <button
                  type="button"
                  className="columns-dropdown-trigger"
                  onClick={() => setColumnsOpen((prev) => !prev)}
                >
                  Columns
                </button>
                {columnsOpen ? (
                  <div className="columns-dropdown-menu" role="menu" aria-label="Column visibility">
                    {TOGGLEABLE_COLUMNS.map((col) => (
                      <label key={col.key} className="columns-dropdown-item">
                        <input
                          type="checkbox"
                          checked={visibleColumns.includes(col.key)}
                          onChange={() => toggleColumn(col.key)}
                        />
                        {col.label}
                      </label>
                    ))}
                  </div>
                ) : null}
              </div>
              <div className="transactions-view-tabs" role="tablist" aria-label="Transaction views">
                <button
                  type="button"
                  role="tab"
                  aria-selected={transactionView === 'OPEN'}
                  className={`transactions-view-tab ${transactionView === 'OPEN' ? 'active' : ''}`.trim()}
                  onClick={() => onTransactionViewChange('OPEN')}
                >
                  Open
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={transactionView === 'MATCHED'}
                  className={`transactions-view-tab ${transactionView === 'MATCHED' ? 'active' : ''}`.trim()}
                  onClick={() => onTransactionViewChange('MATCHED')}
                >
                  Matched
                </button>
              </div>
            </div>
          </div>
        {rowsToRender.length === 0 ? (
          loadFailed ? null : (
            <p>{loading ? 'Loading transactions…' : transactionView === 'MATCHED'
              ? 'No matched buy/sell history found.'
              : 'No open buy transactions.'}</p>
          )
        ) : (
          <>
            <div className="table-wrap transaction-table-wrap">
              <table className="transaction-table">
              <thead>
                <tr>
                  {visibleColumns.includes('type') ? <th>Type</th> : null}
                  {visibleColumns.includes('asset') ? <th>Asset</th> : null}
                  {visibleColumns.includes('exchange') ? <th>Exchange</th> : null}
                  {visibleColumns.includes('amount') ? <th>Amount</th> : null}
                  {visibleColumns.includes('feeAmount') ? <th>Fee Amount</th> : null}
                  {visibleColumns.includes('feePercent') ? <th>Fee %</th> : null}
                  {visibleColumns.includes('price') ? <th>Price</th> : null}
                  {visibleColumns.includes('currentPrice') ? <th>Current Price</th> : null}
                  {visibleColumns.includes('unrealizedPnl') ? <th>Unrealized P&L</th> : null}
                  {visibleColumns.includes('pnlPercent') ? <th>{pnlPercentLabel}</th> : null}
                  {visibleColumns.includes('usdInvested') ? <th>USD Invested</th> : null}
                  {visibleColumns.includes('remainingDollars') ? <th>Remaining Dollars</th> : null}
                  {visibleColumns.includes('realizedPnl') ? <th>Realized PnL</th> : null}
                  {visibleColumns.includes('date') ? (
                    <th>
                      <button
                        type="button"
                        className="table-sort-header"
                        onClick={handleDateHeaderClick}
                        title={transactionView === 'MATCHED' ? 'Sort pairs by their latest transaction date' : undefined}
                      >
                        Date {sortBy === 'date' ? (sortDirection === 'desc' ? '↓' : '↑') : ''}
                      </button>
                    </th>
                  ) : null}
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {rowsToRender.map(({ tx, groupClassName }) => {
                  const { symbol, priceState, unrealizedPnlValue, pnlPercent, remainingDollarsValue, remainingClassName } =
                    getRowComputedValues(tx);
                  const openAccumulationTrade =
                    tx.transactionType === 'SELL' ? openAccumulationByExitTransactionId.get(tx.id) : undefined;
                  const accumulationOpenClassName = openAccumulationTrade ? 'accumulation-open-row' : '';
                  const accumulationRoleClassName =
                    tx.accumulationRole === 'ACCUMULATION_REENTRY'
                      ? 'accumulation-reentry-row'
                      : tx.accumulationRole === 'ACCUMULATION_EXIT'
                        ? 'accumulation-exit-row'
                        : '';

                  return (
                    <tr key={tx.id} className={`${groupClassName} ${accumulationOpenClassName} ${accumulationRoleClassName}`.trim()}>
                      {visibleColumns.includes('type') ? <td>{tx.transactionType}</td> : null}
                      {visibleColumns.includes('asset') ? <td>{labelAsset(tx.assetId, assets)}</td> : null}
                      {visibleColumns.includes('exchange') ? <td>{labelExchange(tx.exchangeId, exchanges)}</td> : null}
                      {visibleColumns.includes('amount') ? <td>{formatNumber(tx.netAmount)}</td> : null}
                      {visibleColumns.includes('feeAmount') ? (
                        <td>
                          {formatNumber(tx.feeAmount)}
                          {tx.feeCurrency ? ` ${tx.feeCurrency}` : ''}
                        </td>
                      ) : null}
                      {visibleColumns.includes('feePercent') ? (
                        <td>{tx.feePercentage ? `${(Number(tx.feePercentage) * 100).toFixed(4)}%` : '-'}</td>
                      ) : null}
                      {visibleColumns.includes('price') ? <td>{formatUsd(tx.unitPriceUsd)}</td> : null}
                      {visibleColumns.includes('currentPrice') ? (
                        <td>
                          {!symbol || !priceState || priceState.status === 'error'
                            ? '---'
                            : priceState.status === 'loading'
                              ? <span className="table-price-loading" aria-label="Loading current price" />
                              : formatUsd(priceState.priceUsd)}
                        </td>
                      ) : null}
                      {visibleColumns.includes('unrealizedPnl') ? (
                        <td>
                          {unrealizedPnlValue === null ? (
                            '---'
                          ) : (
                            <span className={unrealizedPnlValue >= 0 ? 'pnl-positive' : 'pnl-negative'}>
                              {formatUsd(String(unrealizedPnlValue))}
                            </span>
                          )}
                        </td>
                      ) : null}
                      {visibleColumns.includes('pnlPercent') ? <td>{renderPnlPercent(pnlPercent)}</td> : null}
                      {visibleColumns.includes('usdInvested') ? <td>{formatUsd(tx.totalSpentUsd)}</td> : null}
                      {visibleColumns.includes('remainingDollars') ? (
                        <td className={remainingClassName}>
                          {remainingDollarsValue === null ? '---' : formatUsd(String(remainingDollarsValue))}
                        </td>
                      ) : null}
                      {visibleColumns.includes('realizedPnl') ? <td>{formatUsd(tx.realizedPnl)}</td> : null}
                      {visibleColumns.includes('date') ? <td>{formatDateTime(tx.transactionDate)}</td> : null}
                      <td>
                        <div className="transaction-actions" data-actions-row-id={tx.id}>
                          <button
                            type="button"
                            className="row-action-button row-action-menu-trigger"
                            aria-haspopup="menu"
                            aria-expanded={openMenuId === tx.id}
                            aria-label="Open actions menu"
                            onClick={(event) => {
                              event.stopPropagation();
                              setOpenMenuId((current) => (current === tx.id ? null : tx.id));
                            }}
                          >
                            <svg viewBox="0 0 4 16" aria-hidden="true" focusable="false">
                              <circle cx="2" cy="2" r="1.25" />
                              <circle cx="2" cy="8" r="1.25" />
                              <circle cx="2" cy="14" r="1.25" />
                            </svg>
                          </button>
                          {openMenuId === tx.id ? (
                            <div className="transaction-actions-menu" role="menu" aria-label="Transaction actions">
                              <button
                                type="button"
                                className="transaction-actions-menu-item"
                                role="menuitem"
                                onClick={() => {
                                  setEditQuantityTargetId(tx.id);
                                  setOpenMenuId(null);
                                }}
                              >
                                Edit Quantity
                              </button>
                              <button
                                type="button"
                                className="transaction-actions-menu-item"
                                role="menuitem"
                                onClick={() => {
                                  setEditTargetId(tx.id);
                                  setOpenMenuId(null);
                                }}
                              >
                                Edit Full Transaction
                              </button>
                              <button
                                type="button"
                                className="transaction-actions-menu-item transaction-actions-menu-item-danger"
                                role="menuitem"
                                onClick={() => {
                                  setDeleteTargetId(tx.id);
                                  setOpenMenuId(null);
                                }}
                              >
                                Delete
                              </button>
                              <button
                                type="button"
                                className="transaction-actions-menu-item transaction-actions-menu-item-success"
                                role="menuitem"
                                disabled={!(tx.transactionType === 'BUY' && !tx.matched)}
                                onClick={() => {
                                  setSellTargetId(tx.id);
                                  setOpenMenuId(null);
                                }}
                              >
                                Sell
                              </button>
                              {tx.transactionType === 'SELL' && !openAccumulationTrade ? (
                                <button
                                  type="button"
                                  className="transaction-actions-menu-item transaction-actions-menu-item-warning"
                                  role="menuitem"
                                  onClick={async () => {
                                    await onOpenAccumulationTrade(tx.id);
                                    setOpenMenuId(null);
                                  }}
                                >
                                  Open Accumulation
                                </button>
                              ) : null}
                              {tx.transactionType === 'SELL' && openAccumulationTrade ? (
                                <button
                                  type="button"
                                  className="transaction-actions-menu-item transaction-actions-menu-item-warning"
                                  role="menuitem"
                                  onClick={() => {
                                    onCompleteAccumulationTrade({
                                      accumulationTradeId: openAccumulationTrade.id,
                                      exitTransactionId: tx.id,
                                      assetId: tx.assetId,
                                      exchangeId: tx.exchangeId
                                    });
                                    setOpenMenuId(null);
                                  }}
                                >
                                  Complete Accumulation
                                </button>
                              ) : null}
                            </div>
                          ) : null}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
              </table>
            </div>
            <div className="transaction-mobile-list">
              {rowsToRender.map(({ tx, groupClassName }) => {
                const { symbol, priceState, unrealizedPnlValue, pnlPercent, remainingDollarsValue } = getRowComputedValues(tx);
                const openAccumulationTrade =
                  tx.transactionType === 'SELL' ? openAccumulationByExitTransactionId.get(tx.id) : undefined;
                const accumulationOpenClassName = openAccumulationTrade ? 'accumulation-open-row' : '';
                const accumulationRoleClassName =
                  tx.accumulationRole === 'ACCUMULATION_REENTRY'
                    ? 'accumulation-reentry-row'
                    : tx.accumulationRole === 'ACCUMULATION_EXIT'
                      ? 'accumulation-exit-row'
                      : '';

                return (
                  <article
                    key={tx.id}
                    className={`transaction-mobile-card ${groupClassName} ${accumulationOpenClassName} ${accumulationRoleClassName}`.trim()}
                  >
                  <div className="transaction-mobile-card-top">
                    {visibleColumns.includes('asset') || visibleColumns.includes('price') ? (
                      <div>
                        {visibleColumns.includes('asset') ? (
                          <p className="transaction-mobile-asset">{labelAsset(tx.assetId, assets)}</p>
                        ) : null}
                        {visibleColumns.includes('price') ? (
                          <p className="transaction-mobile-price">{formatUsd(tx.unitPriceUsd)}</p>
                        ) : null}
                      </div>
                    ) : null}
                    <div className="transaction-actions" data-actions-row-id={tx.id}>
                      <button
                        type="button"
                        className="row-action-button row-action-menu-trigger"
                        aria-haspopup="menu"
                        aria-expanded={openMenuId === tx.id}
                        aria-label="Open actions menu"
                        onClick={(event) => {
                          event.stopPropagation();
                          setOpenMenuId((current) => (current === tx.id ? null : tx.id));
                        }}
                      >
                        <svg viewBox="0 0 4 16" aria-hidden="true" focusable="false">
                          <circle cx="2" cy="2" r="1.25" />
                          <circle cx="2" cy="8" r="1.25" />
                          <circle cx="2" cy="14" r="1.25" />
                        </svg>
                      </button>
                      {openMenuId === tx.id ? (
                        <div className="transaction-actions-menu" role="menu" aria-label="Transaction actions">
                          <button
                            type="button"
                            className="transaction-actions-menu-item"
                            role="menuitem"
                            onClick={() => {
                              setEditQuantityTargetId(tx.id);
                              setOpenMenuId(null);
                            }}
                          >
                            Edit Quantity
                          </button>
                          <button
                            type="button"
                            className="transaction-actions-menu-item"
                            role="menuitem"
                            onClick={() => {
                              setEditTargetId(tx.id);
                              setOpenMenuId(null);
                            }}
                          >
                            Edit Full Transaction
                          </button>
                          <button
                            type="button"
                            className="transaction-actions-menu-item transaction-actions-menu-item-danger"
                            role="menuitem"
                            onClick={() => {
                              setDeleteTargetId(tx.id);
                              setOpenMenuId(null);
                            }}
                          >
                            Delete
                          </button>
                          <button
                            type="button"
                            className="transaction-actions-menu-item transaction-actions-menu-item-success"
                            role="menuitem"
                            disabled={!(tx.transactionType === 'BUY' && !tx.matched)}
                            onClick={() => {
                              setSellTargetId(tx.id);
                              setOpenMenuId(null);
                            }}
                          >
                            Sell
                          </button>
                          {tx.transactionType === 'SELL' && !openAccumulationTrade ? (
                            <button
                              type="button"
                              className="transaction-actions-menu-item transaction-actions-menu-item-warning"
                              role="menuitem"
                              onClick={async () => {
                                await onOpenAccumulationTrade(tx.id);
                                setOpenMenuId(null);
                              }}
                            >
                              Open Accumulation
                            </button>
                          ) : null}
                          {tx.transactionType === 'SELL' && openAccumulationTrade ? (
                            <button
                              type="button"
                              className="transaction-actions-menu-item transaction-actions-menu-item-warning"
                              role="menuitem"
                              onClick={() => {
                                onCompleteAccumulationTrade({
                                  accumulationTradeId: openAccumulationTrade.id,
                                  exitTransactionId: tx.id,
                                  assetId: tx.assetId,
                                  exchangeId: tx.exchangeId
                                });
                                setOpenMenuId(null);
                              }}
                            >
                              Complete Accumulation
                            </button>
                          ) : null}
                        </div>
                      ) : null}
                    </div>
                  </div>

                  <div className="transaction-mobile-details">
                    {visibleColumns.includes('type') ? (
                      <p><strong>Type:</strong> {tx.transactionType}</p>
                    ) : null}
                    {visibleColumns.includes('exchange') ? (
                      <p><strong>Exchange:</strong> {labelExchange(tx.exchangeId, exchanges)}</p>
                    ) : null}
                    {visibleColumns.includes('amount') ? (
                      <p><strong>Net Amount:</strong> {formatNumber(tx.netAmount)}</p>
                    ) : null}
                    {visibleColumns.includes('feeAmount') ? (
                      <p>
                        <strong>Fee Amount:</strong> {formatNumber(tx.feeAmount)}
                        {tx.feeCurrency ? ` ${tx.feeCurrency}` : ''}
                      </p>
                    ) : null}
                    {visibleColumns.includes('feePercent') ? (
                      <p><strong>Fee %:</strong> {tx.feePercentage ? `${(Number(tx.feePercentage) * 100).toFixed(4)}%` : '-'}</p>
                    ) : null}
                    {visibleColumns.includes('currentPrice') ? (
                      <p>
                        <strong>Current Price:</strong>{' '}
                        {!symbol || !priceState || priceState.status === 'error'
                          ? '---'
                          : priceState.status === 'loading'
                            ? 'Loading...'
                            : formatUsd(priceState.priceUsd)}
                      </p>
                    ) : null}
                    {visibleColumns.includes('unrealizedPnl') ? (
                      <p>
                        <strong>Unrealized P&L:</strong>{' '}
                        {unrealizedPnlValue === null ? (
                          '---'
                        ) : (
                          <span className={unrealizedPnlValue >= 0 ? 'pnl-positive' : 'pnl-negative'}>
                            {formatUsd(String(unrealizedPnlValue))}
                          </span>
                        )}
                      </p>
                    ) : null}
                    {visibleColumns.includes('pnlPercent') ? (
                      <p><strong>{pnlPercentLabel}:</strong> {renderPnlPercent(pnlPercent)}</p>
                    ) : null}
                    {visibleColumns.includes('usdInvested') ? (
                      <p><strong>USD Invested:</strong> {formatUsd(tx.totalSpentUsd)}</p>
                    ) : null}
                    {visibleColumns.includes('remainingDollars') ? (
                      <p>
                        <strong>Remaining Dollars:</strong>{' '}
                        {remainingDollarsValue === null ? '---' : formatUsd(String(remainingDollarsValue))}
                      </p>
                    ) : null}
                    {visibleColumns.includes('realizedPnl') ? (
                      <p><strong>Realized PnL:</strong> {formatUsd(tx.realizedPnl)}</p>
                    ) : null}
                    {visibleColumns.includes('date') ? (
                      <p><strong>Date:</strong> {formatDateTime(tx.transactionDate)}</p>
                    ) : null}
                  </div>
                  </article>
                );
              })}
            </div>
          </>
        )}
      </section>

      <EditTransactionQuantityModal
        open={editQuantityTransaction !== null}
        transaction={editQuantityTransaction}
        assetLabel={editQuantityTransaction ? labelAsset(editQuantityTransaction.assetId, assets) : ''}
        onClose={() => setEditQuantityTargetId(null)}
        onSubmit={onEditTransactionQuantity}
      />

      <EditTransactionModal
        open={editTransaction !== null}
        transaction={editTransaction}
        assetLabel={editTransaction ? labelAsset(editTransaction.assetId, assets) : ''}
        exchangeLabel={editTransaction ? labelExchange(editTransaction.exchangeId, exchanges) : ''}
        onClose={() => setEditTargetId(null)}
        onSubmit={onEditTransaction}
      />

      <SellTransactionModal
        open={sellTransaction !== null}
        transaction={sellTransaction}
        assetLabel={sellTransaction ? labelAsset(sellTransaction.assetId, assets) : ''}
        assetSymbol={sellTransaction ? assets.find((asset) => asset.id === sellTransaction.assetId)?.symbol ?? '' : ''}
        exchangeLabel={sellTransaction ? labelExchange(sellTransaction.exchangeId, exchanges) : ''}
        onClose={() => setSellTargetId(null)}
        onSubmit={onSellFromTransaction}
      />

      <ConfirmDialog
        open={deleteTransaction !== null}
        title="Confirm Delete"
        message="Delete this transaction? This action cannot be undone."
        confirmText="Delete"
        loading={deleting}
        onCancel={() => setDeleteTargetId(null)}
        onConfirm={() => {
          void confirmDelete();
        }}
      />
    </>
  );
}
