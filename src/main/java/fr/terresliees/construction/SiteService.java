package fr.terresliees.construction;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.requestable.IConcreteDeliverable;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.util.FoodUtils;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import fr.terresliees.Config;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.GovernorDecisions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One check of an autonomous village's colony (phase 3, steps 9c-2 and 9d), run every
 * {@code construction.checkIntervalTicks} by {@link ConstructionTicker} while the colony is loaded, or by the debug
 * command {@code site}:
 * <ol>
 *   <li>orders the governor's project in MineColonies if it is not yet;</li>
 *   <li>for each busy builder: the starter workshop makes what its open requests and current bucket lack from the
 *       virtual stock, then the stock goes into its hut (requests fulfilled, whole bucket ahead of time), then the
 *       workshop makes the special blocks (Domum Ornamentum) of its open requests straight into its hut;</li>
 *   <li>what is still missing is bought by direct order from a neighbour that holds it; otherwise the builder waits;</li>
 *   <li>hungry workers get food from the stock in their workplace.</li>
 * </ol>
 * Never for a player's colony. Returns what happened, one line per event (empty: nothing to do).
 */
public final class SiteService {

    /** Start of the lines that only say something is waiting (logged at debug level by the ticker). */
    public static final String WAITING = "en attente : ";

    private SiteService() {
    }

    /** The accepted item of an input the stock holds most of (the first one if it holds none). */
    private static ResourceLocation bestAccepted(EconomyData data, VillageEconomy economy, WorkshopRules.Input input) {
        ResourceLocation best = input.accepted().get(0);
        long bestStock = WorkshopRules.available(data, economy, best);
        for (ResourceLocation item : input.accepted()) {
            long stock = WorkshopRules.available(data, economy, item);
            if (stock > bestStock) {
                best = item;
                bestStock = stock;
            }
        }
        return best;
    }

    /** What the workshop would need to make the item, for the waiting message. */
    private static String recipeHint(ServerLevel level, ResourceLocation item) {
        if (!BuiltInRegistries.ITEM.containsKey(item)) {
            return "";
        }
        List<WorkshopRules.Recipe> recipes = WorkshopRecipes.forItem(level, new ItemStack(BuiltInRegistries.ITEM.get(item)));
        return recipes.isEmpty() ? " (aucune recette pour l'atelier)"
                : " (l'atelier pourrait le faire avec " + describe(recipes.get(0)) + ")";
    }

    private static String describe(WorkshopRules.Recipe recipe) {
        List<String> parts = new ArrayList<>();
        for (WorkshopRules.Input input : recipe.inputs()) {
            parts.add(input.count() + " " + (input.accepted().size() == 1 ? input.accepted().get(0).toString()
                    : "(" + input.accepted().get(0) + " ou autre)"));
        }
        return String.join(" + ", parts) + " (donne " + recipe.outputCount() + ")";
    }

    public static List<String> check(ServerLevel level, IColony colony, VillageEconomy economy, EconomyData data) {
        List<String> lines = new ArrayList<>();
        if (!economy.isAutonomous()) {
            return lines;
        }
        if (Config.CONSTRUCTION_START_PROJECTS.getAsBoolean() && economy.getProject() != null
                && ConstructionService.startProject(colony, economy) == ConstructionService.StartResult.STARTED) {
            lines.add("chantier lancé : " + economy.getProject().buildingType() + " vers le niveau "
                    + economy.getProject().targetLevel());
        }
        List<Integer> workers = new ArrayList<>();
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            if (!citizen.isChild()) {
                workers.add(citizen.getId());
            }
        }
        boolean workshop = WorkshopRules.enabled(economy);
        int[] budget = {Config.WORKSHOP_MAX_CRAFTS_PER_CHECK.getAsInt()};

        ConstructionService.SupplyReport needs = ConstructionService.supplyBuilders(colony, economy,
                ConstructionService.SupplyMode.DRY_RUN, new ArrayList<>());
        if (needs.sites() > 0) {
            if (workshop) {
                for (Map.Entry<ResourceLocation, Long> missing : needs.missing().entrySet()) {
                    makeIntoStock(level, data, economy, missing.getKey(), missing.getValue(), workers, budget, lines);
                }
            }
            ConstructionService.SupplyReport supplied = ConstructionService.supplyBuilders(colony, economy,
                    ConstructionService.SupplyMode.HUT, new ArrayList<>());
            supplied.delivered().forEach((item, amount) -> lines.add("déposé pour le bâtisseur : " + amount + " " + item));
            if (workshop) {
                makeSpecialBlocks(level, colony, data, economy, workers, budget, lines);
            }
            if (Config.CONSTRUCTION_ORDER_MISSING.getAsBoolean()) {
                for (Map.Entry<ResourceLocation, Long> missing : supplied.missing().entrySet()) {
                    GovernorDecisions.SiteOrder order = GovernorDecisions.orderForSite(data, economy, missing.getKey(),
                            missing.getValue());
                    if (order != null) {
                        lines.add("commandé à " + order.seller().getName() + " : " + order.amount() + " "
                                + missing.getKey() + " à " + order.unitPrice() + " l'unité");
                    } else {
                        lines.add(WAITING + "il manque " + missing.getValue() + " " + missing.getKey()
                                + " : ni dans le stock, ni chez un voisin" + recipeHint(level, missing.getKey()));
                    }
                }
            }
        }
        feedWorkers(colony, economy, lines);
        return lines;
    }

    /** The workshop makes a plain material the builder lacks and puts it into the virtual stock. */
    private static void makeIntoStock(ServerLevel level, EconomyData data, VillageEconomy economy, ResourceLocation item,
                                      long amount, List<Integer> workers, int[] budget, List<String> lines) {
        makeIntoStock(level, data, economy, item, amount, workers, budget, lines, 0);
    }

    /**
     * The workshop first makes, into the stock, the inputs a recipe lacks when the stock holds what they are made of
     * (one level only: stripped wood from stripped logs, planks from logs…).
     *
     * @return true if it made something
     */
    private static boolean makeInputs(ServerLevel level, EconomyData data, VillageEconomy economy,
                                      List<WorkshopRules.Recipe> recipes, long amount, List<Integer> workers, int[] budget,
                                      List<String> lines) {
        for (WorkshopRules.Recipe recipe : recipes) {
            long crafts = Math.min(budget[0], (amount + recipe.outputCount() - 1) / recipe.outputCount());
            // first check that every lacking input can be made from the stock: never make inputs for nothing
            List<ResourceLocation> toMake = new ArrayList<>();
            List<Long> amounts = new ArrayList<>();
            boolean feasible = crafts > 0;
            for (WorkshopRules.Input input : recipe.inputs()) {
                ResourceLocation item = bestAccepted(data, economy, input);
                long lacking = input.count() * crafts - WorkshopRules.available(data, economy, item);
                if (lacking <= 0) {
                    continue;
                }
                List<WorkshopRules.Recipe> subRecipes = BuiltInRegistries.ITEM.containsKey(item)
                        ? WorkshopRecipes.forItem(level, new ItemStack(BuiltInRegistries.ITEM.get(item))) : List.of();
                boolean canMake = false;
                for (WorkshopRules.Recipe sub : subRecipes) {
                    int subCrafts = (int) Math.min(Integer.MAX_VALUE, (lacking + sub.outputCount() - 1) / sub.outputCount());
                    if (WorkshopRules.possibleCrafts(data, economy, sub, subCrafts) >= subCrafts) {
                        canMake = true;
                        break;
                    }
                }
                if (!canMake) {
                    feasible = false;
                    break;
                }
                toMake.add(item);
                amounts.add(lacking);
            }
            if (!feasible || toMake.isEmpty()) {
                continue;
            }
            for (int i = 0; i < toMake.size(); i++) {
                makeIntoStock(level, data, economy, toMake.get(i), amounts.get(i), workers, budget, lines, 1);
            }
            return true;
        }
        return false;
    }

    private static void makeIntoStock(ServerLevel level, EconomyData data, VillageEconomy economy, ResourceLocation item,
                                      long amount, List<Integer> workers, int[] budget, List<String> lines, int depth) {
        if (budget[0] <= 0 || !BuiltInRegistries.ITEM.containsKey(item)) {
            return;
        }
        ItemStack target = new ItemStack(BuiltInRegistries.ITEM.get(item));
        List<WorkshopRules.Recipe> recipes = WorkshopRecipes.forItem(level, target);
        WorkshopRules.Made made = WorkshopRules.make(data, economy, recipes, amount, budget[0], workers);
        if (made.units() <= 0 && depth == 0 && makeInputs(level, data, economy, recipes, amount, workers, budget, lines)) {
            made = WorkshopRules.make(data, economy, recipes, amount, budget[0], workers);
        }
        if (made.units() > 0) {
            budget[0] -= made.crafts();
            economy.addStock(item, made.units());
            lines.add("atelier : " + made.units() + " " + item + " fabriqués avec " + made.used() + " (main-d'œuvre "
                    + made.labor() + ")");
        }
    }

    /** The workshop makes the special blocks the builders' open requests ask for, straight into their huts. */
    private static void makeSpecialBlocks(ServerLevel level, IColony colony, EconomyData data, VillageEconomy economy,
                                          List<Integer> workers, int[] budget, List<String> lines) {
        for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            if (!(building instanceof AbstractBuildingStructureBuilder builder) || builder.getWorkOrder() == null
                    || !WorldUtil.isBlockLoaded(level, builder.getPosition())) {
                continue;
            }
            AbstractTileEntityColonyBuilding hut = builder.getTileEntity();
            if (hut == null) {
                continue;
            }
            for (ICitizenData worker : builder.getAllAssignedCitizen()) {
                for (IRequest<?> request : new ArrayList<>(builder.getOpenRequests(worker.getId()))) {
                    if (budget[0] <= 0 || !(request.getRequest() instanceof IConcreteDeliverable deliverable)
                            || deliverable.getRequestedItems().isEmpty()) {
                        continue;
                    }
                    ItemStack target = deliverable.getRequestedItems().get(0);
                    if (target.isComponentsPatchEmpty()) {
                        continue; // plain items went through the stock
                    }
                    int wanted = deliverable.getCount();
                    List<WorkshopRules.Recipe> recipes = WorkshopRecipes.forItem(level, target);
                    WorkshopRules.Made made = WorkshopRules.make(data, economy, recipes, wanted, budget[0], workers);
                    if (made.units() <= 0 && makeInputs(level, data, economy, recipes, wanted, workers, budget, lines)) {
                        made = WorkshopRules.make(data, economy, recipes, wanted, budget[0], workers);
                    }
                    if (made.units() <= 0) {
                        lines.add(WAITING + "l'atelier ne peut pas faire « " + request.getShortDisplayString().getString()
                                + " » x" + wanted + " : " + (recipes.isEmpty() ? "aucune recette"
                                : "il faut " + describe(recipes.get(0)) + " par fabrication, dans le stock virtuel"));
                        continue;
                    }
                    budget[0] -= made.crafts();
                    long put = ConstructionService.insertIntoHut(hut, target, made.units(), new ArrayList<>());
                    hut.setChanged();
                    if (put < made.units()) {
                        net.minecraft.world.level.block.Block.popResource(level, builder.getPosition().above(),
                                target.copyWithCount((int) (made.units() - put))); // hut full: nothing is lost
                    }
                    builder.overruleNextOpenRequestWithStack(target.copyWithCount((int) Math.min(wanted, made.units())));
                    builder.markDirty();
                    lines.add("atelier : " + made.units() + " « " + request.getShortDisplayString().getString()
                            + " » fabriqués dans la cabane du bâtisseur avec " + made.used() + " (main-d'œuvre "
                            + made.labor() + ")");
                }
            }
        }
    }

    /**
     * Hungry workers (saturation below {@code construction.feedBelowSaturation}) whose workplace holds nothing they
     * may eat get food from the virtual stock there: what MineColonies lets them eat (their home's level, never raw
     * crops), not their last meal if possible, the largest stock first. It counts in the day's food consumption.
     */
    static void feedWorkers(IColony colony, VillageEconomy economy, List<String> lines) {
        int threshold = Config.CONSTRUCTION_FEED_BELOW_SATURATION.getAsInt();
        if (threshold <= 0 || colony.getWorld() == null) {
            return;
        }
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            IBuilding work = citizen.getWorkBuilding();
            if (citizen.isChild() || work == null || citizen.getSaturation() >= threshold
                    || !WorldUtil.isBlockLoaded(colony.getWorld(), work.getPosition())) {
                continue;
            }
            AbstractTileEntityColonyBuilding hut = work.getTileEntity();
            IBuilding home = citizen.getHomeBuilding();
            if (hut == null || hasFoodFor(work.getItemHandlerCap(), home, work)) {
                continue;
            }
            ItemStack food = pickFood(economy, citizen, home, work);
            if (food == null) {
                lines.add(WAITING + citizen.getName() + " a faim, mais le stock n'a rien qu'il puisse manger");
                continue;
            }
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(food.getItem());
            long units = Math.min(Config.CONSTRUCTION_FOOD_PER_DELIVERY.getAsInt(), economy.getStock(id));
            long put = ConstructionService.insertIntoHut(hut, food, units, new ArrayList<>());
            hut.setChanged();
            if (put > 0) {
                economy.removeStock(id, put);
                economy.addPhysicalFood(put);
                lines.add(citizen.getName() + " a faim : " + put + " " + id + " déposés à son lieu de travail");
            }
        }
    }

    private static boolean hasFoodFor(IItemHandler handler, IBuilding home, IBuilding work) {
        if (handler == null) {
            return false;
        }
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (!stack.isEmpty() && FoodUtils.canEat(stack, home, work)) {
                return true;
            }
        }
        return false;
    }

    private static ItemStack pickFood(VillageEconomy economy, ICitizenData citizen, IBuilding home, IBuilding work) {
        Item lastEaten = citizen.getCitizenFoodHandler().getLastEaten();
        ItemStack best = null;
        long bestStock = 0;
        boolean bestRepeats = true;
        for (Map.Entry<ResourceLocation, Long> entry : economy.getStocks().entrySet()) {
            if (entry.getValue() <= 0) {
                continue;
            }
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(entry.getKey()));
            if (stack.isEmpty() || stack.getFoodProperties(null) == null || !FoodUtils.canEat(stack, home, work)) {
                continue;
            }
            boolean repeats = stack.getItem() == lastEaten;
            if (best == null || (bestRepeats && !repeats) || (repeats == bestRepeats && entry.getValue() > bestStock)) {
                best = stack;
                bestStock = entry.getValue();
                bestRepeats = repeats;
            }
        }
        return best;
    }
}
