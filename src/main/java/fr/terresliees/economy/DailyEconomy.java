package fr.terresliees.economy;

import java.util.List;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;

import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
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
     * production into stocks (step 5), GDP and taxes into the treasury (step 7), salaries and production pay
     * (steps 8 and 9), then demand from the day's sales (step 10).
     */
    public static void runDays(MinecraftServer server, int days) {
        int villages = 0;
        long produced = 0;
        long totalGdp = 0;
        for (IColony colony : IColonyManager.getInstance().getAllColonies()) {
            ServerLevel level = server.getLevel(colony.getDimension());
            if (level == null) {
                continue;
            }
            VillageEconomy economy = VillageService.getOrCreate(level, colony); // also refreshes productions
            produced += economy.applyProduction(days);
            try {
                long gdp = ValueRules.dailyGdp(economy.getProductions());
                long taxes = ValueRules.dailyTaxes(gdp);
                // Until salaries exist (step 8), taxes are a basic income created for the treasury.
                economy.deposit(Math.multiplyExact(taxes, (long) days));
                economy.recordDay(gdp, taxes);
                totalGdp += gdp;

                List<SalaryRules.CitizenPay> citizens = VillageService.citizenPays(colony, economy);
                for (int day = 0; day < days; day++) {
                    SalaryRules.payDay(economy, citizens);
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
        TerresLiees.LOGGER.info("Daily economy: {} day(s), {} village(s), {} units produced, total GDP {} per day",
                days, villages, produced, totalGdp);
    }
}
