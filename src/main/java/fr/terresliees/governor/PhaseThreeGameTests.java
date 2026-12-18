package fr.terresliees.governor;

import fr.terresliees.TerresLiees;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.journal.JournalEntry;
import fr.terresliees.journal.JournalRules;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static fr.terresliees.governor.NeedsGameTests.BREAD;
import static fr.terresliees.governor.NeedsGameTests.check;

/**
 * End of phase 3 (step 13): two autonomous villages, left alone for several calendar days run in DailyEconomy's
 * order (messengers, relations, contracts, governors), sign a contract on their own, trade every day, see their
 * relation change and write it all in their journals. Migrations need real colonies: they are checked in game.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class PhaseThreeGameTests {
    private static final String EMPTY = "empty";

    private PhaseThreeGameTests() {
    }

    @GameTest(template = EMPTY)
    public static void twoVillagesTradeByContractOnTheirOwn(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy hungry = NeedsGameTests.village(data, "Affamé", 10, 0);
        VillageEconomy granary = NeedsGameTests.village(data, "Grenier", 0, 0);
        granary.addStock(BREAD, 500);
        RelationRules.meet(hungry, granary);
        long granaryTreasury = granary.getTreasury();
        int lowest = 0;
        int highest = 0;
        for (int day = 0; day < 6; day++) {
            long today = data.nextCalendarDay();
            JournalRules.deliverNews(data, today);
            for (VillageEconomy village : data.getAll()) {
                village.resetTradeRelationGains();
                if (RelationRules.decaysToday(today)) {
                    RelationRules.decay(data, village);
                }
            }
            ContractRules.runDay(data, today);
            GovernorDecisions.runDay(data);
            int relation = hungry.getRelation(granary.getId());
            lowest = Math.min(lowest, relation);
            highest = Math.max(highest, relation);
        }
        check(helper, 1, data.getContracts().size(), "one contract signed by the governors alone");
        check(helper, true, hungry.getStock(BREAD) > 0, "bread delivered: " + hungry.getStock(BREAD));
        check(helper, true, granary.getTreasury() > granaryTreasury, "the granary was paid");
        // Decay every 3 days: 6 days of trades minus 2 decays (and no lower than where it started).
        check(helper, true, highest >= 3, "the relation went up with the trades (highest " + highest + ")");
        check(helper, 0, lowest, "never below neutral");
        check(helper, hungry.getRelation(granary.getId()), granary.getRelation(hungry.getId()), "same gauge both sides");
        boolean signedInBoth = hungry.getJournal().stream().anyMatch(PhaseThreeGameTests::signature)
                && granary.getJournal().stream().anyMatch(PhaseThreeGameTests::signature);
        check(helper, true, signedInBoth, "signature in both journals");
        helper.succeed();
    }

    private static boolean signature(JournalEntry entry) {
        return entry.kind() == JournalEntry.Kind.CONTRACT && entry.text().contains("signé");
    }
}
