package com.trading.service.historical;

import com.trading.domain.entity.Asset;
import com.trading.domain.entity.AssetHistoricData;
import com.trading.domain.repository.AssetRepository;
import com.trading.domain.repository.AssetHistoricDataRepository;
import com.trading.dto.historical.HistoricalDataSyncResponse;
import com.trading.dto.historical.HistoricalSyncStartResponse;
import com.trading.dto.historical.SkippedAssetSyncItem;
import com.trading.service.historical.coingecko.CoinGeckoClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class HistoricalDataServiceImplTest {

    @Mock
    private AssetRepository assetRepository;
    @Mock
    private AssetHistoricDataRepository assetHistoricDataRepository;
    @Mock
    private CoinGeckoClient coinGeckoClient;
    @Mock
    private HistoricalSyncAsyncRunner historicalSyncAsyncRunner;
    private HistoricalSyncProperties historicalSyncProperties;

    private HistoricalDataServiceImpl historicalDataService;

    private UUID userId;
    private Asset btcAsset;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        historicalSyncProperties = new HistoricalSyncProperties(50, 0);
        historicalDataService = new HistoricalDataServiceImpl(
            assetRepository,
            assetHistoricDataRepository,
            coinGeckoClient,
            historicalSyncProperties,
            historicalSyncAsyncRunner
        );
        btcAsset = new Asset();
        btcAsset.setId(UUID.randomUUID());
        btcAsset.setSymbol("BTC");
        btcAsset.setName("Bitcoin");
        btcAsset.setCoinGeckoId("bitcoin");
    }

    @Test
    void syncIncrementalDeletesTodayRowsBeforeSync() {
        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of());

        historicalDataService.syncIncremental(userId, null);

        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        var inOrder = inOrder(assetHistoricDataRepository, assetRepository);
        inOrder.verify(assetRepository).findAllByOrderBySymbolAsc();
        inOrder.verify(assetHistoricDataRepository).deleteByDayDate(todayUtc);
        verify(assetHistoricDataRepository, never()).deleteByDayDateAndAsset_Id(any(), any());
    }

    @Test
    void syncIncrementalDeletesTodayAndThenSavesNewQuotes() {
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        LocalDate syncEndDate = todayUtc.minusDays(1);
        LocalDate latestExisting = syncEndDate.minusDays(1);
        LocalDate expectedStart = latestExisting.plusDays(1);

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(latestExisting);
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), expectedStart, syncEndDate)).thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", expectedStart, syncEndDate)).thenReturn(List.of(
            new CoinGeckoClient.CoinGeckoDailyQuote(
                expectedStart,
                new java.math.BigDecimal("68000.00"),
                new java.math.BigDecimal("65000.00"),
                new java.math.BigDecimal("67000.00")
            )
        ));

        HistoricalDataSyncResponse response = historicalDataService.syncIncremental(userId, null);

        assertEquals(1, response.assetsProcessed());
        assertEquals(1, response.rowsInserted());
        assertEquals(0, response.assetsSkipped());
        verify(assetHistoricDataRepository).deleteByDayDate(todayUtc);
        verify(assetHistoricDataRepository, never()).deleteByDayDateAndAsset_Id(any(), any());

        ArgumentCaptor<List<AssetHistoricData>> rowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(assetHistoricDataRepository).saveAll(rowsCaptor.capture());
        List<AssetHistoricData> savedRows = rowsCaptor.getValue();
        assertEquals(1, savedRows.size());
        assertEquals(expectedStart, savedRows.get(0).getDayDate());
        assertEquals(btcAsset.getId(), savedRows.get(0).getAsset().getId());
    }

    @Test
    void syncIncrementalRateLimitStillPropagates() {
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        LocalDate syncEndDate = todayUtc.minusDays(1);

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(syncEndDate.minusDays(1));
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), syncEndDate, syncEndDate)).thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", syncEndDate, syncEndDate))
            .thenThrow(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "CoinGecko rate limit reached."));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> historicalDataService.syncIncremental(userId, null));

        assertEquals(HttpStatus.TOO_MANY_REQUESTS.value(), ex.getStatusCode().value());
        verify(assetHistoricDataRepository).deleteByDayDate(todayUtc);
        verify(assetHistoricDataRepository, never()).deleteByDayDateAndAsset_Id(any(), any());
        verify(assetHistoricDataRepository, never()).saveAll(any());
    }

    @Test
    void syncIncrementalNon429ErrorSkipsAssetAndKeepsFlow() {
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        LocalDate syncEndDate = todayUtc.minusDays(1);

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(syncEndDate.minusDays(1));
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), syncEndDate, syncEndDate)).thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes(eq("bitcoin"), eq(syncEndDate), eq(syncEndDate)))
            .thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "upstream failed"));

        HistoricalDataSyncResponse response = historicalDataService.syncIncremental(userId, null);

        assertEquals(1, response.assetsProcessed());
        assertEquals(0, response.rowsInserted());
        assertEquals(1, response.assetsSkipped());
        assertEquals(1, response.skippedAssets().size());
        SkippedAssetSyncItem skipped = response.skippedAssets().get(0);
        assertEquals(btcAsset.getId(), skipped.assetId());
        assertEquals("BTC", skipped.assetSymbol());
        assertEquals("upstream failed", skipped.reason());
        verify(assetHistoricDataRepository).deleteByDayDate(todayUtc);
        verify(assetHistoricDataRepository, never()).deleteByDayDateAndAsset_Id(any(), any());
    }

    @Test
    void cleanAndResetDeletesAllThenFetchesAllAssetsFromThirtyDayLookback() {
        LocalDate syncEndDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate resetStartDate = syncEndDate.minusDays(29);
        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), resetStartDate, syncEndDate)).thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", resetStartDate, syncEndDate)).thenReturn(List.of());

        HistoricalDataSyncResponse response = historicalDataService.cleanAndReset(userId);

        assertEquals(1, response.assetsProcessed());
        assertEquals(0, response.rowsInserted());
        verify(assetHistoricDataRepository).deleteAllInBatch();
        verify(coinGeckoClient).fetchDailyQuotes("bitcoin", resetStartDate, syncEndDate);
    }

    @Test
    void firstRefreshRequestsSixtyCompletedDailyCloses() {
        LocalDate syncEndDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate expectedStart = syncEndDate.minusDays(59);
        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), expectedStart, syncEndDate))
            .thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", expectedStart, syncEndDate)).thenReturn(List.of());

        historicalDataService.syncIncremental(userId, null);

        verify(coinGeckoClient).fetchDailyQuotes("bitcoin", expectedStart, syncEndDate);
    }

    @Test
    void firstRefreshSavesAvailableHistoryWhenProviderReturnsFewerThanSixtyDays() {
        LocalDate syncEndDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate expectedStart = syncEndDate.minusDays(59);
        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), expectedStart, syncEndDate))
            .thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", expectedStart, syncEndDate)).thenReturn(List.of(
            new CoinGeckoClient.CoinGeckoDailyQuote(expectedStart, new java.math.BigDecimal("100"), new java.math.BigDecimal("90"), new java.math.BigDecimal("95")),
            new CoinGeckoClient.CoinGeckoDailyQuote(expectedStart.plusDays(1), new java.math.BigDecimal("101"), new java.math.BigDecimal("91"), new java.math.BigDecimal("96")),
            new CoinGeckoClient.CoinGeckoDailyQuote(expectedStart.plusDays(2), new java.math.BigDecimal("102"), new java.math.BigDecimal("92"), new java.math.BigDecimal("97"))
        ));

        HistoricalDataSyncResponse response = historicalDataService.syncIncremental(userId, null);

        assertEquals(3, response.rowsInserted());
        ArgumentCaptor<List<AssetHistoricData>> rowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(assetHistoricDataRepository).saveAll(rowsCaptor.capture());
        assertEquals(3, rowsCaptor.getValue().size());
    }

    @Test
    void firstRefreshExcludesCurrentDayProviderPoint() {
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        LocalDate syncEndDate = todayUtc.minusDays(1);
        LocalDate expectedStart = syncEndDate.minusDays(59);
        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), expectedStart, syncEndDate))
            .thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", expectedStart, syncEndDate)).thenReturn(List.of(
            new CoinGeckoClient.CoinGeckoDailyQuote(syncEndDate, new java.math.BigDecimal("100"), new java.math.BigDecimal("90"), new java.math.BigDecimal("95")),
            new CoinGeckoClient.CoinGeckoDailyQuote(todayUtc, new java.math.BigDecimal("110"), new java.math.BigDecimal("100"), new java.math.BigDecimal("105"))
        ));

        historicalDataService.syncIncremental(userId, null);

        ArgumentCaptor<List<AssetHistoricData>> rowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(assetHistoricDataRepository).saveAll(rowsCaptor.capture());
        assertEquals(1, rowsCaptor.getValue().size());
        assertEquals(syncEndDate, rowsCaptor.getValue().get(0).getDayDate());
    }

    @Test
    void partialYesterdayCloseIsNotSavedAndIsRetriedUntilComplete() {
        LocalDate syncEndDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate lastCompletedDate = syncEndDate.minusDays(1);
        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(lastCompletedDate);
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), syncEndDate, syncEndDate))
            .thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", syncEndDate, syncEndDate)).thenReturn(
            List.of(new CoinGeckoClient.CoinGeckoDailyQuote(
                syncEndDate,
                new java.math.BigDecimal("110"),
                new java.math.BigDecimal("100"),
                new java.math.BigDecimal("105"),
                false
            )),
            List.of(new CoinGeckoClient.CoinGeckoDailyQuote(
                syncEndDate,
                new java.math.BigDecimal("120"),
                new java.math.BigDecimal("100"),
                new java.math.BigDecimal("118"),
                true
            ))
        );

        HistoricalDataSyncResponse firstRefresh = historicalDataService.syncIncremental(userId, null);

        assertEquals(0, firstRefresh.rowsInserted());
        verify(assetHistoricDataRepository, never()).saveAll(any());

        HistoricalDataSyncResponse secondRefresh = historicalDataService.syncIncremental(userId, null);

        assertEquals(1, secondRefresh.rowsInserted());
        ArgumentCaptor<List<AssetHistoricData>> rowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(assetHistoricDataRepository).saveAll(rowsCaptor.capture());
        assertEquals(syncEndDate, rowsCaptor.getValue().get(0).getDayDate());
        verify(coinGeckoClient, times(2)).fetchDailyQuotes("bitcoin", syncEndDate, syncEndDate);
    }

    @Test
    void incompleteDayBeforeNewerDayIsRetriedAfterNewerDayIsSaved() {
        LocalDate syncEndDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate gapDate = syncEndDate.minusDays(1);
        LocalDate priorDate = syncEndDate.minusDays(2);

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(priorDate, syncEndDate, syncEndDate);
        when(assetHistoricDataRepository.findEarliestDayDateByAssetId(btcAsset.getId())).thenReturn(priorDate);
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), priorDate, syncEndDate))
            .thenReturn(
                Set.of(priorDate),
                Set.of(priorDate, syncEndDate),
                Set.of(priorDate, gapDate, syncEndDate)
            );
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", gapDate, syncEndDate)).thenReturn(
            List.of(
                quote(gapDate, "105", false),
                quote(syncEndDate, "118", true)
            ),
            List.of(
                quote(gapDate, "112", true),
                quote(syncEndDate, "118", true)
            )
        );

        HistoricalDataSyncResponse firstRefresh = historicalDataService.syncIncremental(userId, null);
        HistoricalDataSyncResponse secondRefresh = historicalDataService.syncIncremental(userId, null);
        HistoricalDataSyncResponse thirdRefresh = historicalDataService.syncIncremental(userId, null);

        assertEquals(1, firstRefresh.rowsInserted());
        assertEquals(1, secondRefresh.rowsInserted());
        assertEquals(0, thirdRefresh.rowsInserted());

        ArgumentCaptor<List<AssetHistoricData>> rowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(assetHistoricDataRepository, times(2)).saveAll(rowsCaptor.capture());
        assertEquals(
            List.of(syncEndDate),
            rowsCaptor.getAllValues().get(0).stream().map(AssetHistoricData::getDayDate).toList()
        );
        assertEquals(
            List.of(gapDate),
            rowsCaptor.getAllValues().get(1).stream().map(AssetHistoricData::getDayDate).toList()
        );
        verify(coinGeckoClient, times(2)).fetchDailyQuotes("bitcoin", gapDate, syncEndDate);
    }

    @Test
    void providerOmittedDayIsDetectedAsGapAndRetried() {
        LocalDate syncEndDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate gapDate = syncEndDate.minusDays(1);
        LocalDate priorDate = syncEndDate.minusDays(2);

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(priorDate, syncEndDate);
        when(assetHistoricDataRepository.findEarliestDayDateByAssetId(btcAsset.getId())).thenReturn(priorDate);
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), priorDate, syncEndDate))
            .thenReturn(
                Set.of(priorDate),
                Set.of(priorDate, syncEndDate)
            );
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", gapDate, syncEndDate)).thenReturn(
            List.of(quote(syncEndDate, "118", true)),
            List.of(
                quote(gapDate, "112", true),
                quote(syncEndDate, "118", true)
            )
        );

        HistoricalDataSyncResponse firstRefresh = historicalDataService.syncIncremental(userId, null);
        HistoricalDataSyncResponse secondRefresh = historicalDataService.syncIncremental(userId, null);

        assertEquals(1, firstRefresh.rowsInserted());
        assertEquals(1, secondRefresh.rowsInserted());

        ArgumentCaptor<List<AssetHistoricData>> rowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(assetHistoricDataRepository, times(2)).saveAll(rowsCaptor.capture());
        assertEquals(
            List.of(syncEndDate),
            rowsCaptor.getAllValues().get(0).stream().map(AssetHistoricData::getDayDate).toList()
        );
        assertEquals(
            List.of(gapDate),
            rowsCaptor.getAllValues().get(1).stream().map(AssetHistoricData::getDayDate).toList()
        );
        verify(coinGeckoClient, times(2)).fetchDailyQuotes("bitcoin", gapDate, syncEndDate);
    }

    @Test
    void completeRecentWindowDoesNotWidenIncrementalFetch() {
        LocalDate syncEndDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate firstStoredDate = syncEndDate.minusDays(10);
        LocalDate latestExistingDate = syncEndDate.minusDays(1);

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(latestExistingDate);
        when(assetHistoricDataRepository.findEarliestDayDateByAssetId(btcAsset.getId())).thenReturn(firstStoredDate);
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), firstStoredDate, syncEndDate))
            .thenReturn(datesBetween(firstStoredDate, latestExistingDate));
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", syncEndDate, syncEndDate))
            .thenReturn(List.of(quote(syncEndDate, "100", true)));

        HistoricalDataSyncResponse response = historicalDataService.syncIncremental(userId, null);

        assertEquals(1, response.rowsInserted());
        verify(coinGeckoClient).fetchDailyQuotes("bitcoin", syncEndDate, syncEndDate);
    }

    @Test
    void longCatchUpSplitsRequestsToRetainIntradaySampling() {
        LocalDate syncEndDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate latestStoredDate = syncEndDate.minusDays(100);
        LocalDate startDate = latestStoredDate.plusDays(1);
        LocalDate firstChunkEndDate = startDate.plusDays(89);
        LocalDate secondChunkStartDate = firstChunkEndDate.plusDays(1);

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(latestStoredDate);
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), startDate, syncEndDate))
            .thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", startDate, firstChunkEndDate))
            .thenReturn(completeQuotes(startDate, firstChunkEndDate));
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", secondChunkStartDate, syncEndDate))
            .thenReturn(completeQuotes(secondChunkStartDate, syncEndDate));

        HistoricalDataSyncResponse response = historicalDataService.syncIncremental(userId, null);

        assertEquals(100, response.rowsInserted());
        verify(coinGeckoClient).fetchDailyQuotes("bitcoin", startDate, firstChunkEndDate);
        verify(coinGeckoClient).fetchDailyQuotes("bitcoin", secondChunkStartDate, syncEndDate);
        ArgumentCaptor<List<AssetHistoricData>> rowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(assetHistoricDataRepository).saveAll(rowsCaptor.capture());
        assertEquals(100, rowsCaptor.getValue().size());
        assertEquals(startDate, rowsCaptor.getValue().get(0).getDayDate());
        assertEquals(syncEndDate, rowsCaptor.getValue().get(99).getDayDate());
    }

    @Test
    void syncIncrementalRequestsMissingYesterdayWhenStoredCurrentDayRowExists() {
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        LocalDate syncEndDate = todayUtc.minusDays(1);
        LocalDate lastEligibleStoredDate = syncEndDate.minusDays(2);
        LocalDate expectedStart = syncEndDate.minusDays(1);

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(lastEligibleStoredDate);
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), expectedStart, syncEndDate))
            .thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", expectedStart, syncEndDate)).thenReturn(List.of());

        historicalDataService.syncIncremental(userId, null);

        verify(assetHistoricDataRepository).findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate);
        verify(coinGeckoClient).fetchDailyQuotes("bitcoin", expectedStart, syncEndDate);
    }

    @Test
    void syncCutoffDateUsesUtcAroundMidnight() {
        assertEquals(
            LocalDate.of(2026, 11, 29),
            HistoricalDataServiceImpl.syncCutoffDateUtc(Instant.parse("2026-11-30T23:30:00Z"))
        );
        assertEquals(
            LocalDate.of(2026, 11, 30),
            HistoricalDataServiceImpl.syncCutoffDateUtc(Instant.parse("2026-12-01T00:30:00Z"))
        );
        assertEquals(
            LocalDate.of(2026, 11, 29),
            HistoricalDataServiceImpl.syncCutoffDateUtc(Instant.parse("2026-11-30T22:30:00Z"))
        );
    }

    @Test
    void syncIncrementalSkipsExistingRowsAndStillInsertsNewRows() {
        LocalDate syncEndDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate startDate = syncEndDate.minusDays(1);
        LocalDate existingDate = startDate;
        LocalDate newDate = syncEndDate;

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(startDate.minusDays(1));
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), startDate, syncEndDate)).thenReturn(Set.of(existingDate));
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", startDate, syncEndDate)).thenReturn(List.of(
            new CoinGeckoClient.CoinGeckoDailyQuote(existingDate, new java.math.BigDecimal("100"), new java.math.BigDecimal("90"), new java.math.BigDecimal("95")),
            new CoinGeckoClient.CoinGeckoDailyQuote(newDate, new java.math.BigDecimal("110"), new java.math.BigDecimal("100"), new java.math.BigDecimal("105"))
        ));

        HistoricalDataSyncResponse response = historicalDataService.syncIncremental(userId, null);

        assertEquals(1, response.rowsInserted());
        verify(assetHistoricDataRepository).saveAll(any());
    }

    @Test
    void syncIncrementalInvokesBatchSleepHookBetweenBatches() {
        HistoricalDataServiceImpl serviceWithSpySleep = spy(new HistoricalDataServiceImpl(
            assetRepository,
            assetHistoricDataRepository,
            coinGeckoClient,
            new HistoricalSyncProperties(1, 1000),
            historicalSyncAsyncRunner
        ));
        doNothing().when(serviceWithSpySleep).sleepAfterBatchIfNeeded(anyInt(), anyInt());
        Asset secondAsset = new Asset();
        secondAsset.setId(UUID.randomUUID());
        secondAsset.setSymbol("ETH");
        secondAsset.setName("Ethereum");
        secondAsset.setCoinGeckoId("ethereum");

        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        LocalDate syncEndDate = todayUtc.minusDays(1);
        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset, secondAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(any(), eq(syncEndDate)))
            .thenReturn(syncEndDate.minusDays(1));
        when(assetHistoricDataRepository.findExistingDayDates(any(), eq(syncEndDate), eq(syncEndDate))).thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes(any(), any(), any())).thenReturn(List.of());

        serviceWithSpySleep.syncIncremental(userId, null);

        verify(serviceWithSpySleep).sleepAfterBatchIfNeeded(1, 2);
        verify(serviceWithSpySleep).sleepAfterBatchIfNeeded(2, 2);
    }

    @Test
    void syncIncrementalWithSpecificAssetRefreshesOnlySelectedAsset() {
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        LocalDate syncEndDate = todayUtc.minusDays(1);
        LocalDate latestExisting = syncEndDate.minusDays(1);
        when(assetRepository.findById(btcAsset.getId())).thenReturn(Optional.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(latestExisting);
        when(assetHistoricDataRepository.findExistingDayDates(btcAsset.getId(), syncEndDate, syncEndDate)).thenReturn(Set.of());
        when(coinGeckoClient.fetchDailyQuotes("bitcoin", syncEndDate, syncEndDate)).thenReturn(List.of());

        HistoricalDataSyncResponse response = historicalDataService.syncIncremental(userId, btcAsset.getId());

        assertEquals(1, response.assetsProcessed());
        verify(assetRepository).findById(btcAsset.getId());
        verify(assetRepository, never()).findAllByOrderBySymbolAsc();
        verify(assetHistoricDataRepository).deleteByDayDateAndAsset_Id(todayUtc, btcAsset.getId());
        verify(assetHistoricDataRepository, never()).deleteByDayDate(todayUtc);
    }

    @Test
    void syncIncrementalWithUnknownAssetThrows() {
        UUID unknownAssetId = UUID.randomUUID();
        when(assetRepository.findById(unknownAssetId)).thenReturn(Optional.empty());

        IllegalArgumentException ex = assertThrows(
            IllegalArgumentException.class,
            () -> historicalDataService.syncIncremental(userId, unknownAssetId)
        );

        assertEquals("Asset not found: " + unknownAssetId, ex.getMessage());
        verify(assetHistoricDataRepository, never()).deleteByDayDate(any());
        verify(assetHistoricDataRepository, never()).deleteByDayDateAndAsset_Id(any(), any());
        verify(assetHistoricDataRepository, never()).saveAll(any());
    }

    @Test
    void listAssetsNeedingRefreshTodayReturnsMissingAssetsForYesterdayUtc() {
        LocalDate syncCutoffDate = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        when(assetRepository.findAssetsMissingHistoricalDataForDay(syncCutoffDate)).thenReturn(List.of(btcAsset));

        var response = historicalDataService.listAssetsNeedingRefreshToday(userId);

        assertEquals(1, response.size());
        assertEquals(btcAsset.getId(), response.get(0).assetId());
        assertEquals("BTC", response.get(0).assetSymbol());
        assertEquals("Bitcoin", response.get(0).assetName());
        assertEquals(syncCutoffDate, response.get(0).missingDate());
    }

    @Test
    void syncIncrementalSkipsApiCallWhenAssetAlreadySyncedThroughYesterday() {
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        LocalDate syncEndDate = todayUtc.minusDays(1);

        when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(btcAsset));
        when(assetHistoricDataRepository.findLatestDayDateByAssetIdOnOrBefore(btcAsset.getId(), syncEndDate))
            .thenReturn(syncEndDate);

        HistoricalDataSyncResponse response = historicalDataService.syncIncremental(userId, null);

        assertEquals(1, response.assetsProcessed());
        assertEquals(0, response.rowsInserted());
        assertEquals(0, response.assetsSkipped());
        verify(assetHistoricDataRepository).deleteByDayDate(todayUtc);
        verify(assetHistoricDataRepository, never()).findExistingDayDates(any(), any(), any());
        verify(coinGeckoClient, never()).fetchDailyQuotes(any(), any(), any());
    }

    @Test
    void startExtremeSyncReturnsStartedResponseAndSchedulesBackgroundJob() {
        HistoricalSyncStartResponse response = historicalDataService.startExtremeSync(userId);

        assertEquals("STARTED", response.status());
        assertEquals("Sync Started", response.message());
        verify(historicalSyncAsyncRunner, times(1)).runExtremeSync(any(Runnable.class));
    }

    private static CoinGeckoClient.CoinGeckoDailyQuote quote(LocalDate dayDate, String closePrice, boolean complete) {
        BigDecimal close = new BigDecimal(closePrice);
        return new CoinGeckoClient.CoinGeckoDailyQuote(
            dayDate,
            close.add(BigDecimal.ONE),
            close.subtract(BigDecimal.ONE),
            close,
            complete
        );
    }

    private static Set<LocalDate> datesBetween(LocalDate startDate, LocalDate endDate) {
        Set<LocalDate> dates = new java.util.HashSet<>();
        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            dates.add(date);
        }
        return dates;
    }

    private static List<CoinGeckoClient.CoinGeckoDailyQuote> completeQuotes(LocalDate startDate, LocalDate endDate) {
        List<CoinGeckoClient.CoinGeckoDailyQuote> quotes = new ArrayList<>();
        LocalDate date = startDate;
        while (!date.isAfter(endDate)) {
            quotes.add(new CoinGeckoClient.CoinGeckoDailyQuote(
                date,
                new BigDecimal("102"),
                new BigDecimal("98"),
                new BigDecimal("100")
            ));
            date = date.plusDays(1);
        }
        return quotes;
    }
}
