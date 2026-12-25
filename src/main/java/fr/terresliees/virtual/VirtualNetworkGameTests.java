package fr.terresliees.virtual;

import java.util.Map;
import java.util.Objects;

import fr.terresliees.TerresLiees;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.governor.GovernorDecisions;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.governor.PendingProposal;
import fr.terresliees.governor.RightHand;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of phase 4, step 0a-3: virtual villages in the network of a player's colony (discovery, offers to the
 * right hand). Default config: the 3 nearest villages within 3000 blocks are known from the start.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class VirtualNetworkGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation LOG = ResourceLocation.parse("minecraft:oak_log");

    private VirtualNetworkGameTests() {
    }

    @GameTest(template = EMPTY)
    public static void aLaterColonyDiscoversVirtualVillages(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy close = virtual(data, Level.OVERWORLD, 10_900, 0);
        VillageEconomy near = virtual(data, Level.OVERWORLD, 10_000, 1500);
        VillageEconomy fourth = virtual(data, Level.OVERWORLD, 10_000, -2900);
        VillageEconomy tooFar = virtual(data, Level.OVERWORLD, 10_000, 3100);
        VillageEconomy nether = virtual(data, Level.NETHER, 10_000, 100);
        VillageEconomy test = data.createTestVillage(Level.OVERWORLD, "Essai");
        VillageId firstColony = new VillageId(Level.OVERWORLD, 1); // known to MineColonies only, no village record yet
        VillageEconomy colony = data.getOrCreate(new VillageId(Level.OVERWORLD, 2));
        colony.setCenter(new BlockPos(10_000, 64, 0));

        RelationRules.discoverNeighbors(data, colony, Map.of(firstColony, new BlockPos(8000, 64, 0),
                colony.getId(), colony.getCenter()));
        check(helper, true, colony.areNeighborsDiscovered(), "done once");
        check(helper, 3, colony.getRelations().size(), "the 3 nearest, colonies and virtual villages together");
        for (VillageId id : new VillageId[]{close.getId(), near.getId(), firstColony}) {
            check(helper, true, colony.knows(id), "knows " + id);
            check(helper, true, data.get(id).orElseThrow().knows(colony.getId()), id + " knows the colony too");
        }
        for (VillageEconomy other : new VillageEconomy[]{fourth, tooFar, nether, test}) {
            check(helper, false, colony.knows(other.getId()), "does not know " + other.getId());
        }
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void virtualVillagesDealWithThePlayer(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        var desert = helper.getLevel().registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.DESERT);
        VirtualClimate arid = VirtualClimate.of(desert).orElseThrow();
        VillageEconomy oasis = data.createVirtualVillage(Level.OVERWORLD);
        oasis.setCenter(new BlockPos(1000, 64, 0));
        VirtualVillageService.setUp(data, oasis, arid.adapt(VirtualProfile.byName("village").orElseThrow()), 20, 1,
                arid.resources());
        oasis.setGovernor(oasis.getGovernor().withPriority(fr.terresliees.governor.Priority.POWER)); // buys before it sells
        VillageEconomy colony = data.getOrCreate(new VillageId(Level.OVERWORLD, 1));
        colony.setCenter(new BlockPos(0, 64, 0));
        colony.setPopulation(4);
        colony.addStock(LOG, 500);
        colony.setGovernor(colony.getGovernor().withPriority(fr.terresliees.governor.Priority.WELLBEING));
        RelationRules.discoverNeighbors(data, colony, Map.of());
        check(helper, true, colony.knows(oasis.getId()), "neighbours");
        check(helper, false, colony.decidesAlone(), "a player's colony");

        // The oasis has no wood: its governor offers to buy the colony's, and nothing moves before the player agrees.
        GovernorDecisions.Decision decision = GovernorDecisions.decide(data, oasis);
        PendingProposal offer = decision.offer();
        check(helper, true, offer != null, "an offer waits for the player");
        check(helper, LOG, offer.proposal().resource(), "for wood");
        check(helper, 500L, colony.getStock(LOG), "nothing sold yet");
        check(helper, null, GovernorDecisions.decide(data, oasis).offer(), "the same offer does not wait twice");

        // While the player thinks, the oasis buys its wood from another village.
        VillageEconomy forest = virtual(data, Level.OVERWORLD, 2000, 0);
        forest.setPopulation(4);
        forest.setAutonomous(true);
        forest.addStock(LOG, 500);
        RelationRules.meet(oasis, forest);
        GovernorDecisions.Decision meanwhile = GovernorDecisions.decide(data, oasis);
        check(helper, forest.getId(), meanwhile.proposal().seller(), "the other seller is asked");
        check(helper, GovernorDecisions.Answer.ACCEPTED, meanwhile.answer(), "and agrees");
        data.remove(forest.getId());
        oasis.removeStock(LOG, oasis.getStock(LOG));

        long money = Math.addExact(colony.getTreasury(), oasis.getTreasury());
        check(helper, RightHand.AcceptResult.SIGNED, RightHand.accept(data, offer.id()).result(), "the player accepts");
        fr.terresliees.contract.ContractRules.runDay(data, data.nextCalendarDay()); // a continuous contract starts now
        check(helper, true, oasis.getStock(LOG) > 0, "the wood arrives");
        check(helper, 500L, colony.getStock(LOG) + oasis.getStock(LOG), "no wood created");
        check(helper, money, Math.addExact(colony.getTreasury(), oasis.getTreasury()), "no money created");

        // The other way round: the colony lacks food, and its right hand recommends the oasis' surplus.
        for (int day = 0; day < 10; day++) {
            VirtualVillageService.runDays(oasis, 1);
        }
        PendingProposal advice = RightHand.recommend(data, colony);
        check(helper, true, advice != null, "a recommendation");
        check(helper, oasis.getId(), advice.proposal().seller(), "from the oasis");
        check(helper, true, NeedsRules.isFood(advice.proposal().resource()), "for food");
        helper.succeed();
    }

    private static VillageEconomy virtual(EconomyData data, net.minecraft.resources.ResourceKey<Level> dimension, int x, int z) {
        VillageEconomy village = data.createVirtualVillage(dimension);
        village.setCenter(new BlockPos(x, 64, z));
        return village;
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
