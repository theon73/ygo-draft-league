package com.ygoleague.cosmetic;

import com.ygoleague.common.PublicIdType;
import com.ygoleague.common.PublicIds;
import com.ygoleague.image.UploadStore;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Card sleeves and duel mats (YGO-279, docs/cosmetics.md). A player shows one sleeve and one mat in every duel: the
 * standard look, one of their own uploads (up to {@value CosmeticKind#UPLOADS_EACH} of each kind), a card's artwork,
 * or a designed pattern the site draws in their colour. Everyone in the duel sees them, spectators too; an upload can
 * be reported, and a site admin removes it (Theo's calls, 2026-12-27).
 */
@Service
public class Cosmetics {

    /**
     * The designed patterns, drawn by the frontend in the player's colour ({@code pages/duel/looks.ts}): a name here
     * and a drawing there. Adding one means both; removing one would leave players who chose it on the standard look.
     */
    public static final List<String> DESIGNS = List.of("arena", "nebula", "sigil", "scales", "circuit", "sunburst", "tide", "royal");

    /**
     * What a player shows, for one kind. {@code kind}: {@code upload} ({@code key}, {@code url}), {@code card} (an
     * artwork's {@code passcode}) or {@code design} ({@code design}). Null is the standard look.
     */
    public record LookView(String kind, String key, String url, Long passcode, String design, Frame frame) {}

    /**
     * Which part of a card's art fills a sleeve or mat (Theo, 2026-12-27: the art fills it, and the player chooses what's
     * cut off): the cut's top left corner ({@code x}, {@code y}) and its width ({@code w}), as fractions of the art's width
     * and height. Its height follows from the sleeve's or mat's shape. Null: the middle, as large as it fits.
     */
    public record Frame(Double x, Double y, Double w) {
        /** Inside the art, give or take the browser's rounding (a cut flush with an edge can come out at -1e-17). */
        boolean valid() {
            return x != null && y != null && w != null && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(w)
                    && x >= -SLACK && y >= -SLACK && y < 1 && w > 0.01 && w <= 1 + SLACK && x + w <= 1 + SLACK;
        }

        String stored() {
            double ww = Math.min(1, w), xx = Math.min(Math.max(0, x), 1 - ww), yy = Math.max(0, y);
            return String.format(Locale.ROOT, "%.4f,%.4f,%.4f", xx, yy, ww);
        }

        private static final double SLACK = 0.001;

        static Frame parse(String s) {
            String[] parts = s.split(",");
            if (parts.length != 3) return null;
            try {
                Frame f = new Frame(Double.parseDouble(parts[0]), Double.parseDouble(parts[1]), Double.parseDouble(parts[2]));
                return f.valid() ? f : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** One of your uploads. {@code name}: what you called it, null if you didn't (only you and site admins see it). */
    public record UploadView(String key, String url, String name, Instant createdAt) {}

    /** The longest an upload's name can be. */
    public static final int NAME_MAX = 40;

    /** An upload's name, tidied: spaces trimmed and runs of them made one; blank is no name. Too long is refused. */
    static String name(String raw) {
        if (raw == null) return null;
        String n = raw.strip().replaceAll("\\s+", " ");
        if (n.isEmpty()) return null;
        if (n.codePointCount(0, n.length()) > NAME_MAX) throw bad("A name is at most " + NAME_MAX + " characters");
        return n;
    }

    /** Your own: what you show, your uploads of each kind (newest first) and what's on offer. */
    public record Mine(LookView sleeve, LookView mat, List<UploadView> sleeves, List<UploadView> mats, int uploadsEach,
                       List<String> designs, String sleeveColour, String matColour) {}

    /** What to show: {@code kind} null (or {@code standard}) for the standard look, else as {@link LookView}. */
    public record LookRequest(String kind, String key, Long passcode, String design, Frame frame, String colour) {}

    /**
     * One seat's sleeve and mat in a duel; null for each that's the standard look. The colours (YGO-280): the sleeve's
     * border and the outlines and text of the player's half of the field, {@code #rrggbb}; null is the site's own.
     */
    public record SeatLooks(LookView sleeve, LookView mat, String sleeveColour, String matColour) {}

    /** A colour as stored: {@code #rrggbb} in lower case; null or blank is the site's own. */
    static String colour(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String c = raw.strip().toLowerCase(Locale.ROOT);
        if (!c.matches("#[0-9a-f]{6}")) throw bad("A colour is written #rrggbb");
        return c;
    }

    /** An upload someone reported, for a site admin: who it's from, how many reported it, when first. */
    public record ReportedUpload(String key, String url, String name, CosmeticKind kind, String ownerId, String owner, int reports,
                                 Instant firstReported, boolean inUse) {}

    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcClient jdbc;
    private final UploadStore store;
    private final PublicIds ids;

    /**
     * Pictures decoded at once (YGO-289): each can take tens of MB while it's decoded, so a burst of uploads queues here
     * instead of running the server out of memory.
     */
    private static final Semaphore DECODING = new Semaphore(3);
    private final TransactionTemplate tx;

    public Cosmetics(JdbcClient jdbc, UploadStore store, PublicIds ids, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.store = store;
        this.ids = ids;
        this.tx = new TransactionTemplate(txManager);
    }

    public static String fileUrl(String key) {
        return "/api/cosmetic-files/" + key;
    }

    // ---- your own -----------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Mine mine(long userId) {
        String[] chosen = jdbc.sql("select sleeve, mat, sleeve_colour, mat_colour from app_user where id = :u").param("u", userId)
                .query((rs, n) -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}).single();
        return new Mine(view(chosen[0]), view(chosen[1]), uploads(userId, CosmeticKind.SLEEVE), uploads(userId, CosmeticKind.MAT),
                CosmeticKind.UPLOADS_EACH, DESIGNS, chosen[2], chosen[3]);
    }

    private List<UploadView> uploads(long userId, CosmeticKind kind) {
        return jdbc.sql("select file_key, name, created_at from cosmetic_upload where user_id = :u and kind = :k order by created_at desc, id desc")
                .param("u", userId).param("k", kind.name())
                .query((rs, n) -> new UploadView(rs.getString(1), fileUrl(rs.getString(1)), rs.getString(2), rs.getTimestamp(3).toInstant())).list();
    }

    /**
     * Stores a new upload, cut to the kind's shape ({@link CosmeticImages}). It isn't shown until it's chosen.
     *
     * @param name what to call it (optional, see {@link #name(String)})
     * @throws ResponseStatusException 400 if it isn't a usable picture or the name is too long, 409 when all of this
     *     kind's slots are taken, 503 when too many pictures are being made at once
     */
    public UploadView upload(long userId, CosmeticKind kind, byte[] file, String name) {
        String named = name(name);
        // YGO-289: the slots are checked before the picture is decoded (and again, locked, before it's stored), and
        // decoding happens outside the transaction, so it holds no database connection.
        requireFreeSlot(userId, kind);
        byte[] webp = decodeOne(file, kind);
        return tx.execute(status -> {
            // The player's row, locked: two uploads at once can't both take the last slot.
            jdbc.sql("select id from app_user where id = :u for update").param("u", userId).query(Long.class).single();
            requireFreeSlot(userId, kind);
            return store(userId, kind, webp, named);
        });
    }

    private void requireFreeSlot(long userId, CosmeticKind kind) {
        int have = jdbc.sql("select count(*) from cosmetic_upload where user_id = :u and kind = :k")
                .param("u", userId).param("k", kind.name()).query(Integer.class).single();
        if (have >= CosmeticKind.UPLOADS_EACH) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You have " + CosmeticKind.UPLOADS_EACH + " "
                    + (kind == CosmeticKind.SLEEVE ? "sleeves" : "mats") + " already: delete one to upload another.");
        }
    }

    private static byte[] decodeOne(byte[] file, CosmeticKind kind) {
        boolean turn;
        try {
            turn = DECODING.tryAcquire(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            turn = false;
        }
        if (!turn) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Lots of pictures are being uploaded right now: try again in a minute.");
        try {
            return CosmeticImages.toWebp(file, kind);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } finally {
            DECODING.release();
        }
    }

    private UploadView store(long userId, CosmeticKind kind, byte[] webp, String named) {
        String key = newKey();
        store.put(key, webp);
        try {
            Instant at = jdbc.sql("insert into cosmetic_upload (user_id, kind, file_key, name) values (:u, :k, :f, :n) returning created_at")
                    .param("u", userId).param("k", kind.name()).param("f", key).param("n", named)
                    .query((rs, n) -> rs.getTimestamp(1).toInstant()).single();
            afterRollback(() -> store.delete(key));
            return new UploadView(key, fileUrl(key), named, at);
        } catch (RuntimeException e) {
            store.delete(key);
            throw e;
        }
    }

    /** Renames one of your uploads; a blank name takes its name away. */
    @Transactional
    public UploadView rename(long userId, String key, String name) {
        String named = name(name);
        return jdbc.sql("update cosmetic_upload set name = :n where user_id = :u and file_key = :f returning file_key, name, created_at")
                .param("n", named).param("u", userId).param("f", key)
                .query((rs, n) -> new UploadView(rs.getString(1), fileUrl(rs.getString(1)), rs.getString(2), rs.getTimestamp(3).toInstant()))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such upload"));
    }

    /** Deletes one of your uploads: if you were showing it, you're back on the standard look. Open reports on it close. */
    @Transactional
    public void deleteUpload(long userId, String key) {
        int gone = jdbc.sql("delete from cosmetic_upload where user_id = :u and file_key = :f").param("u", userId).param("f", key).update();
        if (gone == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such upload");
        forget(key, userId, "REMOVED");
    }

    /**
     * Sets what you show for a kind, and its colour ({@code colour}: the sleeve's border or the mat's outlines and text;
     * missing is the site's own).
     *
     * @throws ResponseStatusException 400 for an upload that isn't yours (or of another kind), a passcode that's no
     *     card's artwork, a design that doesn't exist, or a colour that isn't {@code #rrggbb}
     */
    @Transactional
    public LookView choose(long userId, CosmeticKind kind, LookRequest body) {
        String stored = stored(userId, kind, body);
        String colour = colour(body == null ? null : body.colour());
        jdbc.sql("update app_user set " + kind.column() + " = :v, " + kind.column() + "_colour = :c where id = :u")
                .param("v", stored).param("c", colour).param("u", userId).update();
        return view(stored);
    }

    private String stored(long userId, CosmeticKind kind, LookRequest body) {
        String k = body == null ? null : body.kind();
        if (k == null || k.equals("standard")) return null;
        return switch (k) {
            case "upload" -> {
                boolean mine = body.key() != null && jdbc.sql("select exists (select 1 from cosmetic_upload where user_id = :u and kind = :k and file_key = :f)")
                        .param("u", userId).param("k", kind.name()).param("f", body.key()).query(Boolean.class).single();
                if (!mine) throw bad("That upload isn't one of your " + (kind == CosmeticKind.SLEEVE ? "sleeves" : "mats"));
                yield "upload:" + body.key();
            }
            case "card" -> {
                boolean art = body.passcode() != null && jdbc.sql("select exists (select 1 from card where cast(:p as bigint) = any(passcodes))")
                        .param("p", body.passcode()).query(Boolean.class).single();
                if (!art) throw bad("No card has that artwork");
                if (body.frame() == null) yield "card:" + body.passcode();
                if (!body.frame().valid()) throw bad("That framing doesn't fit the artwork");
                yield "card:" + body.passcode() + "@" + body.frame().stored();
            }
            case "design" -> {
                if (!DESIGNS.contains(body.design())) throw bad("No such design");
                yield "design:" + body.design();
            }
            default -> throw bad("A look is standard, upload, card or design");
        };
    }

    // ---- in a duel ----------------------------------------------------------------------------------

    /**
     * The sleeve and mat of each seat played by a person, by seat (0 or 1); a seat the bot plays isn't there (the
     * standard look). Anyone signed in with the duel's id may ask: it's what everyone watching sees.
     */
    @Transactional(readOnly = true)
    public Map<Integer, SeatLooks> duelLooks(UUID duel) {
        Map<Integer, SeatLooks> out = new HashMap<>();
        jdbc.sql("""
                        select d.player, u.sleeve, u.mat, u.sleeve_colour, u.mat_colour
                        from player_duel d join app_user u on u.id = d.user_id where d.duel_id = :d""")
                .param("d", duel)
                .query((rs, n) -> out.put(rs.getInt(1), new SeatLooks(view(rs.getString(2)), view(rs.getString(3)),
                        rs.getString(4), rs.getString(5)))).list();
        return out;
    }

    /**
     * An upload's file, for {@code /api/cosmetic-files/<key>}; empty once it's deleted or removed. Its row is checked as
     * well as the store (YGO-289): the file is deleted from the store after the row, and if that delete failed, the
     * file would otherwise still be served, and couldn't be removed again.
     */
    public Optional<byte[]> file(String key) {
        if (key == null || !UploadStore.KEY.matcher(key).matches()) return Optional.empty();
        boolean listed = jdbc.sql("select exists (select 1 from cosmetic_upload where file_key = :k)").param("k", key)
                .query(Boolean.class).single();
        return listed ? store.get(key) : Optional.empty();
    }

    // ---- reports ------------------------------------------------------------------------------------

    /** Reports an upload you saw. Reporting it again changes nothing; your own can't be reported. */
    @Transactional
    public void report(long reporterId, String key) {
        record Upload(long id, long owner) {}
        Upload u = jdbc.sql("select id, user_id from cosmetic_upload where file_key = :f").param("f", key)
                .query((rs, n) -> new Upload(rs.getLong(1), rs.getLong(2))).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such upload"));
        if (u.owner() == reporterId) throw bad("That's your own upload");
        jdbc.sql("""
                        insert into cosmetic_report (upload_id, file_key, owner_id, reporter_id) values (:i, :f, :o, :r)
                        on conflict (file_key, reporter_id) do nothing""")
                .param("i", u.id()).param("f", key).param("o", u.owner()).param("r", reporterId).update();
    }

    /** The uploads with open reports, most reported first. */
    @Transactional(readOnly = true)
    public List<ReportedUpload> openReports() {
        return jdbc.sql("""
                        select r.file_key, c.name, c.kind, r.owner_id, o.display_name, count(*), min(r.created_at),
                               exists (select 1 from app_user x where x.sleeve = 'upload:' || r.file_key or x.mat = 'upload:' || r.file_key)
                        from cosmetic_report r join cosmetic_upload c on c.file_key = r.file_key join app_user o on o.id = r.owner_id
                        where r.resolved_at is null
                        group by r.file_key, c.name, c.kind, r.owner_id, o.display_name
                        order by count(*) desc, min(r.created_at)""")
                .query((rs, n) -> new ReportedUpload(rs.getString(1), fileUrl(rs.getString(1)), rs.getString(2),
                        CosmeticKind.valueOf(rs.getString(3)), ids.encode(PublicIdType.USER, rs.getLong(4)), rs.getString(5), rs.getInt(6),
                        rs.getTimestamp(7).toInstant(), rs.getBoolean(8)))
                .list();
    }

    /** A site admin takes an upload down: the file and the upload go, its owner is back on the standard look. */
    @Transactional
    public void remove(String key, long adminId) {
        int gone = jdbc.sql("delete from cosmetic_upload where file_key = :f").param("f", key).update();
        if (gone == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such upload");
        forget(key, adminId, "REMOVED");
    }

    /** A site admin finds nothing wrong: the open reports close and the upload stays. */
    @Transactional
    public void dismiss(String key, long adminId) {
        close(key, adminId, "DISMISSED");
    }

    // ---- helpers ------------------------------------------------------------------------------------

    /** After an upload's row is deleted: nobody shows it any more, its reports close, and its file goes once committed. */
    private void forget(String key, long by, String resolution) {
        jdbc.sql("update app_user set sleeve = null where sleeve = :v").param("v", "upload:" + key).update();
        jdbc.sql("update app_user set mat = null where mat = :v").param("v", "upload:" + key).update();
        close(key, by, resolution);
        afterCommit(() -> store.delete(key));
    }

    private void close(String key, long by, String resolution) {
        jdbc.sql("update cosmetic_report set resolved_at = now(), resolved_by = :b, resolution = :r where file_key = :f and resolved_at is null")
                .param("b", by).param("r", resolution).param("f", key).update();
    }

    static LookView view(String stored) {
        if (stored == null) return null;
        int colon = stored.indexOf(':');
        if (colon < 0) return null;
        String kind = stored.substring(0, colon), value = stored.substring(colon + 1);
        return switch (kind) {
            case "upload" -> new LookView("upload", value, fileUrl(value), null, null, null);
            // card:<passcode>, or card:<passcode>@<x>,<y>,<w> once framed (a framing that doesn't read is the middle).
            case "card" -> {
                int at = value.indexOf('@');
                long passcode = Long.parseLong(at < 0 ? value : value.substring(0, at));
                yield new LookView("card", null, null, passcode, null, at < 0 ? null : Frame.parse(value.substring(at + 1)));
            }
            // A design that's gone shows as the standard look.
            case "design" -> DESIGNS.contains(value) ? new LookView("design", null, null, null, value, null) : null;
            default -> null;
        };
    }

    private static String newKey() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static void afterCommit(Runnable r) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) { r.run(); return; }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { r.run(); }
        });
    }

    private static void afterRollback(Runnable r) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) { if (status == STATUS_ROLLED_BACK) r.run(); }
        });
    }
}
