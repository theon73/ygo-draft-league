package com.ygoleague.gauntlet;

import com.ygoleague.catalog.CatalogVersion;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The {@link SynergyIndex} over every Main Deck card, built on first use (about a second for the
 * whole catalog) and rebuilt when the catalog changes (a sync bumps the row count or the latest
 * {@code updated_at}). One index serves every format: offers only ever draw from their own pool.
 */
@Component
class SynergyIndexCache {

    private record Built(String version, SynergyIndex index) {}

    private final JdbcClient jdbc;
    private final CustomArchetypes custom;
    private final CatalogVersion catalogVersion;
    private volatile Built built;

    SynergyIndexCache(JdbcClient jdbc, CustomArchetypes custom, CatalogVersion catalogVersion) {
        this.catalogVersion = catalogVersion;
        this.jdbc = jdbc;
        this.custom = custom;
    }

    SynergyIndex get() {
        String version = catalogVersion.current();
        Built b = built;
        if (b != null && b.version().equals(version)) return b.index();
        synchronized (this) {
            if (built == null || !built.version().equals(version)) {
                var cards = jdbc.sql("""
                                select id, name, archetype, race, attribute, description, frame_type, tcg_date from card
                                where frame_type in ('normal', 'effect', 'ritual', 'normal_pendulum', 'effect_pendulum', 'ritual_pendulum', 'spell', 'trap')""")
                        .query((rs, n) -> new SynergyIndex.CardInfo(rs.getLong("id"), rs.getString("name"), rs.getString("archetype"),
                                rs.getString("race"), rs.getString("attribute"), rs.getString("description"),
                                CardKind.ofFrame(rs.getString("frame_type")) == CardKind.MONSTER,
                                rs.getObject("tcg_date", java.time.LocalDate.class)))
                        .list();
                built = new Built(version, new SynergyIndex(cards, custom.members()));   // custom archetypes (YGO-66)
            }
            return built.index();
        }
    }
}
