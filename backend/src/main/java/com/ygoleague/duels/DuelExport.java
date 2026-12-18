package com.ygoleague.duels;

import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Site admins' download of played duels (YGO-228): every duel with a person in it from a time range, each with who sat
 * where and the duel service's whole record (spec and every answer), so it replays exactly elsewhere. Built for the
 * learned search bot, which learns from duels people played against the bots (its design doc, "Duels people played").
 * <p>
 * Read-only. Hand tests and site admins' test duels are never exported: nobody really played them.
 */
@Service
public class DuelExport {

    /** What a duel was, from the league app's side. */
    public enum Kind {
        /** A practice duel against the bot: a [Bot Decks] deck, or a random deck. */
        BOT,
        /** A duel against a Gauntlet's bot (YGO-212): Gauntlet deck against Gauntlet deck. */
        GAUNTLET_BOT,
        /** A game of a match between two people, outside any Gauntlet or league. */
        PLAYER,
        /** A game of a Gauntlet challenge between two of its players (YGO-149). */
        GAUNTLET,
        /** A game of a league match (YGO-192). */
        LEAGUE;

        public boolean againstBot() {
            return this == BOT || this == GAUNTLET_BOT;
        }
    }

    /**
     * One seat. A person: {@code user} (public id) and {@code name}, {@code deck} the lobby deck id they played. The bot:
     * {@code bot} true, {@code deck} the label of the deck it played (null user and name).
     */
    public record Seat(int player, boolean bot, String user, String name, String deck) {}

    /** A duel as the export lists it. {@code gauntlet}: its Gauntlet's name; {@code match}: the lobby code of its match. */
    public record Duel(UUID id, Instant createdAt, Kind kind, String status, List<Seat> seats, String gauntlet, String match) {}

    public record Player(String id, String name, int duels) {}

    /** How many duels a download would hold, by kind, and who played them (every player, whichever is chosen). */
    public record Preview(int total, Map<Kind, Integer> byKind, List<Player> players, int limit) {}

    /** What to export: {@code [from, to)}, these kinds, and only duels {@code player} (a public user id) sat in, if set. */
    public record Filter(Instant from, Instant to, Set<Kind> kinds, String player) {}

    /** The most duels one download holds; the zip is built in memory. */
    public static final int LIMIT = 1000;

    private static final String SELECT = """
            select pd.duel_id, pd.created_at, pd.status, pd.player, pd.user_id, u.display_name, pd.deck, pd.purpose,
                   pd.opponent, gn.name, m.code,
                   case when pd.purpose = 'PRACTICE' and g.duel_id is not null then 'GAUNTLET_BOT'
                        when pd.purpose = 'PRACTICE' then 'BOT'
                        when m.season_match_id is not null then 'LEAGUE'
                        when m.gauntlet_id is not null then 'GAUNTLET'
                        else 'PLAYER' end
              from player_duel pd
              join app_user u on u.id = pd.user_id
              left join duel_match m on m.id = pd.match_id
              left join gauntlet_bot_duel g on g.duel_id = pd.duel_id
              left join gauntlet gn on gn.id = coalesce(m.gauntlet_id, g.gauntlet_id)
             where pd.purpose in ('PRACTICE', 'PERSON') and pd.created_at >= ? and pd.created_at < ?
             order by pd.created_at, pd.duel_id, pd.player""";

    private record Row(UUID duel, Instant createdAt, String status, int player, long userId, String name, String deck,
                       String purpose, String opponent, String gauntlet, String match, Kind kind) {}

    private final JdbcClient db;
    private final PublicIds ids;
    private final DuelServiceClient service;
    private final JsonMapper json;

    public DuelExport(JdbcClient db, PublicIds ids, DuelServiceClient service, JsonMapper json) {
        this.db = db;
        this.ids = ids;
        this.service = service;
        this.json = json;
    }

    public Preview preview(Filter f) {
        List<Duel> inRange = duels(f.from(), f.to(), f.kinds());
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Duel d : inRange)
            for (Seat s : d.seats())
                if (!s.bot()) {
                    names.put(s.user(), s.name());
                    counts.merge(s.user(), 1, Integer::sum);
                }
        List<Player> players = counts.entrySet().stream()
                .map(e -> new Player(e.getKey(), names.get(e.getKey()), e.getValue()))
                .sorted((a, b) -> a.duels() != b.duels() ? b.duels() - a.duels() : a.name().compareToIgnoreCase(b.name()))
                .toList();
        List<Duel> chosen = byPlayer(inRange, f.player());
        Map<Kind, Integer> byKind = new EnumMap<>(Kind.class);
        for (Duel d : chosen) byKind.merge(d.kind(), 1, Integer::sum);
        return new Preview(chosen.size(), byKind, players, LIMIT);
    }

    /** The zip: {@code manifest.json} (the filter and every duel listed), then {@code duels/<time>-<id>.json} each. */
    public byte[] zip(Filter f) {
        List<Duel> chosen = byPlayer(duels(f.from(), f.to(), f.kinds()), f.player());
        if (chosen.size() > LIMIT)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    chosen.size() + " duels match; a download holds at most " + LIMIT + ". Choose a shorter time range.");
        if (!chosen.isEmpty() && !service.configured())
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Duels aren't set up on this server");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            List<String> missing = new ArrayList<>();
            for (Duel d : chosen) {
                String log = service.log(d.id());   // the duel service's own JSON, passed through untouched
                if (log == null) missing.add(d.id().toString());
                zip.putNextEntry(new ZipEntry("duels/" + fileName(d)));
                zip.write(("{\"duel\":" + json.writeValueAsString(d) + ",\"log\":" + (log == null ? "null" : log) + "}")
                        .getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            Map<String, Object> manifest = new LinkedHashMap<>();
            manifest.put("exportedAt", Instant.now());
            manifest.put("filter", f);
            manifest.put("count", chosen.size());
            manifest.put("missing", missing);   // deleted on the duel service by their players: listed, with no log
            manifest.put("duels", chosen);
            zip.putNextEntry(new ZipEntry("manifest.json"));
            zip.write(json.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest));
            zip.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    static String fileName(Duel d) {
        return d.createdAt().toString().replace(":", "") + "-" + d.id() + ".json";
    }

    private List<Duel> byPlayer(List<Duel> duels, String player) {
        if (player == null || player.isBlank()) return duels;
        String id = ids.decode(PublicIdType.USER, player).map(u -> ids.encode(PublicIdType.USER, u))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No such player"));
        return duels.stream().filter(d -> d.seats().stream().anyMatch(s -> id.equals(s.user()))).toList();
    }

    /** The duels in {@code [from, to)} of these kinds, oldest first, each with its seats (a bot's included). */
    private List<Duel> duels(Instant from, Instant to, Collection<Kind> kinds) {
        if (from == null || to == null || !from.isBefore(to))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a time range that ends after it starts");
        List<Row> rows = db.sql(SELECT).params(java.sql.Timestamp.from(from), java.sql.Timestamp.from(to)).query(this::row).list();
        Map<UUID, List<Row>> byDuel = new LinkedHashMap<>();
        for (Row r : rows) byDuel.computeIfAbsent(r.duel(), k -> new ArrayList<>()).add(r);
        List<Duel> out = new ArrayList<>();
        for (List<Row> seats : byDuel.values()) {
            Row first = seats.getFirst();
            if (kinds != null && !kinds.isEmpty() && !kinds.contains(first.kind())) continue;
            List<Seat> list = new ArrayList<>();
            for (Row r : seats)
                list.add(new Seat(r.player(), false, ids.encode(PublicIdType.USER, r.userId()), r.name(), r.deck()));
            // A practice duel has one person, at player 0 (Duels.start); the bot is player 1, its deck named in opponent.
            if (first.kind().againstBot()) list.add(new Seat(1, true, null, null, first.opponent()));
            out.add(new Duel(first.duel(), first.createdAt(), first.kind(), first.status(), List.copyOf(list),
                    first.gauntlet(), first.match()));
        }
        return out;
    }

    private Row row(ResultSet rs, int n) throws SQLException {
        return new Row(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), rs.getString(3), rs.getInt(4),
                rs.getLong(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                rs.getString(11), Kind.valueOf(rs.getString(12)));
    }
}
