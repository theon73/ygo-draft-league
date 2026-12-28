package com.ygoleague.duel.bot;

import com.ygoleague.duel.engine.Board;
import com.ygoleague.duel.engine.Board.Card;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.ygoleague.duel.bot.CardRulesTest.*;
import static com.ygoleague.duel.engine.Board.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Which monsters are hand traps (YGO-273), read from their scripts or, without one, their tags. */
class HandTrapsTest {

    @Test
    void aQuickEffectFromTheHandThatSendsItselfIsAHandTrap() {
        // Maxx "C"'s shape: its tags don't describe the quick effect, the script does.
        assertThat(HandTraps.readScript("""
                function s.initial_effect(c)
                	local e1=Effect.CreateEffect(c)
                	e1:SetType(EFFECT_TYPE_QUICK_O)
                	e1:SetCode(EVENT_FREE_CHAIN)
                	e1:SetRange(LOCATION_HAND)
                	e1:SetCost(Cost.SelfToGrave)
                	e1:SetOperation(s.operation)
                	c:RegisterEffect(e1)
                end
                """)).isTrue();
    }

    @Test
    void aCostOfItsOwnThatSendsTheCardCounts() {
        // Droll & Lock Bird's s.cost sends the card itself.
        assertThat(HandTraps.readScript("""
                function s.initial_effect(c)
                	local e1=Effect.CreateEffect(c)
                	e1:SetType(EFFECT_TYPE_FIELD+EFFECT_TYPE_QUICK_O)
                	e1:SetCode(EVENT_CUSTOM+id)
                	e1:SetRange(LOCATION_HAND)
                	e1:SetCost(s.cost)
                	c:RegisterEffect(e1)
                end
                function s.cost(e,tp,eg,ep,ev,re,r,rp,chk)
                	local c=e:GetHandler()
                	if chk==0 then return c:IsLocation(LOCATION_HAND) and c:IsAbleToGraveAsCost() end
                	Duel.SendtoGrave(c,REASON_COST)
                end
                """)).isTrue();
    }

    @Test
    void aMonsterThatSearchesWhenSummonedIsPlayedOnTheField() {
        // Aleister the Invoker: a hand effect, but its search on summon is what it's for.
        assertThat(HandTraps.readScript("""
                function s.initial_effect(c)
                	local e1=Effect.CreateEffect(c)
                	e1:SetType(EFFECT_TYPE_QUICK_O)
                	e1:SetRange(LOCATION_HAND)
                	e1:SetCost(Cost.SelfToGrave)
                	c:RegisterEffect(e1)
                	local e2=Effect.CreateEffect(c)
                	e2:SetType(EFFECT_TYPE_SINGLE+EFFECT_TYPE_TRIGGER_O)
                	e2:SetCode(EVENT_SUMMON_SUCCESS)
                	c:RegisterEffect(e2)
                end
                """)).isFalse();
    }

    @Test
    void revealingItOrSummoningItselfIsNot() {
        // Golden Ladybug reveals itself; Battle Fader Special Summons itself, at no cost.
        assertThat(HandTraps.readScript("""
                function s.initial_effect(c)
                	local e1=Effect.CreateEffect(c)
                	e1:SetType(EFFECT_TYPE_FIELD+EFFECT_TYPE_TRIGGER_O)
                	e1:SetRange(LOCATION_HAND)
                	e1:SetCost(s.reccost)
                	c:RegisterEffect(e1)
                	local e2=Effect.CreateEffect(c)
                	e2:SetType(EFFECT_TYPE_FIELD+EFFECT_TYPE_TRIGGER_O)
                	e2:SetRange(LOCATION_HAND)
                	e2:SetTarget(s.sptg)
                	c:RegisterEffect(e2)
                end
                function s.reccost(e,tp,eg,ep,ev,re,r,rp,chk)
                	if chk==0 then return not e:GetHandler():IsPublic() end
                end
                """)).isFalse();
    }

    @Test
    void withoutTheScriptTheTagsSayIt() {
        HandTraps traps = new HandTraps(CARDS, CardTags.shipped());
        assertThat(traps.is(HandTraps.EFFECT_VEILER)).isTrue();
        assertThat(traps.negatesMonster(HandTraps.EFFECT_VEILER)).isTrue();
        assertThat(traps.is(VANILLA)).isFalse();
    }

    @Test
    void aHandTrapIsDiscardedLast() {
        CardRules rules = new CardRules(new Values(CardTags.shipped()), CARDS);
        Card veiler = inHand(HandTraps.EFFECT_VEILER, 0, TYPE_MONSTER), vanilla = inHand(VANILLA, 1, TYPE_MONSTER);
        Board board = board(ME, MAIN1, List.of(), List.of(), List.of(veiler, vanilla), List.of());
        assertThat(rules.discardTier(veiler, board)).isLessThan(rules.discardTier(vanilla, board));
    }
}
