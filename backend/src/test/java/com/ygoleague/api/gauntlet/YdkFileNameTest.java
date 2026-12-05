package com.ygoleague.api.gauntlet;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class YdkFileNameTest {

    @Test
    void theDeckNameIsTheFileName() {
        assertEquals("Frog Stall v2.ydk", GauntletController.ydkFileName("Frog Stall v2"));
        assertEquals("Théo's Deck – 遊戯王.ydk", GauntletController.ydkFileName("Théo's Deck – 遊戯王"), "any script");
    }

    @Test
    void aDisplayNameInTheDefaultLosesWhatFilesCantHave() {
        assertEquals("AC - Gauntlet x7Kq2mPa.ydk", GauntletController.ydkFileName("A/C - Gauntlet x7Kq2mPa"));
        assertEquals("deck.ydk", GauntletController.ydkFileName("..//"));
    }

    @Test
    void asciiNamesAreSentPlainly() {
        assertEquals("attachment; filename=\"Alice - Gauntlet x7Kq2mPa.ydk\"", GauntletController.contentDisposition("Alice - Gauntlet x7Kq2mPa.ydk"));
        assertEquals(true, GauntletController.contentDisposition("Théo.ydk").contains("filename*=UTF-8''Th%C3%A9o.ydk"));
    }
}
