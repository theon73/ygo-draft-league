package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Other;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.Win;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Layouts checked by hand here; every prompt type is checked against the real engine by the engine tests and the
 * spike's digest (byte-identical duels before and after the parser).
 */
class MessageParserTest {

    @Test
    void parsesASelectCardPrompt() {
        ByteBuffer b = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 1).put((byte) 1).putInt(1).putInt(2).putInt(1);           // player, cancelable, min, max, count
        b.putInt(89631139).put((byte) 0).put((byte) 0x02).putInt(3).putInt(0xa); // code, controller, hand, 3, face-down
        b.flip();
        assertThat(MessageParser.parse(Message.MSG_SELECT_CARD, b))
                .isEqualTo(new SelectCard(1, true, 1, 2, java.util.List.of(new CardRef(89631139, 0, 0x02, 3, 0xa))));
    }

    @Test
    void parsesConfirmedCards() {
        // YGO-182: the core's MSG_CONFIRM_CARDS: the player shown, then each card's code, controller, location, sequence.
        ByteBuffer b = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 0).putInt(1).putInt(44095762).put((byte) 1).put((byte) 0x08).putInt(3);
        b.flip();
        assertThat(MessageParser.parse(Message.MSG_CONFIRM_CARDS, b))
                .isEqualTo(new Message.Confirm(0, List.of(new CardRef(44095762, 1, 0x08, 3, 0))));
    }

    @Test
    void parsesADirectAttack() {
        ByteBuffer b = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 1).put((byte) 0x04).putInt(2).putInt(1);   // attacker: player 1, Monster Zone 2, face-up attack
        b.put((byte) 0).put((byte) 0).putInt(0).putInt(0);      // no target
        b.flip();
        assertThat(MessageParser.parse(Message.MSG_ATTACK, b))
                .isEqualTo(new Message.Attack(new CardRef(0, 1, 0x04, 2, 1), null));
    }

    @Test
    void parsesAWin() {
        assertThat(MessageParser.parse(Message.MSG_WIN, ByteBuffer.wrap(new byte[]{1, 1}))).isEqualTo(new Win(1, 1));
    }

    @Test
    void parsesADeclarationHint() {
        // YGO-121: Homunculus's Attribute (HINT_ATTRIB, DARK) and a declared card (HINT_CODE), as the core tells them.
        ByteBuffer b = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) Message.HINT_ATTRIB).put((byte) 1).putLong(0x20);
        b.flip();
        assertThat(MessageParser.parse(Message.MSG_HINT, b)).isEqualTo(new Message.Hint(Message.HINT_ATTRIB, 1, 0x20, 0));
        ByteBuffer c = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN);
        c.put((byte) Message.HINT_CODE).put((byte) 0).putLong(83764718);
        c.flip();
        assertThat(MessageParser.parse(Message.MSG_HINT, c)).isEqualTo(new Message.Hint(Message.HINT_CODE, 0, 83764718, 83764718));
    }

    @Test
    void parsesWhatAPickIsFor() {
        ByteBuffer b = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) Message.HINT_SELECTMSG).put((byte) 0).putLong(501);   // HINTMSG_DISCARD: Damage Condenser's cost
        b.flip();
        assertThat(MessageParser.parse(Message.MSG_HINT, b)).isEqualTo(new Message.SelectHint(0, 501));
    }

    @Test
    void keepsOtherHintsRaw() {
        ByteBuffer b = ByteBuffer.allocate(10).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 2).put((byte) 0).putLong(500);   // HINT_MESSAGE: a script's message to one player
        b.flip();
        assertThat(MessageParser.parse(Message.MSG_HINT, b)).isInstanceOf(Other.class);
    }

    @Test
    void keepsAnyOtherMessageRaw() {
        Message m = MessageParser.parse(56, ByteBuffer.wrap(new byte[]{1, 0, 0, 0}));   // MSG_FIELD_DISABLED
        assertThat(m).isInstanceOf(Other.class);
        assertThat(((Other) m).body()).containsExactly(1, 0, 0, 0);
        assertThat(m.type()).isEqualTo(56);
    }

    @Test
    void parsesCoinsDiceAndAShuffle() {
        assertThat(MessageParser.parse(Message.MSG_TOSS_COIN, ByteBuffer.wrap(new byte[]{1, 3, 1, 0, 1})))
                .isEqualTo(new Message.Toss(Message.MSG_TOSS_COIN, 1, java.util.List.of(1, 0, 1)));
        assertThat(MessageParser.parse(Message.MSG_TOSS_DICE, ByteBuffer.wrap(new byte[]{0, 1, 6})))
                .isEqualTo(new Message.Toss(Message.MSG_TOSS_DICE, 0, java.util.List.of(6)));
        assertThat(MessageParser.parse(Message.MSG_SHUFFLE_DECK, ByteBuffer.wrap(new byte[]{1}))).isEqualTo(new Message.ShuffleDeck(1));
    }

    @Test
    void parsesAMonsterDestroyedByBattle() {
        ByteBuffer b = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(89631139);
        b.put((byte) 1).put((byte) 0x04).putInt(2).putInt(0x1);    // from: player 1, Monster Zone 2, face-up attack
        b.put((byte) 1).put((byte) 0x10).putInt(0).putInt(0x5);    // to: player 1, Graveyard 0, face-up
        b.putInt(0x21);                                            // REASON_DESTROY | REASON_BATTLE
        b.flip();
        assertThat(MessageParser.parse(Message.MSG_MOVE, b)).isEqualTo(new Message.Move(
                new CardRef(89631139, 1, 0x04, 2, 0x1), new CardRef(89631139, 1, 0x10, 0, 0x5), 0x21));
    }

    @Test
    void parsesAFlip() {
        ByteBuffer b = ByteBuffer.wrap(new byte[]{(byte) 0xa3, (byte) 0xa9, 0x57, 0x05, 0, 0x04, 3, 0x8, 0x4});
        assertThat(MessageParser.parse(Message.MSG_POS_CHANGE, b))
                .isEqualTo(new Message.PosChange(new CardRef(89631139, 0, 0x04, 3, 0x4), 0x8));
    }

    @Test
    void parsesADraw() {
        ByteBuffer b = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 0).putInt(2).putInt(89631139).putInt(0xa).putInt(46986414).putInt(0x5);
        b.flip();
        assertThat(MessageParser.parse(Message.MSG_DRAW, b)).isEqualTo(new Message.Draw(0, java.util.List.of(
                new CardRef(89631139, 0, 0x02, 0, 0xa), new CardRef(46986414, 0, 0x02, 0, 0x5))));
    }

    @Test
    void parsesLifePointsAndChainLinks() {
        ByteBuffer damage = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).put((byte) 1).putInt(1800).flip();
        Message m = MessageParser.parse(Message.MSG_DAMAGE, damage);
        assertThat(m).isEqualTo(new Message.LifePoints(Message.MSG_DAMAGE, 1, 1800));
        assertThat(((Message.LifePoints) m).change()).isEqualTo(-1800);
        assertThat(MessageParser.parse(Message.MSG_CHAIN_NEGATED, ByteBuffer.wrap(new byte[]{2})))
                .isEqualTo(new Message.ChainLink(Message.MSG_CHAIN_NEGATED, 2));
        assertThat(MessageParser.parse(Message.MSG_CHAIN_END, ByteBuffer.wrap(new byte[0]))).isEqualTo(new Message.ChainEnd());
    }

    @Test
    void parsesASwapIntoTwoMoves() {
        // YGO-254: Creature Swap between zones of the same number; each card ends where the other was, keeping its position.
        ByteBuffer b = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(49905576).put((byte) 0).put((byte) 0x04).putInt(2).putInt(0x1);   // Meltiel: yours, Monster Zone 2, ATK
        b.putInt(73001017).put((byte) 1).put((byte) 0x04).putInt(2).putInt(0x4);   // Silpheed: theirs, Monster Zone 2, DEF
        b.flip();
        assertThat(MessageParser.parseAll(Message.MSG_SWAP, b)).containsExactly(
                new Message.Move(new CardRef(49905576, 0, 0x04, 2, 0x1), new CardRef(49905576, 1, 0x04, 2, 0x1), 0),
                new Message.Move(new CardRef(73001017, 1, 0x04, 2, 0x4), new CardRef(73001017, 0, 0x04, 2, 0x4), 0));
    }

    @Test
    void anyOtherMessageIsItselfAlone() {
        assertThat(MessageParser.parseAll(Message.MSG_CHAIN_END, ByteBuffer.wrap(new byte[0]))).containsExactly(new Message.ChainEnd());
    }
}
