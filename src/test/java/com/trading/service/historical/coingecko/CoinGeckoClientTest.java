package com.trading.service.historical.coingecko;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoinGeckoClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void partialLatestDayIsIncompleteUntilItsClosingSampleArrives() {
        LocalDate completedDay = LocalDate.of(2026, 11, 29);
        LocalDate partialDay = LocalDate.of(2026, 11, 30);
        ArrayNode prices = objectMapper.createArrayNode();
        addPrice(prices, completedDay, 0, "100");
        addPrice(prices, completedDay, 23, "101");
        addPrice(prices, partialDay, 0, "200");
        addPrice(prices, partialDay, 20, "210");

        List<CoinGeckoClient.CoinGeckoDailyQuote> quotes = CoinGeckoClient.aggregateDailyQuotes(
            prices,
            completedDay,
            partialDay
        );

        assertEquals(2, quotes.size());
        assertTrue(quotes.get(0).complete());
        assertEquals(new BigDecimal("101"), quotes.get(0).closePrice());
        assertFalse(quotes.get(1).complete());
        assertEquals(new BigDecimal("210"), quotes.get(1).closePrice());

        addPrice(prices, partialDay, 23, "220");
        quotes = CoinGeckoClient.aggregateDailyQuotes(prices, completedDay, partialDay);

        assertEquals(2, quotes.size());
        assertTrue(quotes.get(1).complete());
        assertEquals(new BigDecimal("220"), quotes.get(1).closePrice());
        assertEquals(new BigDecimal("220"), quotes.get(1).highPrice());
    }

    @Test
    void closeComesFromNewestSampleNotResponseOrder() {
        LocalDate day = LocalDate.of(2026, 11, 30);
        ArrayNode prices = objectMapper.createArrayNode();
        addPrice(prices, day, 23, "120");
        addPrice(prices, day, 20, "100");

        List<CoinGeckoClient.CoinGeckoDailyQuote> quotes = CoinGeckoClient.aggregateDailyQuotes(prices, day, day);

        assertEquals(1, quotes.size());
        assertTrue(quotes.get(0).complete());
        assertEquals(new BigDecimal("120"), quotes.get(0).closePrice());
        assertEquals(new BigDecimal("120"), quotes.get(0).highPrice());
        assertEquals(new BigDecimal("100"), quotes.get(0).lowPrice());
    }

    private static void addPrice(ArrayNode prices, LocalDate dayDate, int hourUtc, String price) {
        ArrayNode point = prices.addArray();
        point.add(dayDate.atTime(hourUtc, 0).toInstant(ZoneOffset.UTC).toEpochMilli());
        point.add(new BigDecimal(price));
    }
}
