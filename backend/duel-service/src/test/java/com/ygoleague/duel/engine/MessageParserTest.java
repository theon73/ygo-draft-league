package com.ygoleague.duel.engine;

import com.ygoleague.duel.engine.Message.CardRef;
import com.ygoleague.duel.engine.Message.Other;
import com.ygoleague.duel.engine.Message.SelectCard;
import com.ygoleague.duel.engine.Message.Win;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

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
    void keepsAnyOtherMessageRaw() {
        Message m = MessageParser.parse(90, ByteBuffer.wrap(new byte[]{0, 2, 0, 0, 0}));   // MSG_DRAW
        assertThat(m).isInstanceOf(Other.class);
        assertThat(((Other) m).body()).containsExactly(0, 2, 0, 0, 0);
        assertThat(m.type()).isEqualTo(90);
    }
}
