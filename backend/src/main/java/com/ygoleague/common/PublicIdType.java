package com.ygoleague.common;

/**
 * Entity types that appear in URLs. The tag is encoded alongside the id, so the same numeric id
 * produces a different public id per type, and a league's public id can't be used as a season's.
 *
 * <p><b>Tags are permanent.</b> Never change or reuse one; only add new types with new tags.
 */
public enum PublicIdType {
    LEAGUE(1),
    SEASON(2),
    LEAGUE_MEMBER(3),
    TRADE_OFFER(4),
    MATCH(5),
    GAUNTLET(6),
    GAUNTLET_PLAYER(7),
    GAUNTLET_PRESET(8),
    GAUNTLET_MATCH(9),
    USER(10),
    NOTIFICATION(11),
    SITE_INVITE(12),
    DECK(13),
    DECK_FOLDER(14),
    DECK_VARIANT(15),
    BOT_DECK(16),
    BOT_DECK_FOLDER(17),
    /** YGO-222: a [Bot Decks] variant built for another ban list, offered as a bot deck of its own. */
    BOT_DECK_VARIANT(18);

    private final long tag;

    PublicIdType(long tag) {
        this.tag = tag;
    }

    long tag() {
        return tag;
    }
}
