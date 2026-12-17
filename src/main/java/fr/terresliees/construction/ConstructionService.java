package fr.terresliees.construction;

import com.minecolonies.core.colony.buildings.utils.BuilderBucket;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.IItemHandlerCapProvider;
import com.minecolonies.api.colony.requestsystem.requestable.IConcreteDeliverable;
import com.minecolonies.api.colony.requestsystem.requestable.IDeliverable;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.util.WorldUtil;
import com.minecolonies.api.tileentities.AbstractTileEntityRack;
import com.minecolonies.api.tileentities.AbstractTileEntityColonyBuilding;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;
import com.minecolonies.api.colony.ICitizenData;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import java.util.List;
import java.util.ArrayList;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.IServerWorkOrder;
import com.minecolonies.api.colony.workorders.WorkOrderType;
import com.minecolonies.core.colony.buildings.AbstractBuildingStructureBuilder;
import com.minecolonies.core.colony.workorders.WorkOrderBuilding;
import fr.terresliees.TerresLiees;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.governor.Project;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Building sites of autonomous villages (phase 3, step 9c), server side, with MineColonies. Never for a player's
 * colony: nothing is ever built in its place.
 * <ul>
 *   <li>{@link #startProject}: turns the governor's project into a MineColonies upgrade work order, as the hut's
 *       "upgrade" button does, without a player;</li>
 *   <li>{@link #supplyBuilders}: for each builder with a work order, puts into its hut, as real items, what its
 *       builder's open material requests ask for and the village holds in its virtual stock, and marks those
 *       requests as fulfilled. This is the only time a village's stock
 *       becomes physical. Items with special data (Domum Ornamentum blocks…) are left to the workshop (step 9d).</li>
 * </ul>
 */
public final class ConstructionService {

    public enum StartResult {
        STARTED,
        NOT_AUTONOMOUS,
        NO_PROJECT,
        BUILDING_GONE,
        WRONG_LEVEL,
        ALREADY_ORDERED
    }

    /**
     * What a supply round did: units put into builders' huts, what is still missing (by item), special blocks left to
     * the workshop, and the units counted again in the huts afterwards (checked: should equal delivered).
     */
    public record SupplyReport(int sites, Map<ResourceLocation, Long> delivered, Map<ResourceLocation, Long> missing,
                               Map<ResourceLocation, Long> special, Map<ResourceLocation, Long> checked) {
    }

    private ConstructionService() {
    }

    /** Orders the upgrade of the village's project in MineColonies (see the class description). */
    public static StartResult startProject(IColony colony, VillageEconomy economy) {
        if (!economy.isAutonomous()) {
            return StartResult.NOT_AUTONOMOUS;
        }
        Project project = economy.getProject();
        if (project == null) {
            return StartResult.NO_PROJECT;
        }
        IBuilding building = colony.getServerBuildingManager().getBuilding(project.position());
        if (building == null) {
            return StartResult.BUILDING_GONE;
        }
        if (building.getBuildingLevel() + 1 != project.targetLevel()) {
            return StartResult.WRONG_LEVEL;
        }
        if (hasWorkOrder(colony, building)) {
            return StartResult.ALREADY_ORDERED;
        }
        WorkOrderBuilding order = WorkOrderBuilding.create(WorkOrderType.UPGRADE, building);
        colony.getWorkManager().addWorkOrder(order, false);
        TerresLiees.LOGGER.info("Village {}: upgrade of {} to level {} ordered (work order {})", economy.getName(),
                project.buildingType(), project.targetLevel(), order.getID());
        return StartResult.STARTED;
    }

    /** True if a work order already targets the building. */
    public static boolean hasWorkOrder(IColony colony, IBuilding building) {
        for (IServerWorkOrder order : colony.getWorkManager().getWorkOrders().values()) {
            if (order.getLocation().equals(building.getPosition())) {
                return true;
            }
        }
        return false;
    }

    /**
     * How supplyBuilders puts the items (phase 3, step 9c test): into the hut block, then marking the builder's request
     * as fulfilled, exactly as MineColonies' "give items" button of the request window does (HUT, the default); into
     * the builder citizen's inventory (CITIZEN); DRY_RUN only reports.
     */
    public enum SupplyMode {
        HUT,
        CITIZEN,
        DRY_RUN
    }

    /** Fulfils every busy builder's open material requests from the virtual stock (autonomous villages only). */
    public static SupplyReport supplyBuilders(IColony colony, VillageEconomy economy) {
        return supplyBuilders(colony, economy, SupplyMode.HUT, new ArrayList<>());
    }

    /**
     * Same, with a mode, writing a step-by-step diagnostic into trace (also logged at INFO). The builder's needs are
     * read from its open requests (MineColonies' request system: what the "requests" window shows), not from
     * getNeededResources, which stays empty in this MineColonies version while the builder works by buckets.
     */
    public static SupplyReport supplyBuilders(IColony colony, VillageEconomy economy, SupplyMode mode, List<String> trace) {
        Map<ResourceLocation, Long> delivered = new LinkedHashMap<>();
        Map<ResourceLocation, Long> missing = new LinkedHashMap<>();
        Map<ResourceLocation, Long> special = new LinkedHashMap<>();
        Map<ResourceLocation, Long> checked = new LinkedHashMap<>();
        int sites = 0;
        if (!economy.isAutonomous()) {
            trace.add("Village non autonome : rien.");
            return new SupplyReport(0, delivered, missing, special, checked);
        }
        Level level = colony.getWorld();
        trace.add("Mode " + mode + ", monde " + (level == null ? "ABSENT" : level.dimension().location()
                + (level.isClientSide() ? " (CLIENT !)" : " (serveur)")));
        for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            if (!(building instanceof AbstractBuildingStructureBuilder builder)) {
                continue;
            }
            BlockPos pos = builder.getPosition();
            IBuilderWorkOrder order = builder.getWorkOrder();
            trace.add("Cabane " + builder.getBuildingType().getRegistryName() + " en " + pos.toShortString() + ", niveau "
                    + builder.getBuildingLevel() + ", chantier : " + (order == null ? "aucun"
                    : "n°" + order.getID() + " en " + order.getLocation().toShortString() + " vers le niveau "
                    + order.getTargetLevel()));
            if (order == null) {
                continue;
            }
            boolean loaded = level != null && WorldUtil.isBlockLoaded(level, pos);
            AbstractTileEntityColonyBuilding hutEntity = builder.getTileEntity();
            trace.add("  bloc chargé : " + (loaded ? "oui" : "NON") + ", entité de bloc : " + (hutEntity == null ? "ABSENTE"
                    : hutEntity.getClass().getSimpleName() + " en " + hutEntity.getBlockPos().toShortString()));
            if (!loaded || hutEntity == null) {
                trace.add("  -> chantier ignoré (cabane non chargée)");
                continue;
            }
            sites++;
            BuilderBucket bucket = builder.getRequiredResources();
            trace.add("  paquet de matériaux en cours : " + (bucket == null ? "aucun" : bucket.getResourceMap()));
            for (ICitizenData worker : builder.getAllAssignedCitizen()) {
                IItemHandler workerInventory = worker.getInventory();
                List<IRequest<?>> requests = new ArrayList<>(builder.getOpenRequests(worker.getId()));
                trace.add("  bâtisseur " + worker.getName() + " (entité " + (worker.getEntity().isPresent() ? "présente"
                        : "absente") + ") : " + requests.size() + " requête(s) ouverte(s)");
                for (IRequest<?> request : requests) {
                    if (!(request.getRequest() instanceof IDeliverable deliverable)) {
                        trace.add("  - requête non livrable (" + request.getRequest().getClass().getSimpleName() + ", "
                                + request.getState() + ") : ignorée");
                        continue;
                    }
                    int wanted = deliverable.getCount();
                    ItemStack candidate = pickFromStock(economy, deliverable);
                    String label = request.getShortDisplayString().getString();
                    if (candidate == null) {
                        ResourceLocation item = firstRequestedItem(deliverable);
                        if (item != null) {
                            if (deliverable instanceof IConcreteDeliverable concrete && !concrete.getRequestedItems().isEmpty()
                                    && !concrete.getRequestedItems().get(0).isComponentsPatchEmpty()) {
                                special.merge(item, (long) wanted, Long::sum); // made by the workshop (step 9d)
                            } else {
                                missing.merge(item, (long) wanted, Long::sum);
                            }
                        }
                        trace.add("  - « " + label + " » x" + wanted + " (" + request.getState()
                                + ") : rien de correspondant dans le stock virtuel");
                        continue;
                    }
                    ResourceLocation item = BuiltInRegistries.ITEM.getKey(candidate.getItem());
                    long stock = economy.getStock(item);
                    long given = Math.min(wanted, stock);
                    trace.add("  - « " + label + " » x" + wanted + " (" + request.getState() + ") -> " + item
                            + ", stock virtuel " + stock);
                    if (mode == SupplyMode.DRY_RUN) {
                        if (given < wanted) {
                            missing.merge(item, wanted - given, Long::sum);
                        }
                        continue;
                    }
                    Map<BlockPos, Long> placesBefore = countByPlace(level, builder, hutEntity, candidate);
                    long workerBefore = countIn(workerInventory, candidate);
                    long put = mode == SupplyMode.CITIZEN ? insert(workerInventory, candidate, given, trace)
                            : insertIntoHut(hutEntity, candidate, given, trace);
                    hutEntity.setChanged();
                    Map<BlockPos, Long> placesAfter = countByPlace(level, builder, hutEntity, candidate);
                    long recounted = 0;
                    List<String> where = new ArrayList<>();
                    for (Map.Entry<BlockPos, Long> place : placesAfter.entrySet()) {
                        long gained = place.getValue() - placesBefore.getOrDefault(place.getKey(), 0L);
                        if (gained != 0) {
                            recounted += gained;
                            where.add((place.getKey().equals(pos) ? "bloc de la cabane" : "étagère")
                                    + " en " + place.getKey().toShortString() + " : " + (gained > 0 ? "+" : "") + gained);
                        }
                    }
                    long workerGained = countIn(workerInventory, candidate) - workerBefore;
                    if (workerGained != 0) {
                        recounted += workerGained;
                        where.add("inventaire du bâtisseur : " + (workerGained > 0 ? "+" : "") + workerGained);
                    }
                    if (put > 0) {
                        economy.removeStock(item, put);
                        delivered.merge(item, put, Long::sum);
                        checked.merge(item, recounted, Long::sum);
                        builder.overruleNextOpenRequestWithStack(candidate.copyWithCount((int) put));
                        builder.markDirty();
                    }
                    if (put < wanted) {
                        missing.merge(item, wanted - put, Long::sum);
                    }
                    trace.add("    déposé " + put + ", recompté +" + recounted + " (cabane, ses étagères et le bâtisseur)"
                            + " ; requête marquée comme remplie : " + (put > 0 ? "oui" : "non"));
                    where.forEach(line -> trace.add("      " + line));
                }
                int left = builder.getOpenRequests(worker.getId()).size();
                trace.add("  requêtes ouvertes après : " + left);
            }
        }
        trace.forEach(line -> TerresLiees.LOGGER.info("[supplybuilder] {}", line));
        if (!delivered.isEmpty()) {
            TerresLiees.LOGGER.info("Village {}: builders supplied from the stock: {}", economy.getName(), delivered);
        }
        return new SupplyReport(sites, delivered, missing, special, checked);
    }

    /**
     * The item of the virtual stock that answers the request: one of the requested items (exact request) or any
     * stocked item the request accepts (tag or "any of" request), the most plentiful first; never an item with special
     * data. Null if the stock holds nothing that fits.
     */
    private static ItemStack pickFromStock(VillageEconomy economy, IDeliverable deliverable) {
        ItemStack best = null;
        long bestStock = 0;
        for (Map.Entry<ResourceLocation, Long> entry : economy.getStocks().entrySet()) {
            if (entry.getValue() <= bestStock) {
                continue;
            }
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.get(entry.getKey()));
            if (!stack.isEmpty() && deliverable.matches(stack)) {
                best = stack;
                bestStock = entry.getValue();
            }
        }
        return best;
    }

    private static ResourceLocation firstRequestedItem(IDeliverable deliverable) {
        if (deliverable instanceof IConcreteDeliverable concrete && !concrete.getRequestedItems().isEmpty()) {
            return BuiltInRegistries.ITEM.getKey(concrete.getRequestedItems().get(0).getItem());
        }
        ItemStack result = deliverable.getResult();
        return result == null || result.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(result.getItem());
    }

    /** Units of the item in the hut block and in each of its loaded racks, by position. */
    private static Map<BlockPos, Long> countByPlace(Level level, AbstractBuildingStructureBuilder builder,
                                                    AbstractTileEntityColonyBuilding hut, ItemStack item) {
        Map<BlockPos, Long> counts = new LinkedHashMap<>();
        counts.put(builder.getPosition(), countIn(hut.getInventory(), item));
        for (BlockPos container : builder.getContainers()) {
            if (!container.equals(builder.getPosition()) && WorldUtil.isBlockLoaded(level, container)
                    && level.getBlockEntity(container) instanceof AbstractTileEntityRack rack) {
                counts.put(container, countIn(rack.getInventory(), item));
            }
        }
        return counts;
    }

    /**
     * Puts items into the hut as MineColonies' "give items" button does (the hut's combined inventory: its racks first,
     * then the hut block); returns the units that went in.
     */
    private static long insertIntoHut(AbstractTileEntityColonyBuilding hut, ItemStack item, long amount, List<String> trace) {
        IItemHandlerCapProvider provider = IItemHandlerCapProvider.wrap(hut);
        long put = 0;
        while (put < amount) {
            int size = (int) Math.min(amount - put, item.getMaxStackSize());
            ItemStack rest = InventoryUtils.addItemStackToProviderWithResult(provider, item.copyWithCount(size));
            trace.add("    dépôt de " + size + " -> reste " + (rest == null || rest.isEmpty() ? "vide"
                    : rest.getCount() + " x " + rest.getItem()));
            int left = rest == null ? 0 : rest.getCount();
            put += size - left;
            if (left > 0) {
                break; // the hut is full
            }
        }
        return put;
    }

    /** Inserts into a handler directly; returns the units that went in. */
    private static long insert(IItemHandler handler, ItemStack item, long amount, List<String> trace) {
        if (handler == null) {
            trace.add("    inventaire ABSENT");
            return 0;
        }
        long put = 0;
        while (put < amount) {
            int size = (int) Math.min(amount - put, item.getMaxStackSize());
            ItemStack rest = ItemHandlerHelper.insertItemStacked(handler, item.copyWithCount(size), false);
            trace.add("    insertion de " + size + " -> reste " + (rest.isEmpty() ? "vide" : rest.getCount() + " x " + rest.getItem()));
            put += size - rest.getCount();
            if (!rest.isEmpty()) {
                break;
            }
        }
        return put;
    }

    /** Units of the item (same item and data) in the handler. */
    private static long countIn(IItemHandler handler, ItemStack item) {
        long count = 0;
        if (handler == null) {
            return 0;
        }
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (ItemStack.isSameItemSameComponents(stack, item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

}
