package com.ygoleague.user;

import com.ygoleague.auth.CurrentUser;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Your username and name (YGO-83). The username ({@code app_user.display_name}) is what everyone sees, unique ignoring
 * case; a player who signed up picks it before anything else. First and last name are optional and shown only to
 * friends (on the profile page, YGO-84).
 */
@Service
public class Profiles {

    public static final int MAX_NAME = 40;

    /** {@code usernameChosen} false: the app asks for a username first. */
    public record MyProfile(String username, String firstName, String lastName, boolean usernameChosen) {}

    /** Null fields are left as they are; "" clears a first or last name. */
    public record Update(String username, String firstName, String lastName) {}

    /** A username check as you type: {@code problem} null when it can be yours. */
    public record Check(String username, String problem) {}

    private final JdbcClient jdbc;

    public Profiles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public MyProfile mine(CurrentUser user) {
        return find(user).orElseThrow();
    }

    /** Your profile, if your account exists (a session can outlive it). */
    @Transactional(readOnly = true)
    public java.util.Optional<MyProfile> find(CurrentUser user) {
        return jdbc.sql("select display_name, first_name, last_name, username_chosen from app_user where id = :u")
                .param("u", user.userId())
                .query((rs, n) -> new MyProfile(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBoolean(4))).optional();
    }

    @Transactional(readOnly = true)
    public Check check(String name, CurrentUser user) {
        String n = Usernames.normalize(name);
        return new Check(n, problem(n, user.userId()));
    }

    /** Changes what's given; choosing a username (even the suggested one) counts as having chosen. */
    @Transactional
    public MyProfile update(Update req, CurrentUser user) {
        if (req == null) throw bad("Nothing to change");
        if (req.username() != null) {
            String n = Usernames.normalize(req.username());
            String problem = problem(n, user.userId());
            if (problem != null) throw new ResponseStatusException(problem.contains("taken") ? HttpStatus.CONFLICT : HttpStatus.BAD_REQUEST, problem);
            try {
                jdbc.sql("update app_user set display_name = :n, username_chosen = true where id = :u").param("n", n).param("u", user.userId()).update();
            } catch (DuplicateKeyException e) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "That username is taken");   // taken a moment ago
            }
        }
        if (req.firstName() != null) {
            jdbc.sql("update app_user set first_name = :n where id = :u").param("n", name(req.firstName(), "first")).param("u", user.userId()).update();
        }
        if (req.lastName() != null) {
            jdbc.sql("update app_user set last_name = :n where id = :u").param("n", name(req.lastName(), "last")).param("u", user.userId()).update();
        }
        return mine(user);
    }

    /**
     * Why someone can't have this username: its format, or it's someone else's. Your own name (any case) is fine, and
     * keeping the one you have is too, even where a later rule (YGO-295) wouldn't allow it now.
     */
    private String problem(String name, long userId) {
        boolean same = jdbc.sql("select display_name = :n from app_user where id = :u").param("n", name).param("u", userId)
                .query(Boolean.class).optional().orElse(false);
        if (same) return null;
        String p = Usernames.problem(name);
        if (p != null) return p;
        boolean taken = jdbc.sql("select exists (select 1 from app_user where lower(display_name) = lower(:n) and id <> :u)")
                .param("n", name).param("u", userId).query(Boolean.class).single();
        return taken ? "That username is taken" : null;
    }

    /**
     * A first or last name: NFKC, trimmed, at most {@value #MAX_NAME} characters; blank clears it. YGO-295: no control or
     * invisible characters (zero-width, or ones that flip the text's direction around it).
     */
    private static String name(String raw, String which) {
        String s = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC).strip();
        if (s.length() > MAX_NAME) throw bad("Keep your " + which + " name to " + MAX_NAME + " characters");
        if (s.codePoints().anyMatch(c -> Character.getType(c) == Character.CONTROL || Character.getType(c) == Character.FORMAT))
            throw bad("Your " + which + " name has an invisible or control character in it");
        return s.isEmpty() ? null : s;
    }

    /** A free username starting from {@code base}: itself, else "base 2", "base 3", ... (for accounts made at sign-in). */
    @Transactional(readOnly = true)
    public String freeName(String base) {
        String name = base;
        for (int n = 2; jdbc.sql("select exists (select 1 from app_user where lower(display_name) = lower(:n))").param("n", name)
                .query(Boolean.class).single(); n++) {
            name = base + " " + n;
        }
        return name;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
