package fr.terresliees.governor;

import com.mojang.logging.LogUtils;
import fr.terresliees.Config;
import fr.terresliees.economy.VillageEconomy;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * Autonomy or trade (phase 3, step 9b). Facing a deficit, the governor of an autonomous village compares two scores
 * (config section autonomy):
 * <ul>
 *   <li>produce at home: prudence x prudenceWeight + shortageDayPoints per day in a row of shortage of the need (at
 *       most shortageDaysCap) + treasuryPoints if the treasury holds treasuryComfort, if a project is possible;</li>
 *   <li>import: ambition x ambitionWeight + partnerPoints, if a partner can sell.</li>
 * </ul>
 * Producing wins on a higher score, or when no partner can sell. The project upgrades the lowest building of the need
 * (autonomy.needBuildings) by one level; no building may go above the builder's hut, so the builder's hut is upgraded
 * first. No new building is placed before phase 4, and a player's colony never gets a project.
 */
public final class AutonomyRules {
    private static final Logger LOGGER = LogUtils.getLogger();

    public enum Choice {
        IMPORT,
        PRODUCE
    }

    /** The choice and both scores (produce: -1 if no project is possible; import: -1 if no partner can sell). */
    public record Arbitration(Choice choice, Project project, int produceScore, int importScore) {
    }

    private AutonomyRules() {
    }

    /** Building types that produce the need (a needs category key). */
    public static List<ResourceLocation> buildingsFor(String need) {
        List<ResourceLocation> types = new ArrayList<>();
        for (String entry : Config.NEED_BUILDINGS.get()) {
            String[] parts = entry.split("=");
            if (parts.length == 2 && parts[0].trim().equals(need)) {
                for (String building : parts[1].split(",")) {
                    ResourceLocation type = ResourceLocation.tryParse(building.trim());
                    if (type != null) {
                        types.add(type);
                    }
                }
            }
        }
        return types;
    }

    /**
     * The project that would let the village produce more of the need: the lowest building of the need upgraded by
     * one level, or first the builder's hut if that level is above it; null if no building of the need can be
     * upgraded or there is no builder able to do it.
     */
    public static Project projectFor(VillageEconomy village, String need, long today) {
        List<ResourceLocation> types = buildingsFor(need);
        BuildingInfo lowest = null;
        BuildingInfo builder = null;
        ResourceLocation builderType = ResourceLocation.tryParse(Config.BUILDER_BUILDING.get());
        for (BuildingInfo building : village.getBuildings()) {
            if (types.contains(building.type()) && building.level() >= 1 && building.level() < building.maxLevel()
                    && (lowest == null || building.level() < lowest.level())) {
                lowest = building;
            }
            if (building.type().equals(builderType) && (builder == null || building.level() > builder.level())) {
                builder = building;
            }
        }
        if (lowest == null || builder == null || builder.level() < 1) {
            return null;
        }
        int target = lowest.level() + 1;
        if (target > builder.level()) {
            // MineColonies: a builder only builds up to its own hut's level; it may upgrade its own hut by one.
            if (builder.level() >= builder.maxLevel()) {
                return null;
            }
            return new Project(builder.type(), builder.position(), builder.level() + 1, need, today);
        }
        return new Project(lowest.type(), lowest.position(), target, need, today);
    }

    /** Compares producing at home and importing for a need of the village (see the class description). */
    public static Arbitration arbitrate(VillageEconomy village, String need, boolean partnerCanSell, long today) {
        Governor governor = village.getGovernor();
        int prudence = governor == null ? 50 : governor.prudence();
        int ambition = governor == null ? 50 : governor.ambition();
        Project project = projectFor(village, need, today);
        int produce = -1;
        if (project != null) {
            int shortageDays = Math.min(village.getShortageDays(need), Config.AUTONOMY_SHORTAGE_DAYS_CAP.getAsInt());
            produce = prudence * Config.AUTONOMY_PRUDENCE_WEIGHT.getAsInt()
                    + shortageDays * Config.AUTONOMY_SHORTAGE_DAY_POINTS.getAsInt()
                    + (village.getTreasury() >= Config.AUTONOMY_TREASURY_COMFORT.get()
                    ? Config.AUTONOMY_TREASURY_POINTS.getAsInt() : 0);
        }
        int importScore = partnerCanSell
                ? ambition * Config.AUTONOMY_AMBITION_WEIGHT.getAsInt() + Config.AUTONOMY_PARTNER_POINTS.getAsInt() : -1;
        boolean producing = project != null && produce > importScore;
        return new Arbitration(producing ? Choice.PRODUCE : Choice.IMPORT, producing ? project : null, produce, importScore);
    }

    /**
     * Drops the village's project once it is done (the building reached its target level) or impossible (the building
     * is gone); returns true if it was dropped.
     */
    public static boolean checkProject(VillageEconomy village) {
        Project project = village.getProject();
        if (project == null) {
            return false;
        }
        for (BuildingInfo building : village.getBuildings()) {
            if (building.position().equals(project.position()) && building.type().equals(project.buildingType())) {
                if (building.level() < project.targetLevel()) {
                    return false;
                }
                LOGGER.info("Village {}: project done, {} is level {}", village.getName(), building.type(), building.level());
                village.setProject(null);
                return true;
            }
        }
        LOGGER.info("Village {}: project dropped, building {} gone", village.getName(), project.buildingType());
        village.setProject(null);
        return true;
    }

    /** A French name for a building type, for messages and advice. */
    public static String buildingName(ResourceLocation type) {
        return switch (type.getPath()) {
            case "farmer" -> "la ferme";
            case "fisherman" -> "la cabane du pêcheur";
            case "lumberjack" -> "la cabane du bûcheron";
            case "builder" -> "la cabane du bâtisseur";
            case "blacksmith" -> "la forge";
            case "miner" -> "la mine";
            case "cook" -> "le restaurant";
            case "baker" -> "la boulangerie";
            default -> type.toString();
        };
    }
}
