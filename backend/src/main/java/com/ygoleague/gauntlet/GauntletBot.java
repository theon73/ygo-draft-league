package com.ygoleague.gauntlet;

import com.ygoleague.api.explore.CatalogController.CatalogCard;
import com.ygoleague.gauntlet.GauntletService.OfferView;
import com.ygoleague.gauntlet.GauntletService.PackageOption;

import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * How the Gauntlet bot drafts (YGO-212, Theo 2026-12-16: "tier, then synergy, but measured power within the bot decks
 * is an important variable"). No Spring, so it's unit-tested on its own.
 * <ul>
 *   <li><b>A card's worth</b> is its tier as offered (unlocks included), or the tier the card-power sim suggests when it
 *       flagged the card (strong evidence, tiers 1 to 3: {@link MeasuredPower}).</li>
 *   <li><b>Ties</b> go to the card with more synergy links to the bot's picks (the offer's chips), then the better
 *       measured improvement when drawn, then a coin flip seeded by the bot's seed and the pick.</li>
 *   <li><b>A bundle</b> is taken when its tier beats the best card's worth.</li>
 *   <li><b>An opening package</b>: the best average tier, ties by the coin.</li>
 * </ul>
 */
public final class GauntletBot {

    private GauntletBot() {}

    /** The bot's choice from an offer: a card ({@code cardId}), the bundle ({@code bundle}) or a package ({@code pkg}). */
    public record Choice(Long cardId, String bundle, String pkg) {
        static Choice card(long id) { return new Choice(id, null, null); }
        static Choice bundle(String name) { return new Choice(null, name, null); }
        static Choice pkg(String name) { return new Choice(null, null, name); }
    }

    /** The bot's pick from {@code offer}; {@code seed} is the bot player's. */
    public static Choice choose(OfferView offer, MeasuredPower power, long seed) {
        Random coin = new Random(seed * 31 + offer.pickNumber());
        if (offer.packages() != null && !offer.packages().isEmpty()) {
            List<PackageOption> shuffled = new java.util.ArrayList<>(offer.packages());
            java.util.Collections.shuffle(shuffled, coin);
            PackageOption best = shuffled.stream()
                    .max(Comparator.comparingDouble(p -> p.score() == null ? 0 : p.score())).orElseThrow();
            return Choice.pkg(best.name());
        }
        List<CatalogCard> cards = new java.util.ArrayList<>(offer.cards());
        java.util.Collections.shuffle(cards, coin);   // the coin: max keeps the first of equals
        Comparator<CatalogCard> byWorth = Comparator.<CatalogCard>comparingInt(c -> worth(c, offer, power))
                .thenComparingInt(c -> links(c, offer))
                .thenComparingDouble(c -> measured(c, power));
        CatalogCard best = cards.stream().reduce((a, b) -> byWorth.compare(b, a) > 0 ? b : a).orElse(null);
        if (offer.bundle() != null && (best == null || offer.bundle().tier() > worth(best, offer, power)))
            return Choice.bundle(offer.bundle().name());
        if (best == null) throw new IllegalStateException("an offer with nothing in it");
        return Choice.card(best.cardId());
    }

    /** The card's tier as offered, or the sim's suggested tier when it flagged the card (tiers 1 to 3 only). */
    static int worth(CatalogCard c, OfferView offer, MeasuredPower power) {
        Integer tier = offer.tiers() == null ? null : offer.tiers().get(c.cardId());
        int t = tier == null ? 0 : tier;
        MeasuredPower.Power p = power.of(c.passcode());
        if (p != null && p.flagged() && t >= 1 && t <= 3 && p.suggested() >= 1 && p.suggested() <= 3) return p.suggested();
        return t;
    }

    private static int links(CatalogCard c, OfferView offer) {
        if (offer.synergy() == null) return 0;
        List<SynergyIndex.Chip> chips = offer.synergy().get(c.cardId());
        return chips == null ? 0 : chips.size();
    }

    private static double measured(CatalogCard c, MeasuredPower power) {
        MeasuredPower.Power p = power.of(c.passcode());
        return p == null ? 0 : p.shrunk();
    }
}
