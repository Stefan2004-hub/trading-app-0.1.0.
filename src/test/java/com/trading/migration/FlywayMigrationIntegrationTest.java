package com.trading.migration;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Connection;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "run.flyway.it", matches = "true")
class FlywayMigrationIntegrationTest {

    @Test
    void upgradesExistingV17ViewWithoutChangingItsColumns() throws Exception {
        try (EmbeddedPostgres postgres = EmbeddedPostgres.builder().start()) {
            DataSource dataSource = postgres.getPostgresDatabase();
            Flyway throughV17 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("17")
                .load();
            throughV17.migrate();

            List<String> columnsBefore;
            try (Connection connection = dataSource.getConnection();
                 Statement statement = connection.createStatement()) {
                columnsBefore = viewColumns(statement);
                statement.executeUpdate("""
                    INSERT INTO users (id, email, username, auth_provider)
                    VALUES ('99999999-9999-9999-9999-999999999999', 'v18@example.com', 'v18-upgrade', 'LOCAL')
                    """);
                statement.executeUpdate("""
                    INSERT INTO transactions
                        (user_id, asset_id, exchange_id, transaction_type, gross_amount, net_amount,
                         unit_price_usd, total_spent_usd, transaction_date)
                    VALUES
                        ('99999999-9999-9999-9999-999999999999', '11111111-1111-1111-1111-111111111111',
                         'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'BUY', 2, 2, 100, 200,
                         '2026-01-02T10:00:00Z')
                    """);
                statement.executeUpdate("""
                    INSERT INTO transactions
                        (user_id, asset_id, exchange_id, transaction_type, gross_amount, net_amount,
                         unit_price_usd, total_spent_usd, realized_pnl, transaction_date)
                    VALUES
                        ('99999999-9999-9999-9999-999999999999', '11111111-1111-1111-1111-111111111111',
                         'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', 'SELL', 1, 1, 150, 150, 50,
                         '2026-01-03T10:00:00Z')
                    """);
                assertEquals(0, investedOnBinance(statement).compareTo(new BigDecimal("200")));
            }

            Flyway upgrade = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load();
            assertEquals(1, upgrade.migrate().migrationsExecuted);

            try (Connection connection = dataSource.getConnection();
                 Statement statement = connection.createStatement()) {
                assertEquals(columnsBefore, viewColumns(statement));
                assertEquals(0, investedOnBinance(statement).compareTo(new BigDecimal("100")));
                try (ResultSet result = statement.executeQuery(
                    "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '18' AND success = true"
                )) {
                    assertTrue(result.next());
                    assertEquals(1, result.getInt(1));
                }
            }
        }
    }

    private static List<String> viewColumns(Statement statement) throws Exception {
        List<String> columns = new ArrayList<>();
        try (ResultSet result = statement.executeQuery("""
            SELECT a.attname, a.atttypid::regtype::text, a.atttypmod
            FROM pg_attribute a
            WHERE a.attrelid = 'user_portfolio_performance'::regclass
              AND a.attnum > 0 AND NOT a.attisdropped
            ORDER BY a.attnum
            """)) {
            while (result.next()) {
                columns.add(result.getString(1) + ":" + result.getString(2) + ":" + result.getInt(3));
            }
        }
        return columns;
    }

    private static BigDecimal investedOnBinance(Statement statement) throws Exception {
        try (ResultSet result = statement.executeQuery("""
            SELECT total_invested_usd
            FROM user_portfolio_performance
            WHERE user_id = '99999999-9999-9999-9999-999999999999' AND exchange = 'Binance'
            """)) {
            assertTrue(result.next());
            return result.getBigDecimal(1);
        }
    }

    @Test
    void migrationsCleanApplyFromScratch() throws Exception {
        try (EmbeddedPostgres postgres = EmbeddedPostgres.builder().start()) {
            DataSource dataSource = postgres.getPostgresDatabase();
            Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load();

            flyway.clean();
            MigrateResult firstRun = flyway.migrate();
            assertTrue(firstRun.migrationsExecuted >= 5, "Expected at least 5 migrations to run");

            flyway.clean();
            MigrateResult secondRun = flyway.migrate();
            assertEquals(firstRun.migrationsExecuted, secondRun.migrationsExecuted);

            try (java.sql.Connection connection = dataSource.getConnection();
                 Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                 "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true"
             )) {
                assertTrue(resultSet.next());
                assertEquals(secondRun.migrationsExecuted, resultSet.getInt(1));
            }
        }
    }
}
