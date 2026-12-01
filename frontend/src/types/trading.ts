export interface AssetOption {
  id: string;
  symbol: string;
  name: string;
  coinGeckoId: string | null;
  gateIoSymbol: string | null;
}

export interface SpotPriceQuote {
  symbol: string;
  priceUsd: string;
  source: 'coinbase' | 'gateio';
  resolvedPair: string;
  fetchedAt: string;
}

export interface ExchangeOption {
  id: string;
  symbol: string;
  name: string;
}

export interface PricePeakItem {
  id: string;
  userId: string;
  assetId: string;
  assetSymbol: string;
  assetName: string;
  lastBuyTransactionId: string | null;
  peakPrice: string;
  peakTimestamp: string;
  active: boolean;
  createdAt: string | null;
  updatedAt: string | null;
}

export interface UpdatePricePeakPayload {
  peakPrice: string;
  peakTimestamp: string;
  active: boolean;
}

export type TransactionType = 'BUY' | 'SELL';
export type TransactionView = 'OPEN' | 'MATCHED';
export type DashboardGroupingMode = 'ASSET' | 'EXCHANGE';
export type BuyInputMode = 'COIN_AMOUNT' | 'USD_AMOUNT';
export type AccumulationTradeStatus = 'OPEN' | 'CLOSED' | 'CANCELLED';
export type TransactionAccumulationRole = 'NONE' | 'ACCUMULATION_EXIT' | 'ACCUMULATION_REENTRY';
export type TransactionSortBy = 'date';
export type SortDirection = 'asc' | 'desc';
export type TransactionColumnKey =
  | 'type'
  | 'asset'
  | 'exchange'
  | 'amount'
  | 'feeAmount'
  | 'feePercent'
  | 'price'
  | 'currentPrice'
  | 'unrealizedPnl'
  | 'pnlPercent'
  | 'usdInvested'
  | 'remainingDollars'
  | 'realizedPnl'
  | 'date'
  | 'actions';

export interface TransactionItem {
  id: string;
  userId: string;
  assetId: string;
  exchangeId: string;
  transactionType: TransactionType;
  grossAmount: string;
  feeAmount: string | null;
  feePercentage: string | null;
  feeCurrency: string | null;
  netAmount: string;
  unitPriceUsd: string;
  totalSpentUsd: string;
  realizedPnl: string | null;
  realizedPnlPercent: string | null;
  transactionDate: string;
  matched: boolean;
  matchedTransactionId: string | null;
  accumulationLinked: boolean;
  accumulationRole: TransactionAccumulationRole;
}

export interface AccumulationTradeItem {
  id: string;
  userId: string;
  assetId: string;
  exitTransactionId: string;
  reentryTransactionId: string | null;
  oldCoinAmount: string;
  newCoinAmount: string | null;
  accumulationDelta: string | null;
  status: AccumulationTradeStatus;
  exitPriceUsd: string;
  reentryPriceUsd: string | null;
  createdAt: string;
  closedAt: string | null;
  predictionNotes: string | null;
}

export interface AccumulationTradeAssetSummaryItem {
  assetId: string;
  totalAccumulationDelta: string;
  tradeCount: number;
}

export interface PortfolioAssetPerformance {
  symbol: string;
  exchange: string;
  currentBalance: string;
  totalInvestedUsd: string;
  avgBuyPrice: string;
  currentUnitPriceUsd: string;
  currentValueUsd: string;
  unrealizedPnlUsd: string;
  unrealizedPnlPercent: string | null;
  realizedPnlUsd: string;
  totalPnlUsd: string;
  totalPnlPercent?: number | string | null;
}

export interface AssetSummary {
  assetName: string;
  assetSymbol: string;
  netQuantity: string;
  totalInvested: string;
  totalRealizedProfit: string;
}

export interface PortfolioSummary {
  totalInvestedUsd: string;
  totalCurrentValueUsd: string;
  totalUnrealizedPnlUsd: string;
  totalUnrealizedPnlPercent: string | null;
  totalRealizedPnlUsd: string;
  totalPnlUsd: string;
  totalPnlPercent?: number | string | null;
  totalPnlPercentByAsset?: Record<string, number | string | null> | null;
  totalPnlPercentByExchange?: Record<string, number | string | null> | null;
  unrealizedPnlPercentByAsset: Record<string, string | null>;
  unrealizedPnlPercentByExchange: Record<string, string | null>;
  assets: PortfolioAssetPerformance[];
}

export interface HistoricalDataRow {
  id: string;
  assetId: string;
  assetSymbol: string;
  assetName: string;
  dayDate: string;
  highPrice: string;
  lowPrice: string;
  closingPrice: string;
}

export interface HistoricalMissingAsset {
  assetId: string;
  assetSymbol: string;
  assetName: string;
  missingDate: string;
}

export interface HistoricalDataSyncResult {
  assetsProcessed: number;
  rowsInserted: number;
  assetsSkipped: number;
  skippedAssets: {
    assetId: string;
    assetSymbol: string;
    reason: string;
  }[];
}

export interface HistoricalSyncStartResult {
  status: string;
  message: string;
  startedAt: string;
}

export interface TradeFormPayload {
  assetId: string;
  exchangeId: string;
  grossAmount?: string;
  usdAmount?: string;
  inputMode?: BuyInputMode;
  feeAmount?: string;
  feePercentage?: string;
  feeCurrency?: string;
  unitPriceUsd: string;
  transactionDate?: string;
}

export interface UpdateTransactionPayload {
  grossAmount: string;
  feeAmount?: string;
  feePercentage?: string;
  unitPriceUsd: string;
}

export interface UpdateTransactionNetAmountPayload {
  netAmount: string;
}

export interface PaginatedResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  size: number;
  number: number;
}
