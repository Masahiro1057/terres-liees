package fr.terresliees.economy;

import java.util.Map;
import java.util.HashMap;
import fr.terresliees.population.ConsumptionRules;
import java.util.ArrayList;
import fr.terresliees.governor.RightHand;
import fr.terresliees.governor.PendingProposal;
import fr.terresliees.governor.GovernorDecisions;
import java.util.List;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.governor.GovernorService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Runs the economy once per Minecraft day.
 * Every tick only compares the current day number with the last processed one (cheap); the real work
 * runs when the day changes. Colony data stays in memory, so villages far from the player keep producing.
 */
@EventBusSubscriber(modid = TerresLiees.MODID)
public final class DailyEconomy {
    private static final long TICKS_PER_DAY = 24000L;

    private DailyEconomy() {
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long today = server.overworld().getDayTime() / TICKS_PER_DAY;
        EconomyData data = EconomyData.get(server);
        long lastDay = data.getLastProcessedDay();
        if (today == lastDay) {
            return;
        }
        data.setLastProcessedDay(today);
        if (lastDay < 0 || today < lastDay) {
            return; // first start of the economy, or time was set back: nothing to produce
        }
        int days = (int) Math.min(today - lastDay, Config.MAX_CATCH_UP_DAYS.getAsInt());
        runDays(server, days);
    }

    /**
     * Runs the daily economy of every village for the given number of days:
     * each missed day is run in full by {@link EconomyDay} (production, GDP and taxes, pay day, GDP check),
     * then demand from the day's sales (step 10) and the trading post's new daily limits (step 11),
     * then the calendar moves on day by day and governors age (phase 3, step 2).
     */
    public static void runDays(MinecraftServer server, int days) {
        Map<VillageId, List<CraftingRules.CrafterWork>> crafters = new HashMap<>();
        int villages = 0;
        long produced = 0;
        long totalGdp = 0;
        for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
            ServerLevel level = server.getLevel(colony.getDimension());
            if (level == null) {
                continue;
            }
            VillageEconomy economy = VillageService.getOrCreate(level, colony); // also refreshes productions
            try {
                // Each missed day is run in full, one after the other: production, taxes, pay, GDP check
                // (pricing several days at once would round differently from day by day).
                List<WorkerOutput> workers = VillageService.workerOutputs(colony, economy);
                economy.setProducers(workers.size()); // tool wear (phase 3, step 9a)
                crafters.put(economy.getId(), VillageService.crafterWorks(colony, economy));
                List<SalaryRules.CitizenPay> citizens = VillageService.citizens(colony, workers);
                for (EconomyDay.Result result : EconomyDay.run(economy, workers, citizens, days)) {
                    produced += result.unitsProduced();
                    totalGdp += result.gdp();
                }
                VillageService.updateWellbeing(colony, economy); // phase 3, step 5: after the pay day
            } catch (ArithmeticException e) {
                TerresLiees.LOGGER.error("Amounts of village {} are too large to compute, day skipped", economy.getName());
            }
            villages++;
        }
        // Virtual starting villages (phase 4, step 0a): same economy days, with their virtual workers.
        for (VillageEconomy economy : List.copyOf(EconomyData.get(server).getAll())) {
            if (!economy.getId().isVirtual()) {
                continue;
            }
            try {
                fr.terresliees.season.SeasonService.update(server, economy);
                crafters.put(economy.getId(), fr.terresliees.virtual.VirtualVillageRules.crafterWorks(economy));
                for (EconomyDay.Result result : fr.terresliees.virtual.VirtualVillageService.runDays(economy, days)) {
                    produced += result.unitsProduced();
                    totalGdp += result.gdp();
                }
            } catch (ArithmeticException e) {
                TerresLiees.LOGGER.error("Amounts of village {} are too large to compute, day skipped", economy.getName());
            }
            villages++;
        }
        // Supply and demand (step 10): every village, test villages included, turns today's sales into demand.
        int smoothingDays = Config.DEMAND_SMOOTHING_DAYS.getAsInt();
        for (VillageEconomy economy : EconomyData.get(server).getAll()) {
            for (int day = 0; day < days; day++) {
                economy.updateDemand(smoothingDays);
            }
            economy.startNewDay(); // trading post: new daily limits (step 11)
        }
        // Calendar (phase 3, step 2): one calendar day per economy day. Each day, governors (step 2) and villagers
        // (step 4) may die of old age.
        EconomyData data = EconomyData.get(server);
        RandomSource random = server.overworld().getRandom();
        int successions = 0;
        int villagerDeaths = 0;
        int migrations = 0;
        Map<VillageId, IColony> colonies = new HashMap<>();
        for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
            colonies.put(VillageService.idOf(colony), colony);
        }
        for (int day = 0; day < days; day++) {
            long today = data.nextCalendarDay();
            // Messengers arrive (phase 3, step 12); the managers of a colony hear of it in the chat (step 12b).
            fr.terresliees.journal.JournalRules.deliverNews(data, today, (village, news) -> {
                IColony colony = colonies.get(village.getId());
                if (colony != null && Config.JOURNAL_NOTIFY_NEWS.getAsBoolean()) {
                    com.minecolonies.api.util.MessageUtils.format(net.minecraft.network.chat.Component.literal(
                            "[Terres Liées] Un messager arrive à " + village.getName() + " : " + news.text()))
                            .sendTo(colony).forManagers();
                }
            });
            for (VillageEconomy economy : data.getAll()) {
                economy.resetTradeRelationGains(); // new daily cap of relation gains from trades (step 7)
                if (RelationRules.decaysToday(today)) { // back towards neutral, every few days (phase 3, step 6)
                    RelationRules.decay(data, economy);
                }
                if (GovernorService.liveOneDay(data, economy, today, random) != null) {
                    successions++;
                }
            }
            ContractRules.runDay(data, today); // supply contracts (phase 3, step 7)
            // Craftsmen turn raw materials into goods, after the day's deliveries and before consumption.
            for (VillageEconomy economy : data.getAll()) {
                List<CraftingRules.CrafterWork> works = crafters.get(economy.getId());
                if (works != null && !works.isEmpty()) {
                    CraftingRules.craftDay(data, economy, works);
                }
            }
            // Daily consumption (phase 3, step 9a), after the day's deliveries and before the governors look at
            // their needs. A player's colony only consumes from its virtual stock when its colony is not active.
            for (VillageEconomy economy : data.getAll()) {
                IColony colony = colonies.get(economy.getId());
                if (ConsumptionRules.consumesToday(economy, colony != null && colony.isActive())) {
                    ConsumptionRules.consumeDay(economy);
                }
            }
            // Governors decide, right hands recommend; new contracts start tomorrow (phase 3, steps 8b and 8c).
            List<PendingProposal> newProposals = new ArrayList<>(GovernorDecisions.runDay(data));
            newProposals.addAll(RightHand.runDay(data, today));
            newProposals.forEach(pending -> VillageService.notifyProposal(server, data, pending));
            for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
                if (colony.getWorld() == null) {
                    continue;
                }
                VillageEconomy economy = data.get(VillageService.idOf(colony)).orElse(null);
                if (economy != null) {
                    villagerDeaths += VillageService.oldAgeDeaths(colony, economy, today, random);
                    migrations += fr.terresliees.population.MigrationService.runDay(data, colony, economy, today, random).size(); // step 10
                }
            }
        }
        if (successions > 0 || villagerDeaths > 0 || migrations > 0) {
            TerresLiees.LOGGER.info("{} governor succession(s), {} villager death(s) of old age, {} migration(s)",
                    successions, villagerDeaths, migrations);
        }
        TerresLiees.LOGGER.info("Daily economy: {} day(s), {} village(s), {} units produced, total GDP {}",
                days, villages, produced, totalGdp);
    }
}
