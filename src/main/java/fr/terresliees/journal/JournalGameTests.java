package fr.terresliees.journal;

import fr.terresliees.TerresLiees;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import net.minecraft.core.BlockPos;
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

/**
 * GameTests of phase 3, step 12 (journals and messengers). Default config: 40 entries kept, a messenger travels 1000
 * blocks a day, at most 3 days.
 */
@GameTestHolder(TerresLiees.MODID)
@PrefixGameTestTemplate(false)
public final class JournalGameTests {
    private static final String EMPTY = "empty";
    private static final ResourceLocation OAK = BuiltInRegistries.ITEM.getKey(Items.OAK_LOG);

    private JournalGameTests() {
    }

    @GameTest(template = EMPTY)
    public static void messengersTakeLongerFarAway(GameTestHelper helper) {
        check(helper, 0, JournalRules.delayDays(0), "same place");
        check(helper, 1, JournalRules.delayDays(300), "close neighbour");
        check(helper, 1, JournalRules.delayDays(1000), "1000 blocks");
        check(helper, 2, JournalRules.delayDays(1001), "just over 1000 blocks");
        check(helper, 3, JournalRules.delayDays(2500), "known neighbour far away");
        check(helper, 3, JournalRules.delayDays(50000), "never more than 3 days");
        EconomyData data = new EconomyData();
        VillageEconomy a = data.createTestVillage(Level.OVERWORLD, "Valbrume");
        VillageEconomy b = data.createTestVillage(Level.OVERWORLD, "Rochebrune");
        check(helper, 1, JournalRules.delayDays(a, b), "unknown distance (test villages)");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void journalKeepsTheLastEntries(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy village = data.createTestVillage(Level.OVERWORLD, "Valbrume");
        data.nextCalendarDay();
        for (int i = 1; i <= 45; i++) {
            village.note(JournalEntry.Kind.CONTRACT, "entrée " + i);
        }
        List<JournalEntry> journal = village.getJournal();
        check(helper, 40, journal.size(), "entries kept");
        check(helper, "entrée 6", journal.get(0).text(), "oldest kept");
        check(helper, "entrée 45", journal.get(39).text(), "newest");
        check(helper, 1L, journal.get(0).day(), "dated with the calendar");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void newsArrivesWithTheMessenger(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy source = data.createTestVillage(Level.OVERWORLD, "Valbrume");
        VillageEconomy far = data.createTestVillage(Level.OVERWORLD, "Loinville");
        VillageEconomy near = data.createTestVillage(Level.OVERWORLD, "Prèsville");
        VillageEconomy stranger = data.createTestVillage(Level.OVERWORLD, "Inconnu");
        source.setCenter(new BlockPos(0, 64, 0));
        far.setCenter(new BlockPos(1500, 64, 0));
        near.setCenter(new BlockPos(0, 64, 800));
        stranger.setCenter(new BlockPos(10, 64, 0));
        RelationRules.meet(source, far);
        RelationRules.meet(source, near);
        long today = data.nextCalendarDay();
        JournalRules.announce(data, source, JournalEntry.Kind.GOVERNOR, "chez nous", "nouvelle");
        check(helper, List.of("chez nous"), texts(source.getJournal()), "own journal at once");
        check(helper, List.of(), far.getJournal(), "not arrived yet (far)");
        check(helper, List.of(), near.getJournal(), "not arrived yet (near)");
        check(helper, List.of(), stranger.getPendingNews(), "a stranger gets no news");
        check(helper, today + 2, far.getPendingNews().get(0).arrivalDay(), "1500 blocks: 2 days");

        check(helper, 1, JournalRules.deliverNews(data, today + 1), "one arrival the next day");
        check(helper, List.of("nouvelle"), texts(near.getJournal()), "near village has the news");
        check(helper, List.of(), far.getJournal(), "far village still waits");
        check(helper, 1, JournalRules.deliverNews(data, today + 2), "the far one the day after");
        JournalEntry news = far.getJournal().get(0);
        check(helper, today, news.day(), "dated on the day it happened");
        check(helper, today + 2, news.arrivalDay(), "arrival day");
        check(helper, source.getId(), news.from(), "from the source");
        check(helper, List.of(), far.getPendingNews(), "nothing left on the way");
        helper.succeed();
    }

    @GameTest(template = EMPTY)
    public static void contractsAndRelationsAreWrittenInBothJournals(GameTestHelper helper) {
        EconomyData data = new EconomyData();
        VillageEconomy seller = data.createTestVillage(Level.OVERWORLD, "Vendeur");
        VillageEconomy buyer = data.createTestVillage(Level.OVERWORLD, "Acheteur");
        RelationRules.meet(seller, buyer);
        check(helper, List.of(), seller.getJournal(), "meeting is not written");
        seller.addStock(OAK, 100);
        int id = ContractRules.signContinuous(data, seller, buyer, OAK, 10, 2, 5).contract().id();
        check(helper, 1, seller.getJournal().size(), "signature written for the seller");
        check(helper, seller.getJournal(), buyer.getJournal(), "same line for the buyer");
        check(helper, true, seller.getJournal().get(0).text().startsWith("Contrat n°" + id + " signé"),
                "signature text: " + seller.getJournal().get(0).text());

        long today = data.nextCalendarDay();
        ContractRules.runDay(data, today);
        check(helper, 1, seller.getJournal().size(), "a normal delivery is not written");

        RelationRules.set(seller, buyer, -60);
        check(helper, "Embargo entre Vendeur et Acheteur : plus aucun échange entre eux.",
                last(buyer), "embargo written");
        ContractRules.runDay(data, data.nextCalendarDay());
        check(helper, "Contrat n°" + id + " arrêté : embargo ou conflit entre Vendeur et Acheteur.", last(seller),
                "contract stopped");
        check(helper, seller.getJournal(), buyer.getJournal(), "both journals alike");

        // The gauge decays back from tense to neutral: each village writes it when its own gauge moves.
        RelationRules.set(seller, buyer, -20);
        RelationRules.decay(data, seller);
        RelationRules.decay(data, buyer);
        check(helper, "Les relations entre Vendeur et Acheteur s'apaisent : elles redeviennent neutres.", last(seller),
                "decay written (seller)");
        check(helper, "Les relations entre Acheteur et Vendeur s'apaisent : elles redeviennent neutres.", last(buyer),
                "decay written (buyer)");
        helper.succeed();
    }

    private static String last(VillageEconomy village) {
        List<JournalEntry> journal = village.getJournal();
        return journal.isEmpty() ? null : journal.get(journal.size() - 1).text();
    }

    private static List<String> texts(List<JournalEntry> entries) {
        return entries.stream().map(JournalEntry::text).toList();
    }

    private static void check(GameTestHelper helper, Object expected, Object actual, String what) {
        if (!Objects.equals(expected, actual)) {
            helper.fail(what + ": expected " + expected + ", got " + actual);
        }
    }
}
