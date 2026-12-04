package com.ygoleague.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class UsernamesTest {

    @Test
    void whatAUsernameMayBe() {
        assertNull(Usernames.problem("Theo Novak"));
        assertNull(Usernames.problem("  theo_n.2 "), "trimmed");
        assertNull(Usernames.problem("José"), "letters beyond ASCII");
        assertNotNull(Usernames.problem("ab"), "too short");
        assertNotNull(Usernames.problem("a".repeat(25)), "too long");
        assertNotNull(Usernames.problem("Theo!"));
        assertNotNull(Usernames.problem("Theo  Novak"), "double space");
        assertNotNull(Usernames.problem("_theo"), "starts with a letter or number");
        assertNotNull(Usernames.problem(null));
    }

    @Test
    void suggestionsFromSignInNames() {
        assertEquals("Theo Novak", Usernames.suggest("Theo Novak"));
        assertEquals("Sean OBrien", Usernames.suggest("Seán O'Brien").replace("á", "a"));
        assertEquals("Player", Usernames.suggest("!!"));
        assertEquals(21, Usernames.suggest("A very long Google display name indeed").length(), "room for a number");
        assertNull(Usernames.problem(Usernames.suggest("  --Odd   name!! ")));
    }
}
