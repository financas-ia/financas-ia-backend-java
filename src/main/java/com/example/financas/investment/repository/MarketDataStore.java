package com.example.financas.investment.repository;

import com.example.financas.investment.client.MarketCatalogProvider.PricePoint;
import com.example.financas.investment.domain.entity.MarketAsset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * Gravacao em lote do catalogo e do historico, sem carregar entidades: o servidor tem pouca memoria e CPU. Chamar dentro de transacao no
 * contexto de sistema, unico papel que grava nestas tabelas.
 */
@Repository
public class MarketDataStore {

    private static final int BATCH = 500;

    private final JdbcTemplate jdbc;

    public MarketDataStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Ativo novo entra invisivel e so aparece em {@link #publish}; o que ja existe continua como estava. */
    public void upsert(List<MarketAsset> assets) {
        jdbc.batchUpdate("INSERT INTO market_asset (code, name, search_text, type, sector, price, change_percent, active, synced_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, false, ?) ON CONFLICT (code) DO UPDATE SET name = excluded.name, "
                + "search_text = excluded.search_text, type = excluded.type, sector = excluded.sector, price = excluded.price, "
                + "change_percent = excluded.change_percent, synced_at = excluded.synced_at", assets, BATCH, (ps, a) -> {
            ps.setString(1, a.getCode());
            ps.setString(2, a.getName());
            ps.setString(3, a.getSearchText());
            ps.setString(4, a.getType().name());
            ps.setString(5, a.getSector());
            ps.setBigDecimal(6, a.getPrice());
            ps.setBigDecimal(7, a.getChangePercent());
            ps.setTimestamp(8, Timestamp.from(a.getSyncedAt()));
        });
    }

    /** Mostra os ativos vistos desde {@code loadedAt}, o inicio de uma carga em que todas as paginas vieram. */
    public int publish(Instant loadedAt) {
        return jdbc.update("UPDATE market_asset SET active = true WHERE NOT active AND synced_at >= ?", Timestamp.from(loadedAt));
    }

    /** Esconde, sem apagar, os ativos que sumiram da lista. */
    public int deactivateMissing(Instant loadedAt) {
        return jdbc.update("UPDATE market_asset SET active = false WHERE active AND synced_at < ?", Timestamp.from(loadedAt));
    }

    /** Apaga e regrava os pontos do ativo. */
    public void replaceHistory(String code, List<PricePoint> points, Instant fetchedAt) {
        jdbc.update("DELETE FROM asset_price_history WHERE asset_code = ?", code);
        jdbc.batchUpdate("INSERT INTO asset_price_history (asset_code, trade_date, close) VALUES (?, ?, ?)", points, BATCH, (ps, p) -> {
            ps.setString(1, code);
            ps.setObject(2, p.date());
            ps.setBigDecimal(3, p.close());
        });
        jdbc.update("UPDATE market_asset SET history_fetched_at = ? WHERE code = ?", Timestamp.from(fetchedAt), code);
    }
}
