package fr.terresliees.diplomacy;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.economy.VillageTrade;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** GameTests of phase 3, step 6 (relations and reputation). They assume the default config values. */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class RelationGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation OAK_LOG = BuiltInRegistries.ITEM.getKey(Items.OAK_LOG);

    private RelationGameTests() {
    }

    @GameTest(template = EMPTY)
    public static void statesFollowThresholds(GameTestHelper helper) {
        // Default: ally >= 50, tense <= -20, embargo <= -50, conflict <= -80.
        check(helper, RelationState.ALLY, RelationRules.state(100), "100");
        check(helper, RelationState.ALLY, RelationRules.state(50), "50");
        check(helper, RelationState.NEUTRAL, RelationRules.state(49), "49");
        check(helper, RelationState.NEUTRAL, RelationRules.state(-19), "-19");
        check(helper, RelationState.TENSE, RelationRules.state(-20), "-20");
        check(helper, RelationState.TENSE, RelationRules.state(-49), "-49");
        check(helper, RelationState.EMBARGO, RelationRules.state(-50), "-50");
        check(helper, RelationState.EMBARGO, RelationRules.state(-79), "-79");
        check(helper, RelationState.CONFLICT, RelationRules.state(-80), "-80");
        check(helper, RelationState.CONFLICT, RelationRules.state(-100), "-100");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void bothSidesStayEqual(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy a = data.createTestVillage(Level.OVERWORLD, "A");
        VillageEconomy b = data.createTestVillage(Level.OVERWORLD, "B");
        check(helper, false, a.knows(b.getId()), "strangers at first");

        RelationRules.meet(a, b);
        check(helper, true, a.knows(b.getId()) && b.knows(a.getId()), "they know each other");
        check(helper, 0, a.getRelation(b.getId()), "neutral at first");

        RelationRules.change(a, b, 30);
        RelationRules.meet(b, a);
        check(helper, 30, b.getRelation(a.getId()), "meeting again changes nothing");
        RelationRules.change(b, a, 200);
        check(helper, 100, a.getRelation(b.getId()), "kept at 100");
        RelationRules.set(a, b, -250);
        check(helper, -100, b.getRelation(a.getId()), "kept at -100");

        RelationRules.set(a, b, 3);
        RelationRules.decay(a);
        RelationRules.decay(b);
        check(helper, 2, a.getRelation(b.getId()), "decay towards 0 from above");
        check(helper, 2, b.getRelation(a.getId()), "both sides decay the same");
        RelationRules.set(a, b, -1);
        RelationRules.decay(a);
        RelationRules.decay(b);
        RelationRules.decay(a);
        RelationRules.decay(b);
        check(helper, 0, a.getRelation(b.getId()), "decay stops at 0");

        RelationRules.forget(a, b);
        check(helper, false, a.knows(b.getId()) || b.knows(a.getId()), "forgotten on both sides");

        RelationRules.meet(a, b);
        data.remove(b.getId());
        check(helper, false, a.knows(b.getId()), "a removed village is forgotten");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void embargoStopsTrade(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy seller = data.createTestVillage(Level.OVERWORLD, "Vendeur");
        VillageEconomy buyer = data.createTestVillage(Level.OVERWORLD, "Acheteur");
        seller.addStock(OAK_LOG, 100);
        long sellerTreasury = seller.getTreasury();

        check(helper, VillageTrade.Result.SUCCESS, VillageTrade.trade(seller, buyer, OAK_LOG, 10, 2), "strangers can trade");
        check(helper, false, seller.knows(buyer.getId()), "a trade does not make them meet");

        RelationRules.set(seller, buyer, -60);
        check(helper, VillageTrade.Result.EMBARGO, VillageTrade.trade(seller, buyer, OAK_LOG, 10, 2), "embargo");
        RelationRules.set(seller, buyer, -90);
        check(helper, VillageTrade.Result.EMBARGO, VillageTrade.trade(buyer, seller, OAK_LOG, 1, 2), "conflict, both ways");
        check(helper, 90L, seller.getStock(OAK_LOG), "no goods moved");
        check(helper, sellerTreasury + 20, seller.getTreasury(), "no money moved");

        RelationRules.set(seller, buyer, -30);
        check(helper, VillageTrade.Result.SUCCESS, VillageTrade.trade(seller, buyer, OAK_LOG, 10, 2), "tense: still trading");
        check(helper, -29, buyer.getRelation(seller.getId()), "a trade raises the gauge by 1");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void newVillagesKnowTheirNearestNeighbors(GameTestHelper helper) {
        // Default: the 3 nearest within 3000 blocks.
        VillageId near = new VillageId(Level.OVERWORLD, 1);
        VillageId middle = new VillageId(Level.OVERWORLD, 2);
        VillageId far = new VillageId(Level.OVERWORLD, 3);
        VillageId farther = new VillageId(Level.OVERWORLD, 4);
        VillageId outOfRange = new VillageId(Level.OVERWORLD, 5);
        List<RelationRules.Candidate> candidates = List.of(
                new RelationRules.Candidate(outOfRange, 3001L * 3001),
                new RelationRules.Candidate(far, 1500L * 1500),
                new RelationRules.Candidate(near, 100L * 100),
                new RelationRules.Candidate(farther, 2999L * 2999),
                new RelationRules.Candidate(middle, 500L * 500));
        check(helper, List.of(near, middle, far), RelationRules.nearestNeighbors(candidates), "three nearest");
        check(helper, List.of(), RelationRules.nearestNeighbors(List.of(new RelationRules.Candidate(outOfRange, 3001L * 3001))),
                "nobody in range");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void reputationGrowsWithTrades(GameTestHelper helper) {
        VillageEconomy village = new EconomyData().createTestVillage(Level.OVERWORLD, "Valbrume");
        UUID player = UUID.randomUUID();
        long perPoint = (long) Config.EMERALD_VALUE.getAsInt() * 8;
        check(helper, 0, ReputationRules.pointsForTrade(perPoint - 1), "less than 8 emeralds");
        check(helper, 3, ReputationRules.pointsForTrade(perPoint * 3 + perPoint - 1), "almost 32 emeralds");

        ReputationRules.onPlayerTrade(village, player, perPoint * 2);
        check(helper, 2, village.getPlayerReputation(player), "after a trade");
        ReputationRules.onPlayerTrade(village, player, perPoint * 500);
        check(helper, 100, village.getPlayerReputation(player), "kept at 100");
        ReputationRules.set(village, player, -150);
        check(helper, -100, village.getPlayerReputation(player), "kept at -100");
        check(helper, 0, village.getPlayerReputation(UUID.randomUUID()), "unknown player");
        helper.succeed();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
