package fr.terresliees.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;

import fr.terresliees.TerresLiees;
import fr.terresliees.economy.DailyEconomy;
import fr.terresliees.economy.Production;
import fr.terresliees.economy.Specialty;
import fr.terresliees.economy.SpecialtyRules;
import fr.terresliees.economy.TradeTier;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageService;
import fr.terresliees.economy.WorkerOutput;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Debug command to show and edit the economy of a village (operators only).
 *
 * <pre>
 * /terresliees village here &lt;action&gt;      the colony the player is standing in
 * /terresliees village &lt;colonyId&gt; &lt;action&gt;  a colony of the current dimension, by id
 *
 * actions: info | workers | analyze | rename &lt;name&gt; | treasury add|remove &lt;amount&gt; | stock add|remove &lt;item&gt; &lt;amount&gt;
 *        | level &lt;1-3&gt; | specialty &lt;name&gt;
 *
 * /terresliees runday   runs one day of economy for every village now
 * </pre>
 * Productions are not editable: they are computed from the colony's workers (step 5).
 */
@EventBusSubscriber(modid = TerresLiees.MODID)
public final class VillageDebugCommand {

    private static final SimpleCommandExceptionType NOT_IN_COLONY = new SimpleCommandExceptionType(
            Component.literal("Vous n'êtes dans aucune colonie MineColonies."));
    private static final DynamicCommandExceptionType UNKNOWN_COLONY = new DynamicCommandExceptionType(
            id -> Component.literal("Aucune colonie n°" + id + " dans cette dimension."));
    private static final DynamicCommandExceptionType UNKNOWN_SPECIALTY = new DynamicCommandExceptionType(
            name -> Component.literal("Spécialité inconnue : " + name));
    private static final int MAX_RESOURCES_SHOWN = 15;

    private static final SimpleCommandExceptionType CHUNKS_NOT_LOADED = new SimpleCommandExceptionType(
            Component.literal("Analyse impossible : les chunks autour de la colonie ne sont pas chargés."));
    private static final SimpleCommandExceptionType EMPTY_NAME = new SimpleCommandExceptionType(
            Component.literal("Le nom ne peut pas être vide."));
    private static final SimpleCommandExceptionType NOT_ENOUGH_MONEY = new SimpleCommandExceptionType(
            Component.literal("Le trésor ne contient pas assez d'argent."));
    private static final SimpleCommandExceptionType NOT_ENOUGH_STOCK = new SimpleCommandExceptionType(
            Component.literal("Le stock ne contient pas assez de cette ressource."));

    /** Finds which village a command is about (the "here" or "<colonyId>" part). */
    @FunctionalInterface
    private interface VillageResolver {
        IColony resolve(CommandContext<CommandSourceStack> context) throws CommandSyntaxException;
    }

    /** Runs an action on a village and returns a value for Minecraft (1 = success). */
    @FunctionalInterface
    private interface VillageAction {
        int run(CommandContext<CommandSourceStack> context, VillageEconomy economy) throws CommandSyntaxException;
    }

    private VillageDebugCommand() {
    }

    @SubscribeEvent
    static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandBuildContext buildContext = event.getBuildContext();
        event.getDispatcher().register(Commands.literal(TerresLiees.MODID)
                .requires(source -> source.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("runday")
                        .executes(VillageDebugCommand::runDay))
                .then(Commands.literal("village")
                        .then(addActions(Commands.literal("here"), VillageDebugCommand::villageHere, buildContext))
                        .then(addActions(Commands.argument("colonyId", IntegerArgumentType.integer(1)),
                                VillageDebugCommand::villageById, buildContext))));
    }

    /** Adds every action below a "here" or "<colonyId>" node. */
    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T addActions(
            T node, VillageResolver resolver, CommandBuildContext buildContext) {
        return node
                .then(Commands.literal("info")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::showInfo)))
                .then(Commands.literal("workers")
                        .executes(ctx -> showWorkers(ctx, resolver)))
                .then(Commands.literal("analyze")
                        .executes(ctx -> analyze(ctx, resolver)))
                .then(Commands.literal("rename")
                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::rename))))
                .then(Commands.literal("treasury")
                        .then(Commands.literal("add").then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::addMoney))))
                        .then(Commands.literal("remove").then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::removeMoney)))))
                .then(Commands.literal("stock")
                        .then(Commands.literal("add").then(Commands.argument("item", ItemArgument.item(buildContext))
                                .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::addStock)))))
                        .then(Commands.literal("remove").then(Commands.argument("item", ItemArgument.item(buildContext))
                                .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::removeStock))))))
                .then(Commands.literal("level")
                        .then(Commands.argument("level",
                                        IntegerArgumentType.integer(SpecialtyRules.MIN_LEVEL, SpecialtyRules.MAX_LEVEL))
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setLevel))))
                .then(Commands.literal("specialty")
                        .then(Commands.argument("specialty", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                        Arrays.stream(Specialty.values()).map(Specialty::name), builder))
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setSpecialty))));
    }

    private static int run(CommandContext<CommandSourceStack> context, VillageResolver resolver, VillageAction action)
            throws CommandSyntaxException {
        IColony colony = resolver.resolve(context);
        VillageEconomy economy = VillageService.getOrCreate(context.getSource().getLevel(), colony);
        return action.run(context, economy);
    }

    // --- Finding the village ---

    private static IColony villageHere(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerLevel level = context.getSource().getLevel();
        IColony colony = IColonyManager.getInstance()
                .getColonyByPosFromWorld(level, BlockPos.containing(context.getSource().getPosition()));
        if (colony == null) {
            throw NOT_IN_COLONY.create();
        }
        return colony;
    }

    private static IColony villageById(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        int colonyId = IntegerArgumentType.getInteger(context, "colonyId");
        ServerLevel level = context.getSource().getLevel();
        IColony colony = IColonyManager.getInstance().getColonyByWorld(colonyId, level);
        if (colony == null) {
            throw UNKNOWN_COLONY.create(colonyId);
        }
        return colony;
    }

    // --- Actions ---

    private static int showInfo(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        List<String> lines = new ArrayList<>();
        lines.add("=== " + economy.getName() + " (" + economy.getId() + ") ===");
        lines.add("Trésor : " + economy.getTreasury());
        lines.add("Spécialité : " + economy.getSpecialty().name() + ", niveau " + economy.getSpecialtyLevel());
        lines.add("Échanges débloqués : " + Arrays.stream(TradeTier.values())
                .filter(economy::isUnlocked)
                .map(TradeTier::name)
                .collect(Collectors.joining(", ")));

        Map<ResourceLocation, Long> stocks = economy.getStocks();
        lines.add("Stocks : " + (stocks.isEmpty() ? "aucun" : ""));
        stocks.forEach((resource, amount) -> lines.add("  - " + resource + " : " + amount));

        List<Production> productions = economy.getProductions();
        lines.add("Productions : " + (productions.isEmpty() ? "aucune" : ""));
        productions.forEach(p -> lines.add("  - " + p.resource() + " : " + p.amountPerDay() + " / jour"));

        if (!economy.areResourcesAnalyzed()) {
            lines.add("Ressources naturelles : pas encore analysées (chunks non chargés)");
        } else {
            Map<ResourceLocation, Long> natural = economy.getNaturalResources();
            lines.add("Ressources naturelles : " + (natural.isEmpty() ? "aucune" : ""));
            natural.entrySet().stream().limit(MAX_RESOURCES_SHOWN)
                    .forEach(e -> lines.add("  - " + e.getKey() + " : ~" + e.getValue()));
            if (natural.size() > MAX_RESOURCES_SHOWN) {
                lines.add("  ... et " + (natural.size() - MAX_RESOURCES_SHOWN) + " autres");
            }
        }

        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return 1;
    }

    /** Lists the producing workers with their tool and food factors and their daily production. */
    private static int showWorkers(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        IColony colony = resolver.resolve(context);
        VillageEconomy economy = VillageService.getOrCreate(context.getSource().getLevel(), colony);
        List<WorkerOutput> workers = VillageService.workerOutputs(colony);
        List<String> lines = new ArrayList<>();
        lines.add("=== Ouvriers producteurs de " + economy.getName() + " : " + workers.size() + " ===");
        for (WorkerOutput worker : workers) {
            String tool = worker.toolFactor() == 0 ? "SANS OUTIL"
                    : String.format(Locale.ROOT, "outil x%.2f", worker.toolFactor());
            lines.add(String.format(Locale.ROOT, "  - %s (%s, %s) : %s, nourriture %d%% -> %d / jour",
                    worker.citizenName(), worker.job().getPath(), worker.specialty().name(), tool,
                    Math.round(worker.foodFactor() * 100), worker.units()));
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return workers.size();
    }

    /** Runs the resource analysis again (for example after changing the config). */
    private static int analyze(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        IColony colony = resolver.resolve(context);
        VillageEconomy economy = VillageService.getOrCreate(context.getSource().getLevel(), colony);
        if (!VillageService.analyzeResources(context.getSource().getLevel(), colony, economy)) {
            throw CHUNKS_NOT_LOADED.create();
        }
        return reply(context, "Ressources de " + economy.getName() + " analysées : "
                + economy.getNaturalResources().size() + " trouvées.");
    }

    private static int rename(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        String name = StringArgumentType.getString(context, "name").trim();
        if (name.isEmpty()) {
            throw EMPTY_NAME.create();
        }
        economy.setName(name);
        return reply(context, "Nouveau nom : " + name);
    }

    private static int addMoney(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        economy.deposit(LongArgumentType.getLong(context, "amount"));
        return reply(context, "Trésor : " + economy.getTreasury());
    }

    private static int removeMoney(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        if (!economy.withdraw(LongArgumentType.getLong(context, "amount"))) {
            throw NOT_ENOUGH_MONEY.create();
        }
        return reply(context, "Trésor : " + economy.getTreasury());
    }

    private static int addStock(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        ResourceLocation resource = itemId(context);
        economy.addStock(resource, LongArgumentType.getLong(context, "amount"));
        return reply(context, "Stock de " + resource + " : " + economy.getStock(resource));
    }

    private static int removeStock(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        ResourceLocation resource = itemId(context);
        if (!economy.removeStock(resource, LongArgumentType.getLong(context, "amount"))) {
            throw NOT_ENOUGH_STOCK.create();
        }
        return reply(context, "Stock de " + resource + " : " + economy.getStock(resource));
    }

    private static int setLevel(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        economy.setSpecialtyLevel(IntegerArgumentType.getInteger(context, "level"));
        return reply(context, "Niveau : " + economy.getSpecialtyLevel()
                + " (il remontera tout seul si la colonie est assez grande)");
    }

    private static int setSpecialty(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        String name = StringArgumentType.getString(context, "specialty");
        Specialty specialty;
        try {
            specialty = Specialty.valueOf(name);
        } catch (IllegalArgumentException e) {
            throw UNKNOWN_SPECIALTY.create(name);
        }
        economy.setSpecialty(specialty);
        return reply(context, "Spécialité : " + specialty.name());
    }

    private static int runDay(CommandContext<CommandSourceStack> context) {
        DailyEconomy.runDays(context.getSource().getServer(), 1);
        return reply(context, "Une journée d'économie a été calculée pour tous les villages (détails dans les logs).");
    }

    // --- Helpers ---

    private static ResourceLocation itemId(CommandContext<CommandSourceStack> context) {
        return BuiltInRegistries.ITEM.getKey(ItemArgument.getItem(context, "item").getItem());
    }

    private static int reply(CommandContext<CommandSourceStack> context, String message) {
        // "true" also tells the other operators, like vanilla commands that change the world.
        context.getSource().sendSuccess(() -> Component.literal(message), true);
        return 1;
    }
}
