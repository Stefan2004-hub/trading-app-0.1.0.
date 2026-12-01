package com.trading.service.marketalert;

import com.trading.domain.entity.Asset;
import com.trading.domain.entity.AssetHistoricData;
import com.trading.domain.entity.MarketAlert;
import com.trading.domain.entity.User;
import com.trading.domain.enums.MarketAlertStrategyType;
import com.trading.domain.enums.MarketAlertType;
import com.trading.domain.repository.AssetRepository;
import com.trading.domain.repository.AssetHistoricDataRepository;
import com.trading.domain.repository.MarketAlertRepository;
import com.trading.domain.repository.TransactionRepository;
import com.trading.domain.repository.UserRepository;
import com.trading.dto.marketalert.MarketScanResponse;
import com.trading.dto.marketalert.MarketSnapshotDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class MarketAlertServiceImplTest {

    @Mock
    private MarketAlertRepository marketAlertRepository;
    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private AssetRepository assetRepository;
    @Mock
    private AssetHistoricDataRepository assetHistoricDataRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private CacheManager cacheManager;
    @Mock
    private Cache cache;

    @InjectMocks
    private MarketAlertServiceImpl marketAlertService;

    private UUID userId;
    private UUID assetId;
    private User user;
    private Asset asset;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        assetId = UUID.randomUUID();

        user = new User();
        user.setId(userId);

        asset = new Asset();
        asset.setId(assetId);
        asset.setSymbol("BTC");
        asset.setName("Bitcoin");

        lenient().when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        lenient().when(transactionRepository.findDistinctInvestedAssetsByUserId(userId)).thenReturn(List.of(asset));
        lenient().when(assetRepository.findAllByOrderBySymbolAsc()).thenReturn(List.of(asset));
        lenient().when(cacheManager.getCache("marketTechnicalSummary")).thenReturn(cache);
        lenient().when(marketAlertRepository.save(any(MarketAlert.class))).thenAnswer(invocation -> {
            MarketAlert alert = invocation.getArgument(0, MarketAlert.class);
            alert.setId(UUID.randomUUID());
            return alert;
        });
    }

    @Test
    void scanCreatesFixedAndDynamicBuyAlertsWhenSignalMatches() {
        List<AssetHistoricData> rows = buildBuySignalRows();
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId)).thenReturn(rows);
        when(marketAlertRepository.existsByUser_IdAndAsset_IdAndAlertTypeAndStrategyTypeAndTriggerDate(
            userId,
            assetId,
            MarketAlertType.BUY,
            MarketAlertStrategyType.FIXED_14D,
            rows.get(rows.size() - 1).getDayDate()
        )).thenReturn(false);
        when(marketAlertRepository.existsByUser_IdAndAsset_IdAndAlertTypeAndStrategyTypeAndTriggerDate(
            userId,
            assetId,
            MarketAlertType.BUY,
            MarketAlertStrategyType.DYNAMIC,
            rows.get(rows.size() - 1).getDayDate()
        )).thenReturn(false);

        MarketScanResponse response = marketAlertService.scan(userId);

        assertEquals(1, response.assetsProcessed());
        assertEquals(2, response.alertsCreated());
        assertEquals(1, response.fixedAlertsCreated());
        assertEquals(1, response.dynamicAlertsCreated());
        assertEquals(1, response.snapshotsUpdated());
        verify(assetHistoricDataRepository).findAllByAsset_IdOrderByDayDateAsc(assetId);
        verify(cache).put(any(), any());
        verify(marketAlertRepository, times(2)).save(any(MarketAlert.class));
    }

    @Test
    void scanSkipsDuplicatesForSameAssetTypeStrategyAndDate() {
        List<AssetHistoricData> rows = buildBuySignalRows();
        LocalDate triggerDate = rows.get(rows.size() - 1).getDayDate();

        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId)).thenReturn(rows);
        when(marketAlertRepository.existsByUser_IdAndAsset_IdAndAlertTypeAndStrategyTypeAndTriggerDate(
            userId,
            assetId,
            MarketAlertType.BUY,
            MarketAlertStrategyType.FIXED_14D,
            triggerDate
        )).thenReturn(true);
        when(marketAlertRepository.existsByUser_IdAndAsset_IdAndAlertTypeAndStrategyTypeAndTriggerDate(
            userId,
            assetId,
            MarketAlertType.BUY,
            MarketAlertStrategyType.DYNAMIC,
            triggerDate
        )).thenReturn(true);

        MarketScanResponse response = marketAlertService.scan(userId);

        assertEquals(0, response.alertsCreated());
        assertEquals(0, response.fixedAlertsCreated());
        assertEquals(0, response.dynamicAlertsCreated());
        assertEquals(1, response.snapshotsUpdated());
        verify(marketAlertRepository, never()).save(any(MarketAlert.class));
    }

    @Test
    void listTechnicalSummaryReturnsEmptyWhenCacheIsMissing() {
        when(cacheManager.getCache("marketTechnicalSummary")).thenReturn(null);

        List<MarketSnapshotDTO> summary = marketAlertService.listTechnicalSummary();

        assertTrue(summary.isEmpty());
    }

    @Test
    void listTechnicalSummaryReturnsCachedSnapshots() {
        List<MarketSnapshotDTO> cached = List.of(
            new MarketSnapshotDTO("Bitcoin", "BTC", new BigDecimal("30.0000"), new BigDecimal("20.0000"), null, null, LocalDate.of(2026, 2, 22), "UP")
        );
        Cache.ValueWrapper wrapper = () -> cached;
        when(cache.get("GLOBAL")).thenReturn(wrapper);

        List<MarketSnapshotDTO> summary = marketAlertService.listTechnicalSummary();

        assertEquals(1, summary.size());
        assertEquals("BTC", summary.get(0).symbol());
    }

    @Test
    void scanSkipsAssetsWithFewerThanFifteenEligibleCloses() {
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId))
            .thenReturn(buildRowsWithCloses(List.of(
                100, 99, 98, 97, 96, 95, 94, 93, 92, 91, 90, 89, 88, 87
            )));

        MarketScanResponse response = marketAlertService.scan(userId);

        assertEquals(0, response.snapshotsUpdated());
        assertEquals(0, response.alertsCreated());
    }

    @Test
    void scanStoresNullMomentumWhenExactlyFifteenClosesAreAvailable() {
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId))
            .thenReturn(buildBuySignalRows());

        marketAlertService.scan(userId);

        ArgumentCaptor<List<MarketSnapshotDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(cache).put(any(), captor.capture());
        assertNull(captor.getValue().get(0).momentum());
    }

    @Test
    void scanMakesStochasticAveragesAvailableAtSixteenAndEighteenRecords() {
        for (int count = 15; count <= 18; count++) {
            List<AssetHistoricData> rows = new ArrayList<>();
            LocalDate start = LocalDate.of(2026, 1, 1);
            for (int i = 0; i < count; i++) {
                rows.add(row(start.plusDays(i), new BigDecimal("100"), BigDecimal.ZERO, BigDecimal.valueOf(10L + i)));
            }
            when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId)).thenReturn(rows);
            marketAlertService.scan(userId);
        }

        ArgumentCaptor<List<MarketSnapshotDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(cache, times(4)).put(any(), captor.capture());
        List<List<MarketSnapshotDTO>> scans = captor.getAllValues();
        assertEquals(new BigDecimal("24.0000"), scans.get(0).get(0).currentStoch());
        assertNull(scans.get(0).get(0).currentSmoothedStoch());
        assertNull(scans.get(0).get(0).currentStochD());
        assertEquals(new BigDecimal("24.0000"), scans.get(1).get(0).currentSmoothedStoch());
        assertNull(scans.get(1).get(0).currentStochD());
        assertEquals(new BigDecimal("25.0000"), scans.get(2).get(0).currentSmoothedStoch());
        assertNull(scans.get(2).get(0).currentStochD());
        assertEquals(new BigDecimal("26.0000"), scans.get(3).get(0).currentSmoothedStoch());
        assertEquals(new BigDecimal("25.0000"), scans.get(3).get(0).currentStochD());
    }

    @Test
    void scanUsesEachRawReadingOwnWindowAndPersistsRawKForSell() {
        List<AssetHistoricData> rows = buildRowsWithCloses(List.of(
            100, 101, 102, 103, 104, 105, 106, 107, 108,
            109, 110, 111, 112, 113, 114, 115, 116, 117
        ));
        rows.get(3).setHighPrice(new BigDecimal("1000"));
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId)).thenReturn(rows);

        MarketScanResponse response = marketAlertService.scan(userId);

        assertEquals(2, response.alertsCreated());
        assertEquals(1, response.fixedAlertsCreated());
        assertEquals(1, response.dynamicAlertsCreated());
        ArgumentCaptor<List<MarketSnapshotDTO>> snapshots = ArgumentCaptor.forClass(List.class);
        verify(cache).put(any(), snapshots.capture());
        MarketSnapshotDTO snapshot = snapshots.getValue().get(0);
        assertEquals(new BigDecimal("100.0000"), snapshot.currentRsi());
        assertEquals(new BigDecimal("93.3333"), snapshot.currentStoch());
        assertEquals(new BigDecimal("32.1499"), snapshot.currentSmoothedStoch());
        assertEquals(new BigDecimal("11.7542"), snapshot.currentStochD());

        ArgumentCaptor<MarketAlert> alerts = ArgumentCaptor.forClass(MarketAlert.class);
        verify(marketAlertRepository, times(2)).save(alerts.capture());
        assertTrue(alerts.getAllValues().stream().allMatch(alert -> alert.getAlertType() == MarketAlertType.SELL));
        assertTrue(alerts.getAllValues().stream().allMatch(alert -> new BigDecimal("93.3333").equals(alert.getStochValue())));
    }

    @Test
    void scanStoresMomentumAsUpWhenCurrentRsiIsHigherThanYesterday() {
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId))
            .thenReturn(buildRowsWithCloses(List.of(
                100, 99, 98, 97, 96, 95, 94, 93, 92, 91, 90, 89, 88, 87, 120, 121
            )));

        marketAlertService.scan(userId);

        ArgumentCaptor<List<MarketSnapshotDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(cache).put(any(), captor.capture());
        assertEquals("UP", captor.getValue().get(0).momentum());
    }

    @Test
    void scanStoresMomentumAsDownWhenCurrentRsiIsLowerThanYesterday() {
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId))
            .thenReturn(buildRowsWithCloses(List.of(
                100, 110, 111, 112, 113, 114, 115, 116, 117, 118, 119, 120, 121, 122, 90, 80
            )));

        marketAlertService.scan(userId);

        ArgumentCaptor<List<MarketSnapshotDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(cache).put(any(), captor.capture());
        assertEquals("DOWN", captor.getValue().get(0).momentum());
    }

    @Test
    void scanStoresMomentumAsFlatWhenCurrentRsiMatchesYesterday() {
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId))
            .thenReturn(buildRowsWithCloses(List.of(
                100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100
            )));

        marketAlertService.scan(userId);

        ArgumentCaptor<List<MarketSnapshotDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(cache).put(any(), captor.capture());
        assertEquals("FLAT", captor.getValue().get(0).momentum());
    }

    @Test
    void calculateWilderRsiMatchesKnownSeries() {
        List<AssetHistoricData> rows = buildRowsWithCloses(List.of(
            4434, 4409, 4415, 4361, 4433, 4483, 4510, 4542, 4584, 4608, 4589, 4603, 4561, 4628, 4628, 4600
        ));

        List<BigDecimal> rsiValues = MarketAlertServiceImpl.calculateWilderRsiSeries(14, rows);

        assertEquals(2, rsiValues.size());
        assertEquals(70.4641, rsiValues.get(0).doubleValue(), 0.0001);
        assertEquals(66.2496, rsiValues.get(1).doubleValue(), 0.0001);
    }

    @Test
    void calculateWilderRsiReturnsHundredForGainsOnly() {
        assertEquals(new BigDecimal("100"), lastWilderRsi(List.of(
            100, 101, 102, 103, 104, 105, 106, 107, 108, 109, 110, 111, 112, 113, 114
        )));
    }

    @Test
    void calculateWilderRsiReturnsZeroForLossesOnly() {
        assertEquals(new BigDecimal("0"), lastWilderRsi(List.of(
            114, 113, 112, 111, 110, 109, 108, 107, 106, 105, 104, 103, 102, 101, 100
        )));
    }

    @Test
    void calculateWilderRsiReturnsFiftyForFlatPrices() {
        assertEquals(new BigDecimal("50"), lastWilderRsi(List.of(
            100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100, 100
        )));
    }

    @Test
    void signalThresholdsCompareUnroundedRsiValues() {
        assertEquals(
            MarketAlertType.BUY,
            MarketAlertServiceImpl.resolveSignalType(new BigDecimal("29.99996"), new BigDecimal("19.99996"))
        );
        assertNull(MarketAlertServiceImpl.resolveSignalType(new BigDecimal("30.00000"), new BigDecimal("19.99996")));
        assertEquals(
            MarketAlertType.SELL,
            MarketAlertServiceImpl.resolveSignalType(new BigDecimal("70.00004"), new BigDecimal("80.00004"))
        );
        assertNull(MarketAlertServiceImpl.resolveSignalType(new BigDecimal("70.00000"), new BigDecimal("80.00004")));
    }

    @Test
    void scanIgnoresStoredCurrentDayRowAndUsesLatestCompletedRowDate() {
        LocalDate cutoff = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        List<AssetHistoricData> rows = buildRowsWithClosesEndingOn(cutoff, buySignalCloses());
        rows.add(row(cutoff.plusDays(1), new BigDecimal("2"), new BigDecimal("1"), new BigDecimal("1")));
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId)).thenReturn(rows);

        marketAlertService.scan(userId);

        ArgumentCaptor<List<MarketSnapshotDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(cache).put(any(), captor.capture());
        assertEquals(cutoff, captor.getValue().get(0).lastUpdatedDate());
        verify(marketAlertRepository).existsByUser_IdAndAsset_IdAndAlertTypeAndStrategyTypeAndTriggerDate(
            userId,
            assetId,
            MarketAlertType.BUY,
            MarketAlertStrategyType.FIXED_14D,
            cutoff
        );
    }

    @Test
    void scanUsesLastCompletedRowForSnapshotAndAlertDateWhileYesterdayIsIncomplete() {
        LocalDate cutoff = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate lastCompletedDate = cutoff.minusDays(1);
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId))
            .thenReturn(buildRowsWithClosesEndingOn(lastCompletedDate, buySignalCloses()));

        marketAlertService.scan(userId);

        ArgumentCaptor<List<MarketSnapshotDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(cache).put(any(), captor.capture());
        assertEquals(lastCompletedDate, captor.getValue().get(0).lastUpdatedDate());
        verify(marketAlertRepository).existsByUser_IdAndAsset_IdAndAlertTypeAndStrategyTypeAndTriggerDate(
            userId,
            assetId,
            MarketAlertType.BUY,
            MarketAlertStrategyType.FIXED_14D,
            lastCompletedDate
        );
    }

    @Test
    void scanUsesLatestDateAfterEarlierDateIsBackfilled() {
        LocalDate cutoff = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        LocalDate backfilledDate = cutoff.minusDays(1);
        List<AssetHistoricData> rows = buildRowsWithClosesEndingOn(cutoff, buySignalCloses());
        when(assetHistoricDataRepository.findAllByAsset_IdOrderByDayDateAsc(assetId)).thenReturn(rows);

        marketAlertService.scan(userId);

        ArgumentCaptor<List<MarketSnapshotDTO>> snapshotsCaptor = ArgumentCaptor.forClass(List.class);
        verify(cache).put(any(), snapshotsCaptor.capture());
        assertEquals(cutoff, snapshotsCaptor.getValue().get(0).lastUpdatedDate());

        ArgumentCaptor<MarketAlert> alertCaptor = ArgumentCaptor.forClass(MarketAlert.class);
        verify(marketAlertRepository, times(2)).save(alertCaptor.capture());
        assertTrue(alertCaptor.getAllValues().stream().allMatch(alert -> cutoff.equals(alert.getTriggerDate())));
        assertTrue(alertCaptor.getAllValues().stream().noneMatch(alert -> backfilledDate.equals(alert.getTriggerDate())));
    }

    @Test
    void cutoffDateUsesUtcAroundMidnight() {
        assertEquals(
            LocalDate.of(2026, 11, 29),
            MarketAlertServiceImpl.cutoffDateUtc(java.time.Instant.parse("2026-11-30T23:30:00Z"))
        );
        assertEquals(
            LocalDate.of(2026, 11, 30),
            MarketAlertServiceImpl.cutoffDateUtc(java.time.Instant.parse("2026-12-01T00:30:00Z"))
        );
    }

    private static BigDecimal lastWilderRsi(List<Integer> closes) {
        List<BigDecimal> rsiValues = MarketAlertServiceImpl.calculateWilderRsiSeries(14, buildRowsWithCloses(closes));
        return rsiValues.get(rsiValues.size() - 1);
    }

    private static List<AssetHistoricData> buildBuySignalRows() {
        return buildRowsWithClosesEndingOn(LocalDate.of(2026, 1, 15), buySignalCloses());
    }

    private static List<BigDecimal> buySignalCloses() {
        return List.of(
            new BigDecimal("100"),
            new BigDecimal("101"),
            new BigDecimal("97"),
            new BigDecimal("94"),
            new BigDecimal("91"),
            new BigDecimal("88"),
            new BigDecimal("85"),
            new BigDecimal("82"),
            new BigDecimal("79"),
            new BigDecimal("76"),
            new BigDecimal("73"),
            new BigDecimal("70"),
            new BigDecimal("67"),
            new BigDecimal("64"),
            new BigDecimal("61")
        );
    }

    private static List<AssetHistoricData> buildRowsWithClosesEndingOn(LocalDate endDate, List<BigDecimal> closes) {
        List<AssetHistoricData> rows = new ArrayList<>();
        LocalDate startDate = endDate.minusDays(closes.size() - 1L);
        for (int i = 0; i < closes.size(); i++) {
            BigDecimal close = closes.get(i);
            rows.add(row(startDate.plusDays(i), close.add(BigDecimal.ONE), close.subtract(BigDecimal.ONE), close));
        }
        return rows;
    }

    private static AssetHistoricData row(LocalDate date, BigDecimal high, BigDecimal low, BigDecimal close) {
        AssetHistoricData row = new AssetHistoricData();
        row.setDayDate(date);
        row.setHighPrice(high);
        row.setLowPrice(low);
        row.setClosingPrice(close);
        row.setCreatedAt(OffsetDateTime.now());
        return row;
    }

    private static List<AssetHistoricData> buildRowsWithCloses(List<Integer> closes) {
        List<AssetHistoricData> rows = new ArrayList<>();
        LocalDate startDate = LocalDate.of(2026, 1, 1);
        for (int i = 0; i < closes.size(); i++) {
            BigDecimal close = new BigDecimal(closes.get(i));
            rows.add(row(startDate.plusDays(i), close.add(BigDecimal.ONE), close.subtract(BigDecimal.ONE), close));
        }
        return rows;
    }
}
