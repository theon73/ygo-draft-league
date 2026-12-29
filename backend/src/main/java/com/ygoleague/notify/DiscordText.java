package com.ygoleague.notify;

/** Text for Discord messages. */
public final class DiscordText {

    private DiscordText() {}

    /**
     * Escapes Discord markdown in user-chosen text (names), so "*" or "_" shows as itself and a
     * name can't become a masked link ("[text](url)", which webhooks render). Names never start a
     * line in our messages, so line-start syntax (headers, lists, quotes) needs no escaping.
     * <p>
     * YGO-295: nor a mention or a link. {@code <} is escaped, so {@code <@&role>}, {@code <#channel>} and
     * {@code <:emoji:id>} show as typed, and a zero-width space after {@code :} in {@code ://} keeps a URL from becoming a
     * link (it reads the same).
     */
    public static String escape(String text) {
        if (text == null) return "";
        return text.replaceAll("([\\\\*_~`|\\[\\]<])", "\\\\$1").replace("://", ":\u200B//");
    }
}
