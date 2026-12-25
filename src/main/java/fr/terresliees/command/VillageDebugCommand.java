package fr.terresliees.command;

import fr.terresliees.construction.ConstructionService;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import fr.terresliees.economy.CraftingRules;
import fr.terresliees.governor.Project;
import fr.terresliees.governor.BuildingInfo;
import fr.terresliees.governor.AutonomyRules;
import fr.terresliees.population.ConsumptionRules;
import fr.terresliees.governor.RightHand;
import fr.terresliees.governor.PendingProposal;
import com.mojang.brigadier.arguments.BoolArgumentType;
import fr.terresliees.governor.GovernorDecisions;
import fr.terresliees.governor.NeedsRules;
import fr.terresliees.contract.ContractType;
import fr.terresliees.contract.ContractRules;
import fr.terresliees.contract.Contract;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.commands.arguments.EntityArgument;
import fr.terresliees.diplomacy.ReputationRules;
import fr.terresliees.diplomacy.RelationRules;
import fr.terresliees.population.WellbeingRules;
import fr.terresliees.population.Wellbeing;
import java.util.EnumMap;
import fr.terresliees.population.AgeRules;
import fr.terresliees.population.AgeGroup;
import fr.terresliees.Config;
import fr.terresliees.governor.GovernorService;
import fr.terresliees.governor.Governor;
import fr.terresliees.governor.GovernorRules;
import fr.terresliees.governor.Priority;
import fr.terresliees.governor.Trait;
import net.minecraft.util.RandomSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.ICitizenData;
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
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.MarketRules;
import fr.terresliees.economy.PlayerTrade;
import fr.terresliees.economy.PriceRules;
import fr.terresliees.economy.Production;
import fr.terresliees.economy.SalaryRules;
import fr.terresliees.economy.Specialty;
import fr.terresliees.economy.SpecialtyRules;
import fr.terresliees.economy.TradeTier;
import fr.terresliees.economy.ValueRules;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.economy.VillageService;
import fr.terresliees.economy.VillageTrade;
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
 * /terresliees village &lt;villageId&gt; &lt;action&gt; a village of the current dimension: a colony id (positive)
 *                                          or a test village id (negative)
 *
 * actions: info | workers | citizens | prices | analyze | rename &lt;name&gt; | treasury add|remove &lt;amount&gt; | stock add|remove &lt;item&gt; &lt;amount&gt;
 *        | level &lt;1-3&gt; | specialty &lt;name&gt;
 *        | relations | relation &lt;otherId&gt; set|add &lt;value&gt; | relation &lt;otherId&gt; forget
 *        | reputation &lt;player&gt; set &lt;value&gt;
 *        | needs | population &lt;n&gt; [producers] (test villages) | project [clear|start] | site | supplybuilder | autonomous &lt;true|false&gt; | decide
 *        | delegate &lt;true|false&gt; | advise | proposals | proposal &lt;n&gt; accept|refuse
 *        | wellbeing | citizen &lt;id&gt; age &lt;years&gt;
 *        | governor [reroll | rename &lt;name&gt; | trait &lt;trait&gt; &lt;0-100&gt; | priority &lt;priority&gt;]
 *
 * /terresliees season [printemps|ete|automne|hiver [day] | clear]   shows or forces the season (tests)
 * /terresliees runday   runs one day of economy for every village now
 * /terresliees value &lt;item&gt;   base value of an item and the config entry it comes from
 * /terresliees contract continuous|exchange|order ... | list [village] | cancel &lt;id&gt; &lt;village&gt;
 * /terresliees trade &lt;sellerId&gt; &lt;buyerId&gt; &lt;item&gt; &lt;amount&gt; [unitPrice]   trade between two villages
 *                                          (default price: the export price)
 * /terresliees testvillage create [name] | list | remove &lt;id&gt;   fictitious villages with no colony,
 *                                          to test trades (negative ids, no production)
 * </pre>
 * Productions are not editable: they are computed from the colony's workers (step 5).
 */
@EventBusSubscriber(modid = TerresLiees.MODID)
public final class VillageDebugCommand {

    private static final SimpleCommandExceptionType NOT_IN_COLONY = new SimpleCommandExceptionType(
            Component.literal("Vous n'êtes dans aucune colonie MineColonies."));
    private static final DynamicCommandExceptionType UNKNOWN_COLONY = new DynamicCommandExceptionType(
            id -> Component.literal("Aucune colonie n°" + id + " dans cette dimension."));
    private static final DynamicCommandExceptionType UNKNOWN_TEST_VILLAGE = new DynamicCommandExceptionType(
            id -> Component.literal("Aucun village de test ou virtuel n°" + id + " dans cette dimension "
                    + "(les colonies ont un numéro positif, les villages de test un numéro de -1 à -999, les villages virtuels -1000 et moins)."));
    private static final SimpleCommandExceptionType TEST_VILLAGE_HAS_NO_COLONY = new SimpleCommandExceptionType(
            Component.literal("Impossible : ce village (de test ou virtuel) n'a pas de colonie MineColonies."));
    private static final DynamicCommandExceptionType UNKNOWN_SPECIALTY = new DynamicCommandExceptionType(
            name -> Component.literal("Spécialité inconnue : " + name));
    private static final SimpleCommandExceptionType SAME_VILLAGE = new SimpleCommandExceptionType(
            Component.literal("Il faut un autre village que celui-ci."));
    private static final DynamicCommandExceptionType UNKNOWN_CITIZEN = new DynamicCommandExceptionType(
            id -> Component.literal("Habitant inconnu : " + id + " (voir la commande citizens)"));
    private static final DynamicCommandExceptionType UNKNOWN_TRAIT = new DynamicCommandExceptionType(
            name -> Component.literal("Trait inconnu : " + name + " (ambition, prudence, generosity, aggressiveness)"));
    private static final DynamicCommandExceptionType UNKNOWN_PRIORITY = new DynamicCommandExceptionType(
            name -> Component.literal("Priorité inconnue : " + name + " (wealth, power, knowledge, wellbeing)"));
    private static final int MAX_RESOURCES_SHOWN = 15;

    private static final SimpleCommandExceptionType CHUNKS_NOT_LOADED = new SimpleCommandExceptionType(
            Component.literal("Analyse impossible : les chunks autour de la colonie ne sont pas chargés."));
    private static final SimpleCommandExceptionType DECIDES_ALONE = new SimpleCommandExceptionType(
            Component.literal("Ce village décide seul (autonome ou délégué) : il n'a pas de recommandations à attendre."));
    private static final DynamicCommandExceptionType UNKNOWN_PROPOSAL = new DynamicCommandExceptionType(
            id -> Component.literal("Aucune proposition n°" + id + " en attente pour ce village."));
    private static final SimpleCommandExceptionType NOT_AUTONOMOUS = new SimpleCommandExceptionType(
            Component.literal("Ce village n'est pas autonome : c'est une colonie de joueur (voir « autonomous true »)."));
    private static final SimpleCommandExceptionType POPULATION_OF_COLONY = new SimpleCommandExceptionType(
            Component.literal("La population d'une vraie colonie vient de MineColonies : seule celle d'un village de test se règle."));
    private static final DynamicCommandExceptionType CONTRACT_REFUSED = new DynamicCommandExceptionType(
            reason -> Component.literal("Contrat refusé : " + reason));
    private static final DynamicCommandExceptionType TRADE_FAILED = new DynamicCommandExceptionType(
            reason -> Component.literal("Échange refusé : " + reason));
    private static final SimpleCommandExceptionType EMPTY_NAME = new SimpleCommandExceptionType(
            Component.literal("Le nom ne peut pas être vide."));
    private static final SimpleCommandExceptionType NOT_ENOUGH_MONEY = new SimpleCommandExceptionType(
            Component.literal("Le trésor ne contient pas assez d'argent."));
    private static final SimpleCommandExceptionType NOT_ENOUGH_STOCK = new SimpleCommandExceptionType(
            Component.literal("Le stock ne contient pas assez de cette ressource."));

    /** A village and its MineColonies colony ({@code colony} is null for a test village). */
    private record Target(VillageEconomy economy, IColony colony) {
    }

    /** Finds which village a command is about (the "here" or "<villageId>" part). */
    @FunctionalInterface
    private interface VillageResolver {
        Target resolve(CommandContext<CommandSourceStack> context) throws CommandSyntaxException;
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
                .then(Commands.literal("season")
                        .executes(VillageDebugCommand::showSeason)
                        .then(Commands.literal("clear").executes(VillageDebugCommand::clearSeason))
                        .then(forceSeason("printemps", fr.terresliees.season.YearSeason.SPRING))
                        .then(forceSeason("ete", fr.terresliees.season.YearSeason.SUMMER))
                        .then(forceSeason("automne", fr.terresliees.season.YearSeason.AUTUMN))
                        .then(forceSeason("hiver", fr.terresliees.season.YearSeason.WINTER)))
                .then(Commands.literal("runday")
                        .executes(VillageDebugCommand::runDay))
                .then(Commands.literal("value")
                        .then(Commands.argument("item", ItemArgument.item(buildContext))
                                .executes(VillageDebugCommand::showValue)))
                .then(Commands.literal("trade")
                        .then(Commands.argument("seller", IntegerArgumentType.integer())
                                .then(Commands.argument("buyer", IntegerArgumentType.integer())
                                        .then(Commands.argument("item", ItemArgument.item(buildContext))
                                                .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                                        .executes(ctx -> trade(ctx, false))
                                                        .then(Commands.argument("unitPrice", LongArgumentType.longArg(0))
                                                                .executes(ctx -> trade(ctx, true))))))))
                .then(Commands.literal("contract")
                        .then(Commands.literal("continuous")
                                .then(Commands.argument("seller", IntegerArgumentType.integer())
                                        .then(Commands.argument("buyer", IntegerArgumentType.integer())
                                                .then(Commands.argument("item", ItemArgument.item(buildContext))
                                                        .then(Commands.argument("perDay", LongArgumentType.longArg(1))
                                                                .then(Commands.argument("days", IntegerArgumentType.integer(1, 100000))
                                                                        .executes(ctx -> signContinuous(ctx, false))
                                                                        .then(Commands.argument("unitPrice", LongArgumentType.longArg(0))
                                                                                .executes(ctx -> signContinuous(ctx, true)))))))))
                        .then(Commands.literal("exchange")
                                .then(Commands.argument("seller", IntegerArgumentType.integer())
                                        .then(Commands.argument("buyer", IntegerArgumentType.integer())
                                                .then(Commands.argument("item", ItemArgument.item(buildContext))
                                                        .then(Commands.argument("perDay", LongArgumentType.longArg(1))
                                                                .then(Commands.argument("counterItem", ItemArgument.item(buildContext))
                                                                        .then(Commands.argument("counterPerDay", LongArgumentType.longArg(1))
                                                                                .then(Commands.argument("days", IntegerArgumentType.integer(1, 100000))
                                                                                        .executes(VillageDebugCommand::signExchange)))))))))
                        .then(Commands.literal("order")
                                .then(Commands.argument("seller", IntegerArgumentType.integer())
                                        .then(Commands.argument("buyer", IntegerArgumentType.integer())
                                                .then(Commands.argument("item", ItemArgument.item(buildContext))
                                                        .then(Commands.argument("total", LongArgumentType.longArg(1))
                                                                .executes(ctx -> placeOrder(ctx, false))
                                                                .then(Commands.argument("unitPrice", LongArgumentType.longArg(0))
                                                                        .executes(ctx -> placeOrder(ctx, true))))))))
                        .then(Commands.literal("list")
                                .executes(ctx -> listContracts(ctx, null))
                                .then(Commands.argument("village", IntegerArgumentType.integer())
                                        .executes(ctx -> listContracts(ctx, IntegerArgumentType.getInteger(ctx, "village")))))
                        .then(Commands.literal("cancel")
                                .then(Commands.argument("contractId", IntegerArgumentType.integer(1))
                                        .then(Commands.argument("by", IntegerArgumentType.integer())
                                                .executes(VillageDebugCommand::cancelContract)))))
                .then(Commands.literal("village")
                        .then(addActions(Commands.literal("here"), VillageDebugCommand::villageHere, buildContext))
                        .then(addActions(Commands.argument("villageId", IntegerArgumentType.integer()),
                                VillageDebugCommand::villageById, buildContext)))
                .then(Commands.literal("virtual")
                        .then(Commands.literal("profiles")
                                .executes(VillageDebugCommand::listVirtualProfiles))
                        .then(Commands.literal("list")
                                .executes(VillageDebugCommand::listVirtualVillages))
                        .then(Commands.literal("site")
                                .then(Commands.argument("x", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(VillageDebugCommand::checkSite))))
                        .then(Commands.literal("generate")
                                .executes(VillageDebugCommand::generateStartingVillages)
                                .then(Commands.argument("x", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(VillageDebugCommand::generateAround))))
                        .then(Commands.literal("create")
                                .then(Commands.argument("profile", StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                                fr.terresliees.virtual.VirtualProfile.all().stream()
                                                        .map(fr.terresliees.virtual.VirtualProfile::name), builder))
                                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                                        .executes(ctx -> createVirtualVillage(ctx, null))
                                                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                                                .executes(ctx -> createVirtualVillage(ctx,
                                                                        StringArgumentType.getString(ctx, "name")))))))))
                .then(Commands.literal("testvillage")
                        .then(Commands.literal("create")
                                .executes(ctx -> createTestVillage(ctx, null))
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(ctx -> createTestVillage(ctx, StringArgumentType.getString(ctx, "name")))))
                        .then(Commands.literal("list")
                                .executes(VillageDebugCommand::listTestVillages))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("villageId", IntegerArgumentType.integer(Integer.MIN_VALUE, -1))
                                        .executes(VillageDebugCommand::removeTestVillage)))));
    }

    /** Adds every action below a "here" or "<colonyId>" node. */
    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T addActions(
            T node, VillageResolver resolver, CommandBuildContext buildContext) {
        return node
                .then(Commands.literal("info")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::showInfo)))
                .then(Commands.literal("workers")
                        .executes(ctx -> showWorkers(ctx, resolver)))
                .then(Commands.literal("crafters")
                        .executes(ctx -> showCrafters(ctx, resolver)))
                .then(Commands.literal("craft")
                        .then(Commands.argument("job", ResourceLocationArgument.id())
                                .then(Commands.argument("crafts", IntegerArgumentType.integer(1, 10000))
                                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::craftNow)))))
                .then(Commands.literal("citizens")
                        .executes(ctx -> showCitizens(ctx, resolver)))
                .then(Commands.literal("prices")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::showPrices)))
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
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setSpecialty))))
                .then(Commands.literal("autonomous")
                        .then(Commands.argument("autonomous", BoolArgumentType.bool())
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setAutonomous))))
                .then(Commands.literal("delegate")
                        .then(Commands.argument("delegated", BoolArgumentType.bool())
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setDelegated))))
                .then(Commands.literal("advise")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::adviseNow)))
                .then(Commands.literal("proposals")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::listProposals)))
                .then(Commands.literal("proposal")
                        .then(Commands.argument("proposalId", IntegerArgumentType.integer(1))
                                .then(Commands.literal("accept")
                                        .executes(ctx -> run(ctx, resolver, (c, economy) -> answerProposal(c, economy, true))))
                                .then(Commands.literal("refuse")
                                        .executes(ctx -> run(ctx, resolver, (c, economy) -> answerProposal(c, economy, false))))))
                .then(Commands.literal("decide")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::decideNow)))
                .then(Commands.literal("project")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::showProject))
                        .then(Commands.literal("clear")
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::clearProject)))
                        .then(Commands.literal("start")
                                .executes(ctx -> startProject(ctx, resolver))))
                .then(Commands.literal("site")
                        .executes(ctx -> siteCheck(ctx, resolver)))
                .then(Commands.literal("supplybuilder")
                        .executes(ctx -> supplyBuilder(ctx, resolver, ConstructionService.SupplyMode.HUT))
                        .then(Commands.literal("diag")
                                .executes(ctx -> supplyBuilder(ctx, resolver, ConstructionService.SupplyMode.DRY_RUN)))
                        .then(Commands.literal("citizen")
                                .executes(ctx -> supplyBuilder(ctx, resolver, ConstructionService.SupplyMode.CITIZEN))))
                .then(Commands.literal("needs")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::showNeeds)))
                .then(Commands.literal("growth")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::showGrowth)))
                .then(Commands.literal("migrations")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::showMigrations)))
                .then(Commands.literal("journal")
                        .executes(ctx -> run(ctx, resolver, (c, economy) -> showJournal(c, economy, 15)))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 500))
                                .executes(ctx -> run(ctx, resolver, (c, economy) -> showJournal(c, economy,
                                        IntegerArgumentType.getInteger(c, "count"))))))
                .then(Commands.literal("migrate")
                        .then(Commands.argument("citizen", IntegerArgumentType.integer(1))
                                .then(Commands.argument("destination", IntegerArgumentType.integer(1))
                                        .executes(ctx -> migrate(ctx, resolver)))))
                .then(Commands.literal("population")
                        .then(Commands.argument("inhabitants", IntegerArgumentType.integer(0, 100000))
                                .executes(ctx -> setPopulation(ctx, resolver))
                                .then(Commands.argument("producers", IntegerArgumentType.integer(0, 100000))
                                        .executes(ctx -> setPopulation(ctx, resolver)))))
                .then(Commands.literal("relations")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::showRelations)))
                .then(Commands.literal("relation")
                        .then(Commands.argument("other", IntegerArgumentType.integer())
                                .then(Commands.literal("set")
                                        .then(Commands.argument("value", IntegerArgumentType.integer(RelationRules.MIN, RelationRules.MAX))
                                                .executes(ctx -> run(ctx, resolver, (c, e) -> changeRelation(c, e, false)))))
                                .then(Commands.literal("add")
                                        .then(Commands.argument("value", IntegerArgumentType.integer(-200, 200))
                                                .executes(ctx -> run(ctx, resolver, (c, e) -> changeRelation(c, e, true)))))
                                .then(Commands.literal("forget")
                                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::forgetRelation)))))
                .then(Commands.literal("reputation")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.literal("set")
                                        .then(Commands.argument("value", IntegerArgumentType.integer(ReputationRules.MIN, ReputationRules.MAX))
                                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setReputation))))))
                .then(Commands.literal("wellbeing")
                        .executes(ctx -> showWellbeing(ctx, resolver)))
                .then(Commands.literal("citizen")
                        .then(Commands.argument("citizenId", IntegerArgumentType.integer(0))
                                .then(Commands.literal("age")
                                        .then(Commands.argument("years", IntegerArgumentType.integer(0, 2000))
                                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setCitizenAge))))))
                .then(Commands.literal("governor")
                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::showGovernor))
                        .then(Commands.literal("reroll")
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::rerollGovernor)))
                        .then(Commands.literal("succession")
                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::forceSuccession)))
                        .then(Commands.literal("age")
                                .then(Commands.argument("years", IntegerArgumentType.integer(0, 1000))
                                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setGovernorAge))))
                        .then(Commands.literal("rename")
                                .then(Commands.argument("governorName", StringArgumentType.greedyString())
                                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::renameGovernor))))
                        .then(Commands.literal("trait")
                                .then(Commands.argument("trait", StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                                Arrays.stream(Trait.values()).map(t -> t.name().toLowerCase(Locale.ROOT)), builder))
                                        .then(Commands.argument("value", IntegerArgumentType.integer(Governor.MIN_TRAIT, Governor.MAX_TRAIT))
                                                .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setGovernorTrait)))))
                        .then(Commands.literal("priority")
                                .then(Commands.argument("priority", StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                                Arrays.stream(Priority.values()).map(p -> p.name().toLowerCase(Locale.ROOT)), builder))
                                        .executes(ctx -> run(ctx, resolver, VillageDebugCommand::setGovernorPriority)))));
    }

    private static int run(CommandContext<CommandSourceStack> context, VillageResolver resolver, VillageAction action)
            throws CommandSyntaxException {
        return action.run(context, resolver.resolve(context).economy());
    }

    // --- Finding the village ---

    private static Target villageHere(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerLevel level = context.getSource().getLevel();
        IColony colony = IColonyManager.getInstance()
                .getColonyByPosFromWorld(level, BlockPos.containing(context.getSource().getPosition()));
        if (colony == null) {
            throw NOT_IN_COLONY.create();
        }
        return new Target(VillageService.getOrCreate(level, colony), colony);
    }

    private static Target villageById(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return villageByNumber(context.getSource().getLevel(), IntegerArgumentType.getInteger(context, "villageId"));
    }

    /** A positive number is a MineColonies colony, a negative one a test village (current dimension). */
    private static Target villageByNumber(ServerLevel level, int number) throws CommandSyntaxException {
        if (number > 0) {
            IColony colony = colonyById(level, number);
            return new Target(VillageService.getOrCreate(level, colony), colony);
        }
        VillageId id = new VillageId(level.dimension(), number);
        VillageEconomy economy = EconomyData.get(level.getServer()).get(id)
                .orElseThrow(() -> UNKNOWN_TEST_VILLAGE.create(number));
        return new Target(economy, null);
    }

    /** The colony of a target, or an error for a test village (which has none). */
    private static IColony requireColony(Target target) throws CommandSyntaxException {
        if (target.colony() == null) {
            throw TEST_VILLAGE_HAS_NO_COLONY.create();
        }
        return target.colony();
    }

    private static IColony colonyById(ServerLevel level, int colonyId) throws CommandSyntaxException {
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
        long today = today(context);
        lines.add("Date : " + describeDate(today));
        lines.add("Saison : " + describeSeason(context) + " ; climat "
                + fr.terresliees.season.SeasonService.climate(context.getSource().getServer(), economy).french()
                + (economy.getSiteBiome().isEmpty() ? "" : " (" + economy.getSiteBiome() + ")")
                + ", production agricole " + economy.getFarmingPercent() + " %"
                + (economy.getWinterReserve() > 0 ? ", réserve d'hiver visée " + economy.getWinterReserve() : ""));
        lines.add(describeVariety(economy));
        lines.add("Gouverneur : " + describeGovernor(economy.getGovernor(), today));
        lines.add("Direction : " + (economy.isAutonomous() ? "autonome (le gouverneur décide)"
                : economy.isDelegated() ? "colonie de joueur, bras droit délégué (il décide seul)"
                : "colonie de joueur (le bras droit conseille, " + RightHand.pendingOf(EconomyData.get(context.getSource().getServer()), economy.getId()).size() + " proposition(s) en attente)")
                + (economy.getLastDecision().isEmpty() ? "" : " ; dernière décision : " + economy.getLastDecision()));
        if (economy.getProject() != null) {
            lines.add("Projet : " + describeProject(economy.getProject()));
        }
        if (economy.getId().isVirtual()) {
            List<String> jobs = new ArrayList<>();
            economy.getVirtualJobs().forEach((job, count) -> jobs.add(job.getPath() + " x" + count
                    + (economy.getVirtualYields().containsKey(job) ? " (rendement " + economy.getVirtualYields().get(job) + " %)" : "")));
            lines.add("Village virtuel (profil " + economy.getVirtualProfile() + ", pas encore de colonie) : "
                    + economy.getPopulation() + " habitants fixes ; ouvriers : " + String.join(", ", jobs)
                    + (economy.getCenter() == null ? "" : " ; centre " + economy.getCenter().toShortString()));
        }
        if (!economy.getCitizenBirthDays().isEmpty()) {
            Map<AgeGroup, Integer> groups = new EnumMap<>(AgeGroup.class);
            int adultAge = Config.ADULT_AGE.getAsInt();
            for (long birthDay : economy.getCitizenBirthDays().values()) {
                int age = AgeRules.ageYears(birthDay, today);
                groups.merge(AgeRules.group(age < adultAge, age), 1, Integer::sum);
            }
            lines.add("Population : " + groups.getOrDefault(AgeGroup.CHILD, 0) + " enfant(s), "
                    + groups.getOrDefault(AgeGroup.ADULT, 0) + " adulte(s), "
                    + groups.getOrDefault(AgeGroup.ELDER, 0) + " ancien(s)");
        }
        lines.add("Villages connus : " + economy.getRelations().size() + " (détail : commande relations)");
        if (context.getSource().getEntity() instanceof ServerPlayer player) {
            lines.add("Votre réputation : " + economy.getPlayerReputation(player.getUUID()));
        }
        Wellbeing wellbeing = economy.getWellbeing();
        lines.add(wellbeing == null ? "Bien-être : pas encore calculé (au prochain passage du jour)"
                : "Bien-être : " + wellbeing.score() + "/100 (" + describeGauges(wellbeing) + ")");
        lines.add("Trésor : " + economy.getTreasury());
        lines.add("PIB du dernier jour : " + economy.getLastDayGdp()
                + " (impôts : " + economy.getLastDayTaxes() + ")");
        if (economy.isLastDayGdpChecked()) {
            long incomeGdp = economy.getLastDayIncomeGdp();
            long gap = economy.getLastDayGdp() - incomeGdp;
            lines.add("Contrôle du PIB : production " + economy.getLastDayGdp() + " / revenus " + incomeGdp
                    + " (producteurs " + economy.getLastDayProducerIncome() + " + marge du trésor "
                    + economy.getLastDayTreasuryMargin() + ") -> " + (gap == 0 ? "OK" : "ÉCART de " + gap));
        } else {
            lines.add("Contrôle du PIB : pas encore fait (aucun jour passé depuis l'étape 12)");
        }
        lines.add("Salaires du dernier jour : " + economy.getLastDaySalariesPaid() + " payés (dont "
                + economy.getLastDayProductionPurchases() + " d'achats de production), "
                + economy.getLastDaySalariesUnpaid() + " impayés ; dépenses des villageois : "
                + economy.getLastDayHouseholdPayments() + " ; épargne totale : " + economy.getTotalSavings());
        lines.add("Rang : " + economy.getRank().frenchName() + " (détail : commande growth)");
        lines.add("Spécialité : " + economy.getSpecialty().name() + ", niveau " + economy.getSpecialtyLevel());
        lines.add(economy.getTradingPostLevel() == 0
                ? "Comptoir de commerce : aucun"
                : "Comptoir de commerce : niveau " + economy.getTradingPostLevel()
                        + ", marchands : " + economy.getMerchantCapacity());
        lines.add("Crédit des joueurs au comptoir : " + economy.getTotalPlayerCredit()
                + ", budget d'achat aux joueurs aujourd'hui : " + PlayerTrade.purchaseBudget(economy));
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

    /**
     * Supply and demand of the village (step 10): for each resource in stock, produced or in demand, the stock,
     * the reference stock, the smoothed demand, the price multiplier and the domestic and export prices.
     */
    private static int showPrices(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        Set<ResourceLocation> resources = new LinkedHashSet<>(economy.getStocks().keySet());
        economy.getProductions().forEach(production -> resources.add(production.resource()));
        resources.addAll(economy.getAverageDemands().keySet());
        List<String> lines = new ArrayList<>();
        lines.add("=== Marché de " + economy.getName() + " : " + resources.size() + " ressource(s) ===");
        for (ResourceLocation resource : resources) {
            lines.add(String.format(Locale.ROOT,
                    "  - %s : stock %d / référence %d, demande %.1f/jour, prix x%.2f -> intérieur %d, export %d",
                    resource, economy.getStock(resource), MarketRules.referenceStock(economy, resource),
                    economy.getAverageDemandMilli(resource) / 1000.0,
                    MarketRules.priceMultiplier(economy, resource) / 1000.0,
                    PriceRules.domesticPrice(economy, resource), PriceRules.exportPrice(economy, resource)));
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return resources.size();
    }

    /** Lists the craftsmen, what each can make today, and what was made on the last calendar day. */
    private static int showCrafters(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        VillageEconomy economy = target.economy();
        List<String> lines = new ArrayList<>();
        List<CraftingRules.CrafterWork> works = target.colony() == null ? List.of()
                : VillageService.crafterWorks(target.colony(), economy);
        lines.add("=== Artisans de " + economy.getName() + " : " + works.size() + " ===");
        for (CraftingRules.CrafterWork work : works) {
            lines.add("  - " + work.citizenName() + " (" + work.job().getPath() + ") : " + work.crafts() + " recettes / jour");
        }
        lines.add("Fabriqué le dernier jour : " + (economy.getLastCrafted().isEmpty() ? "rien" : ""));
        economy.getLastCrafted().forEach((output, amount) -> lines.add("  - " + output + " : " + amount));
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return works.size();
    }

    /** Makes a fictitious craftsman of the job work now, with the given number of recipes (for tests). */
    private static int craftNow(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        EconomyData data = EconomyData.get(context.getSource().getServer());
        ResourceLocation job = ResourceLocationArgument.getId(context, "job");
        int crafts = IntegerArgumentType.getInteger(context, "crafts");
        Map<ResourceLocation, Long> made = CraftingRules.craftDay(data, economy,
                List.of(new CraftingRules.CrafterWork(0, "artisan d'essai", job, crafts)));
        if (made.isEmpty()) {
            return reply(context, "Rien fabriqué : pas de recette pour " + job + ", matières manquantes ou plafonds atteints.");
        }
        List<String> parts = new ArrayList<>();
        made.forEach((output, amount) -> parts.add(amount + " " + output));
        return reply(context, economy.getName() + " a fabriqué : " + String.join(", ", parts));
    }

    /** Lists the producing workers with their tool and food factors and their daily production. */
    private static int showWorkers(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        IColony colony = requireColony(target);
        VillageEconomy economy = target.economy();
        List<WorkerOutput> workers = VillageService.workerOutputs(colony, economy);
        List<String> lines = new ArrayList<>();
        lines.add("=== Ouvriers producteurs de " + economy.getName() + " : " + workers.size() + " ===");
        for (WorkerOutput worker : workers) {
            String tool = worker.toolFactor() == 0 ? "SANS OUTIL"
                    : String.format(Locale.ROOT, "outil x%.2f", worker.toolFactor());
            String age = (worker.ageFactor() < 1 ? String.format(Locale.ROOT, ", ancien %d%%", Math.round(worker.ageFactor() * 100)) : "")
                    + (worker.levelFactor() > 1 ? String.format(Locale.ROOT, ", bâtiment +%d%%", Math.round((worker.levelFactor() - 1) * 100)) : "")
                    + (worker.seasonFactor() != 1 ? String.format(Locale.ROOT, ", saison %d%%", Math.round(worker.seasonFactor() * 100)) : "");
            lines.add(String.format(Locale.ROOT, "  - %s (%s, %s) : %s, nourriture %d%%%s -> %d / jour",
                    worker.citizenName(), worker.job().getPath(), worker.specialty().name(), tool,
                    Math.round(worker.foodFactor() * 100), age, worker.units()));
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return workers.size();
    }

    /** Lists the citizens with their job, daily salary, home and savings (step 8). */
    private static int showCitizens(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        IColony colony = requireColony(target);
        VillageEconomy economy = target.economy();
        List<SalaryRules.CitizenPay> citizens = VillageService.citizenPays(colony, economy);
        List<String> lines = new ArrayList<>();
        lines.add("=== Habitants de " + economy.getName() + " : " + citizens.size() + " ===");
        long today = today(context);
        for (SalaryRules.CitizenPay citizen : citizens) {
            String job = citizen.job() == null ? "sans emploi" : citizen.job().getPath();
            String pay = citizen.producer() ? "payé à la production " : "salaire ";
            Long birthDay = economy.getCitizenBirthDay(citizen.citizenId());
            String age = birthDay == null ? "âge inconnu" : AgeRules.ageYears(birthDay, today) + " ans, "
                    + AgeRules.group(!citizen.adult(), AgeRules.ageYears(birthDay, today)).label();
            lines.add("  - " + citizen.name() + " [" + citizen.citizenId() + "] (" + age + ", "
                    + (citizen.adult() ? job : "enfant") + ") : " + pay
                    + citizen.salary() + ", " + (citizen.hasHome() ? "logé" : "sans logement")
                    + ", épargne " + economy.getWallet(citizen.citizenId()));
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return citizens.size();
    }

    /** Runs the resource analysis again (for example after changing the config). */
    private static int analyze(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        IColony colony = requireColony(target);
        VillageEconomy economy = target.economy();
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

    // --- Governor (phase 3, step 1) ---

    /** Today on the mod's calendar (phase 3, step 2). */
    private static long today(CommandContext<CommandSourceStack> context) {
        return EconomyData.get(context.getSource().getServer()).getCalendarDay();
    }

    /** "année 3, jour 7" (both counted from 1). */
    private static String describeDate(long day) {
        int daysPerYear = Config.DAYS_PER_YEAR.getAsInt();
        return "année " + (Math.floorDiv(day, daysPerYear) + 1) + ", jour " + (Math.floorMod(day, daysPerYear) + 1);
    }

    private static String describeGovernor(Governor governor, long today) {
        return governor.name() + " (" + GovernorRules.ageYears(governor, today) + " ans, "
                + GovernorRules.personality(governor).label() + ", priorité " + governor.priority().label() + ")";
    }

    private static String describeGovernor(CommandContext<CommandSourceStack> context, Governor governor) {
        return describeGovernor(governor, today(context));
    }

    private static int showGovernor(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        Governor governor = economy.getGovernor();
        List<String> lines = new ArrayList<>();
        lines.add("=== Gouverneur de " + economy.getName() + " ===");
        long today = today(context);
        int age = GovernorRules.ageYears(governor, today);
        lines.add("Nom : " + governor.name());
        int chance = GovernorRules.deathChance(age);
        lines.add("Âge : " + age + " ans (risque de mort de vieillesse : "
                + (Config.IMMORTALITY.getAsBoolean() ? "aucun, immortalité activée"
                        : chance == 0 ? "aucun avant " + Config.OLD_AGE_START.getAsInt() + " ans"
                        : String.format(Locale.ROOT, "%.2f %% par jour", chance / 100.0)) + ")");
        StringBuilder traits = new StringBuilder("Traits :");
        for (Trait trait : Trait.values()) {
            traits.append(' ').append(trait.label()).append(' ').append(governor.trait(trait))
                    .append(trait.ordinal() < Trait.values().length - 1 ? "," : "");
        }
        lines.add(traits.toString());
        lines.add("Priorité : " + governor.priority().label());
        lines.add("Personnalité : " + GovernorRules.personality(governor).label());
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return 1;
    }

    private static int rerollGovernor(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        economy.setGovernor(GovernorRules.generate(RandomSource.create(), today(context)));
        return reply(context, "Nouveau gouverneur : " + describeGovernor(context, economy.getGovernor()));
    }

    // --- Governors' decisions (phase 3, step 8b) ---

    private static int setAutonomous(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        boolean autonomous = BoolArgumentType.getBool(context, "autonomous");
        economy.setAutonomous(autonomous);
        return reply(context, economy.getName() + (autonomous
                ? " est maintenant autonome : son gouverneur décide chaque jour."
                : " est maintenant une colonie de joueur : son bras droit conseille, le joueur décide."));
    }

    private static int decideNow(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        if (!economy.decidesAlone()) {
            throw NOT_AUTONOMOUS.create();
        }
        EconomyData data = EconomyData.get(context.getSource().getServer());
        GovernorDecisions.Decision decision = GovernorDecisions.decide(data, economy);
        if (decision.proposal() == null) {
            return reply(context, "Le gouverneur de " + economy.getName() + " n'a rien à proposer aujourd'hui"
                    + " (aucun manque qu'un voisin peut combler, aucun surplus qu'un voisin demande).");
        }
        return reply(context, "Proposition : " + GovernorDecisions.describe(data, decision.proposal()) + " -> "
                + decision.answer().label() + (decision.contract() != null ? " (contrat n°" + decision.contract().id() + ")" : ""));
    }

    // --- Right hand (phase 3, step 8c) ---

    private static int setDelegated(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        boolean delegated = BoolArgumentType.getBool(context, "delegated");
        economy.setDelegated(delegated);
        return reply(context, delegated
                ? "Le bras droit de " + economy.getName() + " décide maintenant seul, comme un gouverneur."
                : "Le bras droit de " + economy.getName() + " conseille de nouveau : vous décidez.");
    }

    private static int adviseNow(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        if (economy.decidesAlone()) {
            throw DECIDES_ALONE.create();
        }
        EconomyData data = EconomyData.get(context.getSource().getServer());
        PendingProposal pending = RightHand.recommend(data, economy);
        if (pending == null) {
            return reply(context, "Le bras droit n'a rien de nouveau à recommander (aucun manque qu'un village autonome"
                    + " peut combler, aucun surplus qu'il demande, ou la même proposition attend déjà).");
        }
        return reply(context, describePending(data, pending));
    }

    private static int listProposals(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        EconomyData data = EconomyData.get(context.getSource().getServer());
        List<PendingProposal> pendings = RightHand.pendingOf(data, economy.getId());
        if (pendings.isEmpty()) {
            return reply(context, "Aucune proposition en attente pour " + economy.getName() + ".");
        }
        List<String> lines = new ArrayList<>();
        lines.add("=== Propositions en attente pour " + economy.getName() + " ===");
        for (PendingProposal pending : pendings) {
            lines.add(describePending(data, pending));
        }
        lines.add("Répondre : /terresliees village " + (economy.getId().isTest() ? economy.getId().colonyId() : "here")
                + " proposal <n> accept|refuse");
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return pendings.size();
    }

    private static String describePending(EconomyData data, PendingProposal pending) {
        String from = pending.fromRightHand() ? "bras droit"
                : "offre de " + data.get(pending.proposal().initiator()).map(VillageEconomy::getName).orElse("?");
        return "n°" + pending.id() + " (" + from + ", encore " + Math.max(0, RightHand.daysLeft(pending, data.getCalendarDay()))
                + " j) : " + GovernorDecisions.describe(data, pending.proposal())
                + (pending.advice().isEmpty() ? "" : "\n    Conseil : " + pending.advice());
    }

    private static int answerProposal(CommandContext<CommandSourceStack> context, VillageEconomy economy, boolean accept)
            throws CommandSyntaxException {
        EconomyData data = EconomyData.get(context.getSource().getServer());
        int id = IntegerArgumentType.getInteger(context, "proposalId");
        PendingProposal pending = data.getProposal(id).orElse(null);
        if (pending == null || !pending.colony().equals(economy.getId())) {
            throw UNKNOWN_PROPOSAL.create(id);
        }
        if (!accept) {
            RightHand.refuse(data, id);
            return reply(context, "Proposition n°" + id + " refusée.");
        }
        RightHand.Acceptance acceptance = RightHand.accept(data, id);
        return switch (acceptance.result()) {
            case SIGNED -> reply(context, "Proposition n°" + id + " acceptée : "
                    + (acceptance.contract() != null && data.getContract(acceptance.contract().id()).isPresent()
                    ? "contrat n°" + acceptance.contract().id() + " signé." : "commande livrée."));
            case PARTNER_REFUSED -> reply(context, "Le partenaire a changé d'avis : " + acceptance.answer().label() + ".");
            case NOT_SIGNED -> reply(context, "Le contrat n'a pas pu être signé (place de marchand, relation ou trésor).");
            case NOT_FOUND -> throw UNKNOWN_PROPOSAL.create(id);
        };
    }

    // --- Autonomy or trade (phase 3, step 9b) ---

    private static int showProject(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        EconomyData data = EconomyData.get(context.getSource().getServer());
        long today = data.getCalendarDay();
        List<String> lines = new ArrayList<>();
        lines.add("=== Autonomie de " + economy.getName() + " ===");
        lines.add("Projet : " + describeProject(economy.getProject()));
        lines.add("Bâtiments : " + (economy.getBuildings().isEmpty() ? "aucun (village de test, ou colonie pas encore lue)"
                : economy.getBuildings().size()));
        for (BuildingInfo building : economy.getBuildings()) {
            lines.add("  - " + building.type() + " niveau " + building.level() + "/" + building.maxLevel()
                    + " en " + building.position().toShortString());
        }
        lines.add("Arbitrage par besoin (produire contre importer, -1 = impossible) :");
        for (NeedsRules.Need need : NeedsRules.needs(data, economy)) {
            AutonomyRules.Arbitration arbitration = AutonomyRules.arbitrate(economy, need.category().key(), true, today);
            Project possible = AutonomyRules.projectFor(economy, need.category().key(), today);
            lines.add("  - " + need.category().key() + " : produire " + arbitration.produceScore() + " contre importer "
                    + arbitration.importScore() + " (si un partenaire vend)"
                    + (possible == null ? ", aucun bâtiment améliorable" : ", projet possible : " + describeProject(possible)));
        }
        if (!economy.isAutonomous()) {
            lines.add("Colonie de joueur : jamais de projet, le bras droit peut seulement conseiller une amélioration.");
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return economy.getProject() == null ? 0 : 1;
    }

    private static String describeProject(Project project) {
        return project == null ? "aucun" : "améliorer " + AutonomyRules.buildingName(project.buildingType())
                + " (" + project.position().toShortString() + ") au niveau " + project.targetLevel()
                + " pour " + project.need() + ", décidé le jour " + project.startDay();
    }

    private static int startProject(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        IColony colony = requireColony(target);
        VillageEconomy economy = target.economy();
        ConstructionService.StartResult result = ConstructionService.startProject(colony, economy);
        return switch (result) {
            case STARTED -> reply(context, "Chantier lancé : " + describeProject(economy.getProject())
                    + ". Un bâtisseur libre va le prendre ; puis « supplybuilder » pour lui apporter les matériaux.");
            case NOT_AUTONOMOUS -> reply(context, "Refusé : ce n'est pas un village autonome (on ne construit jamais à la place du joueur).");
            case NO_PROJECT -> reply(context, "Aucun projet : voir « project », ou « decide » pour que le gouverneur en choisisse un.");
            case BUILDING_GONE -> reply(context, "Le bâtiment du projet n'existe plus : « project clear ».");
            case WRONG_LEVEL -> reply(context, "Le bâtiment n'est plus au niveau attendu : « project clear » puis « decide ».");
            case ALREADY_ORDERED -> reply(context, "Ce bâtiment a déjà un chantier en cours.");
        };
    }

    private static int siteCheck(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        IColony colony = requireColony(target);
        VillageEconomy economy = target.economy();
        if (!economy.isAutonomous()) {
            return reply(context, "Refusé : ce n'est pas un village autonome (on ne construit jamais à la place du joueur).");
        }
        if (!(colony.getWorld() instanceof net.minecraft.server.level.ServerLevel level)) {
            return reply(context, "Monde de la colonie non chargé.");
        }
        List<String> events = fr.terresliees.construction.SiteService.check(level, colony, economy,
                EconomyData.get(context.getSource().getServer()));
        List<String> lines = new ArrayList<>();
        lines.add("=== Vérification du chantier de " + economy.getName() + " ===");
        if (events.isEmpty()) {
            lines.add("Rien à faire (pas de chantier, rien à livrer, personne n'a faim).");
        }
        events.forEach(line -> lines.add("  - " + line));
        lines.add("Atelier : " + (fr.terresliees.construction.WorkshopRules.enabled(economy) ? "actif" : "arrêté (artisans présents ou désactivé)"));
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return events.size();
    }

    private static int supplyBuilder(CommandContext<CommandSourceStack> context, VillageResolver resolver,
                                     ConstructionService.SupplyMode mode) throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        IColony colony = requireColony(target);
        VillageEconomy economy = target.economy();
        if (!economy.isAutonomous()) {
            return reply(context, "Refusé : ce n'est pas un village autonome (on ne construit jamais à la place du joueur).");
        }
        List<String> trace = new ArrayList<>();
        ConstructionService.SupplyReport report;
        try {
            report = ConstructionService.supplyBuilders(colony, economy, mode, trace);
        } catch (RuntimeException e) {
            TerresLiees.LOGGER.error("supplybuilder failed", e);
            trace.add("ERREUR : " + e);
            context.getSource().sendFailure(Component.literal(String.join("\n", trace)));
            return 0;
        }
        trace.forEach(line -> TerresLiees.LOGGER.info("[supplybuilder] {}", line));
        List<String> lines = new ArrayList<>(trace);
        lines.add("=== Approvisionnement des bâtisseurs de " + economy.getName() + " : " + report.sites() + " chantier(s)"
                + (mode == ConstructionService.SupplyMode.DRY_RUN ? ", diagnostic seul (rien déposé)" : "") + " ===");
        if (report.sites() == 0) {
            lines.add("Aucun bâtisseur n'a de chantier en cours (il faut qu'il ait pris l'ordre et calculé ses matériaux).");
        }
        lines.add("Déposé dans la cabane : " + (report.delivered().isEmpty() ? "rien" : ""));
        report.delivered().forEach((item, amount) -> lines.add("  - " + amount + " " + item
                + " (recompté : +" + report.checked().getOrDefault(item, 0L) + ")"));
        lines.add("Manque dans le stock virtuel : " + (report.missing().isEmpty() ? "rien" : ""));
        report.missing().forEach((item, amount) -> lines.add("  - " + amount + " " + item));
        if (!report.special().isEmpty()) {
            lines.add("Blocs spéciaux (atelier, étape 9d) :");
            report.special().forEach((item, amount) -> lines.add("  - " + amount + " " + item));
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return report.delivered().size();
    }

    private static int clearProject(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        economy.setProject(null);
        return reply(context, "Projet de " + economy.getName() + " abandonné.");
    }

    // --- Limits of growth (phase 3, step 11) ---

    /** The last entries of the village's journal, and the news still on its way (phase 3, step 12). */
    private static int showJournal(CommandContext<CommandSourceStack> context, VillageEconomy economy, int count) {
        List<String> lines = new ArrayList<>();
        List<fr.terresliees.journal.JournalEntry> journal = economy.getJournal();
        lines.add("=== Journal de " + economy.getName() + " (" + journal.size() + " entrée(s), jour " + today(context)
                + ") ===");
        for (int i = Math.max(0, journal.size() - count); i < journal.size(); i++) {
            fr.terresliees.journal.JournalEntry entry = journal.get(i);
            lines.add("Jour " + entry.day() + (entry.isNews() ? " (messager arrivé le jour " + entry.arrivalDay() + ")" : "")
                    + " : " + entry.text());
        }
        if (journal.isEmpty()) {
            lines.add("Rien pour l'instant.");
        }
        EconomyData data = EconomyData.get(context.getSource().getServer());
        for (fr.terresliees.journal.JournalEntry news : economy.getPendingNews()) {
            lines.add("En route : nouvelle de " + data.get(news.from()).map(VillageEconomy::getName).orElse("?")
                    + " (jour " + news.day() + "), arrive le jour " + news.arrivalDay());
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return journal.size();
    }

    private static int showGrowth(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        List<String> lines = new ArrayList<>();
        lines.add("=== Croissance de " + economy.getName() + " ===");
        int population = economy.getPopulation();
        lines.add("Rang : " + economy.getRank().frenchName() + " (ne redescend jamais) ; " + population + " habitants");
        if (!economy.getId().hasColony()) {
            lines.add("Village sans colonie (test ou virtuel) : pas de bâtiments, donc pas de plafond.");
        } else {
            List<fr.terresliees.governor.BuildingInfo> buildings = economy.getBuildings();
            fr.terresliees.population.Rank infrastructure = fr.terresliees.population.GrowthRules.infrastructureRank(buildings);
            int cap = fr.terresliees.population.GrowthRules.cap(economy);
            int penalty = fr.terresliees.population.GrowthRules.saturationPenalty(population, cap);
            lines.add("Les bâtiments permettent le rang " + infrastructure.frenchName() + " : plafond "
                    + (cap == Integer.MAX_VALUE ? "aucun" : String.valueOf(cap))
                    + (penalty > 0 ? ", saturation : logement -" + penalty : ", pas de saturation")
                    + (fr.terresliees.population.GrowthRules.atCap(economy) ? ", AU PLAFOND : refuse les migrants" : ""));
            fr.terresliees.population.Rank next = economy.getRank().next();
            if (next == null) {
                lines.add("Rang maximal atteint.");
            } else {
                int needed = fr.terresliees.population.GrowthRules.minPopulation(next);
                List<String> missing = new ArrayList<>();
                if (population < needed) {
                    missing.add((needed - population) + " habitant(s)");
                }
                for (fr.terresliees.population.Rank rank = fr.terresliees.population.Rank.HAMLET; rank != null
                        && rank.ordinal() <= next.ordinal(); rank = rank.next()) {
                    for (fr.terresliees.population.GrowthRules.Requirement requirement
                            : fr.terresliees.population.GrowthRules.missing(rank, buildings)) {
                        missing.add(requirement.type() + " niveau " + requirement.level());
                    }
                }
                lines.add("Pour devenir " + next.frenchName() + " (" + needed + " habitants) : "
                        + (missing.isEmpty() ? "tout est réuni" : "il manque " + String.join(", ", missing)));
            }
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return economy.getRank().ordinal();
    }

    // --- Migrations (phase 3, step 10) ---

    private static int showMigrations(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        EconomyData data = EconomyData.get(context.getSource().getServer());
        List<String> lines = new ArrayList<>();
        lines.add("=== Migrations de " + economy.getName() + " ===");
        int min = Config.MIGRATION_MIN_POPULATION.getAsInt();
        if (!Config.MIGRATION_ENABLED.getAsBoolean()) {
            lines.add("Migrations désactivées (configuration).");
        } else if (economy.getWellbeing() == null) {
            lines.add("Pas encore de bien-être calculé : personne ne part.");
        } else {
            int score = economy.getWellbeing().score();
            lines.add("Habitants : " + economy.getPopulation() + " (départs possibles à partir de " + min + ")"
                    + (economy.getPopulation() < min ? " : trop petit, personne ne part" : ""));
            int chance = fr.terresliees.population.MigrationRules.departureChance(score);
            lines.add("Bien-être " + score + "/100 : chance de départ par adulte et par jour " + chance / 100 + "."
                    + String.format("%02d", chance % 100) + " %");
        }
        IColony colony = !economy.getId().hasColony() ? null : IColonyManager.getInstance()
                .getColonyByDimension(economy.getId().colonyId(), economy.getId().dimension());
        if (colony != null) {
            fr.terresliees.population.MigrationService.Welcome welcome =
                    fr.terresliees.population.MigrationService.welcome(colony);
            lines.add("Accueil des migrants : " + (welcome.tavernLevel() == 0 ? "pas d'auberge"
                    : "auberge niveau " + welcome.tavernLevel() + " (" + welcome.tavernVisitors() + "/"
                    + welcome.tavernLevel() * fr.terresliees.population.MigrationRules.VISITORS_PER_TAVERN_LEVEL
                    + " visiteurs)") + ", " + (welcome.townHall() ? "hôtel de ville" : "pas d'hôtel de ville")
                    + ", lits " + welcome.citizens() + "/" + welcome.maxCitizens() + " -> " + switch (welcome.outcome()) {
                        case TAVERN -> "un migrant arriverait à l'auberge";
                        case TOWN_HALL -> "un migrant arriverait à l'hôtel de ville";
                        default -> "aucune place pour un migrant";
                    });
        }
        List<fr.terresliees.population.MigrationRules.Destination> destinations =
                fr.terresliees.population.MigrationRules.destinations(data, economy);
        lines.add("Destinations possibles : " + (destinations.isEmpty() ? "aucune (aucun village connu ne vit mieux)" : ""));
        for (fr.terresliees.population.MigrationRules.Destination destination : destinations) {
            lines.add("  - " + destination.village().getName() + " (" + destination.village().getId() + ") : bien-être "
                    + destination.village().getWellbeing().score() + ", note " + destination.score());
        }
        lines.add("Dernières migrations : " + (economy.getMigrations().isEmpty() ? "aucune" : ""));
        for (fr.terresliees.population.Migration migration : economy.getMigrations()) {
            lines.add("  - jour " + migration.day() + " : " + migration.citizenName() + ", de " + migration.fromName()
                    + " vers " + migration.toName() + " (" + describe(migration.outcome()) + ")");
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return economy.getMigrations().size();
    }

    /** Forces one migration (step 10b test): skips the chance and the destination choice, not the arrival rules. */
    private static int migrate(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        IColony colony = requireColony(target);
        VillageEconomy economy = target.economy();
        EconomyData data = EconomyData.get(context.getSource().getServer());
        int citizenId = IntegerArgumentType.getInteger(context, "citizen");
        VillageId destinationId = new VillageId(economy.getId().dimension(),
                IntegerArgumentType.getInteger(context, "destination"));
        ICitizenData citizen = colony.getCitizenManager().getCivilian(citizenId);
        if (citizen == null) {
            return reply(context, "Aucun habitant n°" + citizenId + " dans " + economy.getName() + ".");
        }
        if (destinationId.equals(economy.getId())) {
            return reply(context, "Le village d'arrivée doit être un autre village.");
        }
        IColony destinationColony = IColonyManager.getInstance().getColonyByDimension(destinationId.colonyId(),
                destinationId.dimension());
        if (destinationColony == null) {
            return reply(context, "Aucune colonie n°" + destinationId.colonyId() + " dans cette dimension.");
        }
        if (!(destinationColony.getWorld() instanceof net.minecraft.server.level.ServerLevel destinationLevel)) {
            return reply(context, "Monde de la colonie d'arrivée non chargé.");
        }
        VillageEconomy destination = VillageService.getOrCreate(destinationLevel, destinationColony);
        fr.terresliees.population.Migration decided = new fr.terresliees.population.Migration(data.getCalendarDay(),
                citizenId, citizen.getName(), economy.getId(), economy.getName(), destination.getId(),
                destination.getName(), fr.terresliees.population.Migration.Outcome.DECIDED);
        String skillsBefore = fr.terresliees.population.MigrationService.skills(citizen);
        fr.terresliees.population.Migration done =
                fr.terresliees.population.MigrationService.carryOut(data, colony, economy, decided);
        List<String> lines = new ArrayList<>();
        lines.add(done.citizenName() + " : " + describe(done.outcome()) + " (" + done.toName() + ").");
        lines.add("Compétences au départ : " + skillsBefore);
        ICitizenData newcomer = done.outcome() == fr.terresliees.population.Migration.Outcome.TAVERN
                || done.outcome() == fr.terresliees.population.Migration.Outcome.TOWN_HALL
                ? fr.terresliees.population.MigrationService.findNewcomer(destinationColony, done.citizenName()) : null;
        if (newcomer != null) {
            String skillsAfter = fr.terresliees.population.MigrationService.skills(newcomer);
            lines.add("Compétences à l'arrivée (n°" + newcomer.getId() + ") : " + skillsAfter);
            lines.add(skillsAfter.equals(skillsBefore) ? "-> compétences identiques" : "-> ATTENTION : compétences différentes");
        }
        return reply(context, String.join("\n", lines));
    }

    private static String describe(fr.terresliees.population.Migration.Outcome outcome) {
        return switch (outcome) {
            case DECIDED -> "décidée";
            case TAVERN -> "arrivé(e) à l'auberge";
            case TOWN_HALL -> "arrivé(e) à l'hôtel de ville";
            case STAYED -> "resté(e) : pas de place à l'arrivée";
        };
    }

    // --- Needs (phase 3, step 8a) ---

    private static int showNeeds(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        EconomyData data = EconomyData.get(context.getSource().getServer());
        List<String> lines = new ArrayList<>();
        lines.add("=== Besoins de " + economy.getName() + " (" + economy.getPopulation() + " habitants) ===");
        for (NeedsRules.Need need : NeedsRules.needs(data, economy)) {
            lines.add("  - " + need.category().key() + " : visé " + need.target() + ", stock " + need.stock()
                    + (need.deficit() > 0 ? ", MANQUE " + need.deficit() : "")
                    + (need.incoming() > 0 ? ", à recevoir par contrat " + need.incoming() : "")
                    + ", surplus " + need.surplus());
        }
        lines.add("Consommation par jour (stock virtuel) :");
        for (ConsumptionRules.Rate rate : ConsumptionRules.rates(economy)) {
            long heads = rate.perProducer() ? economy.getProducers() : economy.getPopulation();
            String key = rate.category().key();
            long shortage = economy.getLastShortages().getOrDefault(key, 0L);
            lines.add("  - " + key + " : " + formatMilli(heads * rate.milliPerHead())
                    + (rate.perProducer() ? " (" + heads + " producteurs)" : "")
                    + (shortage > 0 ? ", PÉNURIE de " + shortage + " depuis " + economy.getShortageDays(key) + " jour(s)" : ""));
        }
        lines.add("Nourriture disponible le dernier jour : " + economy.getFoodSupplyPercent() + " %"
                + (economy.isAutonomous() ? "" : " (colonie de joueur : consomme seulement quand la colonie est inactive,"
                + " sans effet sur le bien-être)"));
        lines.add(describeVariety(economy));
        Map<ResourceLocation, Long> surpluses = NeedsRules.surpluses(data, economy);
        lines.add("Surplus vendables : " + (surpluses.isEmpty() ? "aucun" : ""));
        surpluses.forEach((resource, amount) -> lines.add("  - " + resource + " : " + amount));
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return surpluses.size();
    }

    /** Food families eaten lately and in stock, and the cap they put on the food gauge. */
    private static String describeVariety(VillageEconomy economy) {
        List<fr.terresliees.population.FoodVariety.Family> families = fr.terresliees.population.FoodVariety.families();
        if (families.isEmpty()) {
            return "Variété des repas : désactivée";
        }
        List<String> recent = fr.terresliees.population.FoodVariety.recentFamilies(economy);
        List<String> parts = new ArrayList<>();
        for (fr.terresliees.population.FoodVariety.Family family : families) {
            parts.add(family.name() + (recent.contains(family.name()) ? " mangés" : " ABSENTS") + " (stock "
                    + fr.terresliees.population.FoodVariety.stockOf(economy, family) + ")");
        }
        return "Variété des repas (" + Config.VARIETY_WINDOW_DAYS.getAsInt() + " derniers jours) : " + recent.size() + "/"
                + families.size() + " familles, " + String.join(", ", parts)
                + (economy.isAutonomous() ? " ; jauge nourriture au plus " + fr.terresliees.population.FoodVariety.cap(economy) : "");
    }

    /** Thousandths as a decimal number, e.g. 2500 -> "2.5". */
    private static String formatMilli(long milli) {
        return milli % 1000 == 0 ? String.valueOf(milli / 1000)
                : String.valueOf(milli / 1000) + "." + String.format("%03d", milli % 1000).replaceAll("0+$", "");
    }

    private static int setPopulation(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        if (target.colony() != null) {
            throw POPULATION_OF_COLONY.create();
        }
        int inhabitants = IntegerArgumentType.getInteger(context, "inhabitants");
        target.economy().setPopulation(inhabitants);
        boolean withProducers = context.getNodes().stream().anyMatch(node -> node.getNode().getName().equals("producers"));
        if (withProducers) {
            target.economy().setProducers(IntegerArgumentType.getInteger(context, "producers"));
        }
        return reply(context, target.economy().getName() + " : " + inhabitants + " habitants, dont "
                + target.economy().getProducers() + " producteurs");
    }

    // --- Contracts (phase 3, step 7) ---

    private static int signContinuous(CommandContext<CommandSourceStack> context, boolean priceGiven)
            throws CommandSyntaxException {
        ServerLevel level = context.getSource().getLevel();
        EconomyData data = EconomyData.get(level.getServer());
        VillageEconomy seller = villageByNumber(level, IntegerArgumentType.getInteger(context, "seller")).economy();
        VillageEconomy buyer = villageByNumber(level, IntegerArgumentType.getInteger(context, "buyer")).economy();
        ResourceLocation resource = itemId(context);
        long price = priceGiven ? LongArgumentType.getLong(context, "unitPrice") : PriceRules.exportPrice(seller, resource);
        ContractRules.SignResult result = ContractRules.signContinuous(data, seller, buyer, resource,
                LongArgumentType.getLong(context, "perDay"), price, IntegerArgumentType.getInteger(context, "days"));
        return replySigned(context, result, seller, buyer);
    }

    private static int signExchange(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerLevel level = context.getSource().getLevel();
        EconomyData data = EconomyData.get(level.getServer());
        VillageEconomy a = villageByNumber(level, IntegerArgumentType.getInteger(context, "seller")).economy();
        VillageEconomy b = villageByNumber(level, IntegerArgumentType.getInteger(context, "buyer")).economy();
        ResourceLocation resourceA = itemId(context);
        ResourceLocation resourceB = BuiltInRegistries.ITEM.getKey(ItemArgument.getItem(context, "counterItem").getItem());
        ContractRules.SignResult result = ContractRules.signExchange(data,
                a, resourceA, LongArgumentType.getLong(context, "perDay"), PriceRules.exportPrice(a, resourceA),
                b, resourceB, LongArgumentType.getLong(context, "counterPerDay"), PriceRules.exportPrice(b, resourceB),
                IntegerArgumentType.getInteger(context, "days"));
        return replySigned(context, result, a, b);
    }

    private static int placeOrder(CommandContext<CommandSourceStack> context, boolean priceGiven)
            throws CommandSyntaxException {
        ServerLevel level = context.getSource().getLevel();
        EconomyData data = EconomyData.get(level.getServer());
        VillageEconomy seller = villageByNumber(level, IntegerArgumentType.getInteger(context, "seller")).economy();
        VillageEconomy buyer = villageByNumber(level, IntegerArgumentType.getInteger(context, "buyer")).economy();
        ResourceLocation resource = itemId(context);
        long price = priceGiven ? LongArgumentType.getLong(context, "unitPrice") : PriceRules.exportPrice(seller, resource);
        ContractRules.SignResult result = ContractRules.placeOrder(data, seller, buyer, resource,
                LongArgumentType.getLong(context, "total"), price);
        return replySigned(context, result, seller, buyer);
    }

    private static int replySigned(CommandContext<CommandSourceStack> context, ContractRules.SignResult result,
                                   VillageEconomy seller, VillageEconomy buyer) throws CommandSyntaxException {
        if (result.status() != ContractRules.SignStatus.OK) {
            throw CONTRACT_REFUSED.create(switch (result.status()) {
                case SAME_VILLAGE -> "le vendeur et l'acheteur sont le même village";
                case STRANGERS -> seller.getName() + " et " + buyer.getName() + " ne se connaissent pas (commande relation)";
                case EMBARGO -> "embargo ou conflit entre " + seller.getName() + " et " + buyer.getName();
                case INVALID -> "quantité, prix ou durée invalide";
                case NO_PLACE_BUYER -> buyer.getName() + " n'a plus de place de marchand libre à son comptoir";
                case NO_PLACE_SELLER -> seller.getName() + " n'a plus de place de marchand libre à son comptoir";
                case OK -> "";
            });
        }
        EconomyData data = EconomyData.get(context.getSource().getServer());
        Contract contract = result.contract();
        String state = data.getContract(contract.id()).isPresent() ? "" : " (déjà entièrement livrée)";
        return reply(context, "Contrat " + contract.id() + " signé" + state + " : " + describeContract(data, contract));
    }

    private static String describeContract(EconomyData data, Contract contract) {
        String seller = data.get(contract.seller()).map(VillageEconomy::getName).orElse("?");
        String buyer = data.get(contract.buyer()).map(VillageEconomy::getName).orElse("?");
        if (contract.type() == ContractType.DIRECT) {
            return "commande directe, " + seller + " -> " + buyer + " : " + contract.delivered() + "/" + contract.amount()
                    + " " + contract.resource() + " à " + contract.unitPrice() + ", jusqu'au jour "
                    + (contract.startDay() + Config.DIRECT_ORDER_MAX_DAYS.getAsInt());
        }
        String goods = contract.amount() + " " + contract.resource() + " à " + contract.unitPrice();
        String what = contract.isMutual()
                ? "échange, " + seller + " donne " + goods + " / " + buyer + " donne " + contract.counterAmount() + " "
                        + contract.counterResource() + " à " + contract.counterUnitPrice() + " (par jour)"
                : "continu, " + seller + " -> " + buyer + " : " + goods + " par jour";
        return what + ", jour " + contract.daysDone() + "/" + contract.durationDays() + ", défauts "
                + contract.consecutiveDefaults() + " de suite (" + contract.totalDefaults() + " au total)";
    }

    private static int listContracts(CommandContext<CommandSourceStack> context, Integer villageNumber)
            throws CommandSyntaxException {
        ServerLevel level = context.getSource().getLevel();
        EconomyData data = EconomyData.get(level.getServer());
        VillageEconomy village = villageNumber == null ? null : villageByNumber(level, villageNumber).economy();
        List<String> lines = new ArrayList<>();
        lines.add(village == null ? "=== Contrats en cours ===" : "=== Contrats de " + village.getName()
                + " (places de marchands : " + ContractRules.placesUsed(data, village.getId()) + "/"
                + village.getMerchantCapacity() + ") ===");
        int count = 0;
        for (Contract contract : data.getContracts()) {
            if (village == null || contract.involves(village.getId())) {
                lines.add("  " + contract.id() + ". " + describeContract(data, contract));
                count++;
            }
        }
        if (count == 0) {
            lines.add("  aucun");
        }
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return count;
    }

    private static int cancelContract(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerLevel level = context.getSource().getLevel();
        EconomyData data = EconomyData.get(level.getServer());
        int id = IntegerArgumentType.getInteger(context, "contractId");
        VillageEconomy by = villageByNumber(level, IntegerArgumentType.getInteger(context, "by")).economy();
        if (!ContractRules.cancel(data, id, by.getId())) {
            throw CONTRACT_REFUSED.create("pas de contrat " + id + " pour " + by.getName());
        }
        return reply(context, "Contrat " + id + " annulé par " + by.getName() + " (compte comme une rupture).");
    }

    // --- Relations and reputation (phase 3, step 6) ---

    private static String describeRelation(int value) {
        return (value > 0 ? "+" : "") + value + ", " + RelationRules.state(value).label();
    }

    private static int showRelations(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        EconomyData data = EconomyData.get(context.getSource().getServer());
        List<String> lines = new ArrayList<>();
        lines.add("=== Relations de " + economy.getName() + " : " + economy.getRelations().size() + " village(s) connu(s) ===");
        economy.getRelations().forEach((other, value) -> {
            String name = data.get(other).map(VillageEconomy::getName).orElse("?");
            lines.add("  - " + name + " [" + other.colonyId() + "] : " + describeRelation(value));
        });
        lines.add("Réputation des joueurs :" + (economy.getPlayerReputations().isEmpty() ? " aucune" : ""));
        var server = context.getSource().getServer();
        economy.getPlayerReputations().forEach((uuid, value) -> {
            ServerPlayer online = server.getPlayerList().getPlayer(uuid);
            lines.add("  - " + (online != null ? online.getGameProfile().getName() : uuid.toString()) + " : " + value);
        });
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return economy.getRelations().size();
    }

    private static VillageEconomy otherVillage(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        VillageEconomy other = villageByNumber(context.getSource().getLevel(),
                IntegerArgumentType.getInteger(context, "other")).economy();
        if (other.getId().equals(economy.getId())) {
            throw SAME_VILLAGE.create();
        }
        return other;
    }

    private static int changeRelation(CommandContext<CommandSourceStack> context, VillageEconomy economy, boolean add)
            throws CommandSyntaxException {
        VillageEconomy other = otherVillage(context, economy);
        int value = IntegerArgumentType.getInteger(context, "value");
        if (add) {
            RelationRules.meet(economy, other);
            RelationRules.change(economy, other, value);
        } else {
            RelationRules.set(economy, other, value);
        }
        return reply(context, economy.getName() + " / " + other.getName() + " : "
                + describeRelation(economy.getRelation(other.getId())));
    }

    private static int forgetRelation(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        VillageEconomy other = otherVillage(context, economy);
        RelationRules.forget(economy, other);
        return reply(context, economy.getName() + " et " + other.getName() + " ne se connaissent plus.");
    }

    private static int setReputation(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(context, "player");
        ReputationRules.set(economy, player.getUUID(), IntegerArgumentType.getInteger(context, "value"));
        return reply(context, "Réputation de " + player.getGameProfile().getName() + " auprès de " + economy.getName()
                + " : " + economy.getPlayerReputation(player.getUUID()));
    }

    // --- Well-being (phase 3, step 5) ---

    private static String describeGauges(Wellbeing wellbeing) {
        return "nourriture " + wellbeing.food() + ", logement " + wellbeing.housing() + ", santé et sécurité "
                + wellbeing.safety() + ", emploi " + wellbeing.employment() + ", salaires " + wellbeing.salary();
    }

    private static int showWellbeing(CommandContext<CommandSourceStack> context, VillageResolver resolver)
            throws CommandSyntaxException {
        Target target = resolver.resolve(context);
        VillageEconomy economy = target.economy();
        WellbeingRules.Input input;
        Wellbeing wellbeing;
        if (economy.getId().isVirtual()) { // virtual inhabitants (phase 4, step 0a)
            input = fr.terresliees.virtual.VirtualVillageRules.wellbeingInput(economy);
            wellbeing = WellbeingRules.compute(input);
            economy.setWellbeing(wellbeing);
        } else {
            IColony colony = requireColony(target);
            input = VillageService.wellbeingInput(colony, economy);
            wellbeing = VillageService.updateWellbeing(colony, economy);
        }
        List<String> lines = new ArrayList<>();
        lines.add("=== Bien-être de " + economy.getName() + " : " + wellbeing.score() + "/100 ===");
        lines.add(String.format(Locale.ROOT, "Nourriture : %d (satiété moyenne %.1f / 20)", wellbeing.food(),
                input.citizens() == 0 ? 0.0 : input.totalSaturation() / input.citizens()));
        lines.add("Logement : " + wellbeing.housing() + " (" + input.housed() + " logé(s) sur " + input.citizens() + ")");
        lines.add("Santé et sécurité : " + wellbeing.safety() + " (" + input.sick() + " malade(s), " + input.guards()
                + " garde(s) pour " + input.citizens() + " habitants, objectif "
                + Config.GUARDS_PER_HUNDRED_CITIZENS.getAsInt() + " pour 100)");
        lines.add("Emploi : " + wellbeing.employment() + " (" + input.employedAdults() + " adulte(s) avec un métier sur "
                + input.adults() + ")");
        lines.add("Salaires : " + wellbeing.salary() + " (" + input.salariesPaid() + " payés au dernier jour de paie pour "
                + input.adults() + " adulte(s))");
        context.getSource().sendSuccess(() -> Component.literal(String.join("\n", lines)), false);
        return wellbeing.score();
    }

    private static int setCitizenAge(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        int citizenId = IntegerArgumentType.getInteger(context, "citizenId");
        if (economy.getCitizenBirthDay(citizenId) == null) {
            throw UNKNOWN_CITIZEN.create(citizenId);
        }
        int years = IntegerArgumentType.getInteger(context, "years");
        economy.setCitizenBirthDay(citizenId, AgeRules.birthDayForAge(years, today(context)));
        String note = years < Config.ADULT_AGE.getAsInt()
                ? " (s'il est adulte pour MineColonies, il repassera à " + Config.ADULT_AGE.getAsInt() + " ans)" : "";
        return reply(context, "Habitant " + citizenId + " : " + years + " ans" + note);
    }

    private static int forceSuccession(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        String previous = economy.getGovernor().name();
        GovernorService.succeed(EconomyData.get(context.getSource().getServer()), economy, today(context),
                RandomSource.create(), "stepped down (debug command)", "retrait");
        return reply(context, previous + " laisse sa place. Successeur : " + describeGovernor(context, economy.getGovernor()));
    }

    private static int setGovernorAge(CommandContext<CommandSourceStack> context, VillageEconomy economy) {
        int years = IntegerArgumentType.getInteger(context, "years");
        economy.setGovernor(economy.getGovernor().withBirthDay(GovernorRules.birthDayForAge(years, today(context))));
        return reply(context, "Gouverneur : " + describeGovernor(context, economy.getGovernor()));
    }

    private static int renameGovernor(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        String name = StringArgumentType.getString(context, "governorName").trim();
        if (name.isEmpty()) {
            throw EMPTY_NAME.create();
        }
        economy.setGovernor(economy.getGovernor().withName(name));
        return reply(context, "Gouverneur : " + describeGovernor(context, economy.getGovernor()));
    }

    private static int setGovernorTrait(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        String name = StringArgumentType.getString(context, "trait");
        Trait trait;
        try {
            trait = Trait.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw UNKNOWN_TRAIT.create(name);
        }
        int value = IntegerArgumentType.getInteger(context, "value");
        economy.setGovernor(economy.getGovernor().withTrait(trait, value));
        return reply(context, trait.label() + " : " + value + " -> " + describeGovernor(context, economy.getGovernor()));
    }

    private static int setGovernorPriority(CommandContext<CommandSourceStack> context, VillageEconomy economy)
            throws CommandSyntaxException {
        String name = StringArgumentType.getString(context, "priority");
        Priority priority = Priority.fromName(name.toUpperCase(Locale.ROOT));
        if (priority == null) {
            throw UNKNOWN_PRIORITY.create(name);
        }
        economy.setGovernor(economy.getGovernor().withPriority(priority));
        return reply(context, "Gouverneur : " + describeGovernor(context, economy.getGovernor()));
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

    /**
     * Trade between two villages of the current dimension (debug), at a price given by hand or,
     * without a price, at the seller's export price (with its supply and demand).
     */
    private static int trade(CommandContext<CommandSourceStack> context, boolean priceGiven) throws CommandSyntaxException {
        ServerLevel level = context.getSource().getLevel();
        VillageEconomy seller = villageByNumber(level, IntegerArgumentType.getInteger(context, "seller")).economy();
        VillageEconomy buyer = villageByNumber(level, IntegerArgumentType.getInteger(context, "buyer")).economy();
        ResourceLocation resource = itemId(context);
        long amount = LongArgumentType.getLong(context, "amount");
        long unitPrice = priceGiven ? LongArgumentType.getLong(context, "unitPrice") : PriceRules.exportPrice(seller, resource);

        VillageTrade.Result result = VillageTrade.trade(seller, buyer, resource, amount, unitPrice);
        if (result != VillageTrade.Result.SUCCESS) {
            throw TRADE_FAILED.create(switch (result) {
                case SAME_VILLAGE -> "le vendeur et l'acheteur sont le même village";
                case INVALID_AMOUNT -> "quantité ou prix invalide";
                case NOT_ENOUGH_STOCK -> seller.getName() + " n'a que " + seller.getStock(resource) + " " + resource;
                case NOT_ENOUGH_MONEY -> buyer.getName() + " n'a que " + buyer.getTreasury() + " dans son trésor";
                case TOO_LARGE -> "montants trop grands";
                case EMBARGO -> "embargo ou conflit entre " + seller.getName() + " et " + buyer.getName();
                case SUCCESS -> "";
            });
        }
        return reply(context, String.format(Locale.ROOT,
                "%s vend %d %s à %s pour %d.%n  %s : trésor %d, stock %d%n  %s : trésor %d, stock %d",
                seller.getName(), amount, resource, buyer.getName(), amount * unitPrice,
                seller.getName(), seller.getTreasury(), seller.getStock(resource),
                buyer.getName(), buyer.getTreasury(), buyer.getStock(resource)));
    }

    // --- Test villages ---

    private static int createTestVillage(CommandContext<CommandSourceStack> context, String name) {
        ServerLevel level = context.getSource().getLevel();
        VillageEconomy economy = EconomyData.get(level.getServer()).createTestVillage(level.dimension(), name);
        int number = economy.getId().colonyId();
        return reply(context, "Village de test " + economy.getName() + " créé avec le numéro " + number
                + " (trésor " + economy.getTreasury() + "). Exemple : /terresliees village " + number + " info");
    }

    private static final DynamicCommandExceptionType UNKNOWN_PROFILE = new DynamicCommandExceptionType(
            name -> Component.literal("Profil inconnu : " + name + " (voir /terresliees virtual profiles)"));

    private static int createVirtualVillage(CommandContext<CommandSourceStack> context, String name)
            throws CommandSyntaxException {
        String profileName = StringArgumentType.getString(context, "profile");
        fr.terresliees.virtual.VirtualProfile profile = fr.terresliees.virtual.VirtualProfile.byName(profileName)
                .orElseThrow(() -> UNKNOWN_PROFILE.create(profileName));
        ServerLevel level = context.getSource().getLevel();
        VillageEconomy economy = fr.terresliees.virtual.VirtualVillageService.create(level, profile,
                IntegerArgumentType.getInteger(context, "x"), IntegerArgumentType.getInteger(context, "z"), name,
                level.getRandom());
        int number = economy.getId().colonyId();
        return reply(context, "Village virtuel " + economy.getName() + " (" + profile.name() + ") créé avec le numéro "
                + number + " en " + economy.getCenter().toShortString() + " : " + economy.getPopulation()
                + " habitants, comptoir niveau " + economy.getTradingPostLevel() + ", spécialité "
                + economy.getSpecialty() + ", " + economy.getRelations().size() + " village(s) connu(s). Exemple : "
                + "/terresliees village " + number + " info");
    }

    private static final SimpleCommandExceptionType ALREADY_GENERATED = new SimpleCommandExceptionType(Component.literal(
            "Les villages de départ de ce monde sont déjà générés (pour un essai de plus : virtual generate <x> <z>)."));
    private static final SimpleCommandExceptionType ALREADY_SEARCHING = new SimpleCommandExceptionType(
            Component.literal("Une recherche de sites est déjà en cours."));
    private static final SimpleCommandExceptionType NO_PLAYER_COLONY = new SimpleCommandExceptionType(
            Component.literal("Aucune colonie de joueur dans l'overworld : la génération l'attend."));

    /** Says whether a village could be founded at a position, and why not. */
    private static int checkSite(CommandContext<CommandSourceStack> context) {
        ServerLevel level = context.getSource().getLevel();
        fr.terresliees.virtual.SiteRules.Check check = fr.terresliees.virtual.SiteRules.check(
                fr.terresliees.virtual.StartingVillages.terrain(level), IntegerArgumentType.getInteger(context, "x"),
                IntegerArgumentType.getInteger(context, "z"), fr.terresliees.virtual.StartingVillages.occupied(level),
                fr.terresliees.virtual.StartingVillages.spacing());
        context.getSource().sendSuccess(() -> Component.literal("Site " + check.x() + ", " + check.z() + " : "
                + check.verdict().french()
                + (check.biome() == null ? "" : " ; biome " + check.biome().getRegisteredName())
                + (check.y() == 0 ? "" : ", sol à Y " + check.y() + ", dénivelé mesuré " + check.heightDifference())), false);
        return check.ok() ? 1 : 0;
    }

    /** Starts the generation now around the first player's colony (it starts by itself within a few seconds). */
    private static int generateStartingVillages(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var server = context.getSource().getServer();
        if (EconomyData.get(server).areStartingVillagesGenerated()) {
            throw ALREADY_GENERATED.create();
        }
        IColony colony = fr.terresliees.virtual.StartingVillages.firstPlayerColony(server);
        if (colony == null) {
            throw NO_PLAYER_COLONY.create();
        }
        return startSearch(context, server.overworld(), colony.getCenter(), VillageService.idOf(colony));
    }

    /** Debug: generates both rings around a position, even if the world already has its starting villages. */
    private static int generateAround(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        return startSearch(context, context.getSource().getLevel(), new BlockPos(IntegerArgumentType.getInteger(context, "x"),
                64, IntegerArgumentType.getInteger(context, "z")), null);
    }

    private static int startSearch(CommandContext<CommandSourceStack> context, ServerLevel level, BlockPos center,
                                   VillageId colony) throws CommandSyntaxException {
        if (fr.terresliees.virtual.StartingVillages.searching()) {
            throw ALREADY_SEARCHING.create();
        }
        fr.terresliees.virtual.StartingVillages.start(level, center, colony);
        return reply(context, "Recherche des sites lancée autour de " + center.getX() + ", " + center.getZ()
                + " (résultat dans quelques secondes : /terresliees virtual list).");
    }

    private static int listVirtualVillages(CommandContext<CommandSourceStack> context) {
        ServerLevel level = context.getSource().getLevel();
        List<String> lines = new ArrayList<>();
        EconomyData.get(level.getServer()).getAll().stream()
                .filter(economy -> economy.getId().isVirtual() && economy.getId().dimension().equals(level.dimension()))
                .forEach(economy -> lines.add("  " + economy.getId().colonyId() + " : " + economy.getName() + " ("
                        + economy.getVirtualProfile() + ", " + economy.getPopulation() + " hab.) en "
                        + (economy.getCenter() == null ? "?" : economy.getCenter().toShortString())
                        + (economy.getSiteBiome().isEmpty() ? "" : ", " + economy.getSiteBiome()
                        + (economy.getSiteClimate().isEmpty() ? "" : " (climat " + economy.getSiteClimate() + ")"))
                        + ", " + economy.getSpecialty() + ", " + economy.getRelations().size() + " village(s) connu(s)"
                        + ", trésor " + economy.getTreasury()));
        String state = fr.terresliees.virtual.StartingVillages.searching() ? "recherche en cours"
                : EconomyData.get(level.getServer()).areStartingVillagesGenerated() ? "faite"
                : fr.terresliees.virtual.StartingVillages.anyRing() ? "en attente d'une colonie de joueur" : "désactivée";
        String header = "=== Villages virtuels de cette dimension : " + lines.size() + " (génération : " + state + ") ===";
        context.getSource().sendSuccess(() -> Component.literal(header
                + (lines.isEmpty() ? "" : "\n" + String.join("\n", lines))), false);
        return lines.size();
    }

    private static int listVirtualProfiles(CommandContext<CommandSourceStack> context) {
        List<String> lines = new ArrayList<>();
        for (fr.terresliees.virtual.VirtualProfile profile : fr.terresliees.virtual.VirtualProfile.all()) {
            List<String> jobs = new ArrayList<>();
            profile.jobs().forEach((job, count) -> jobs.add(job.getPath() + " x" + count));
            lines.add("  " + profile.name() + " : " + profile.minPopulation() + "-" + profile.maxPopulation()
                    + " habitants, comptoir " + profile.minTradingPost() + "-" + profile.maxTradingPost()
                    + ", trésor " + profile.treasury() + " ; " + String.join(", ", jobs));
        }
        context.getSource().sendSuccess(() -> Component.literal("=== Profils de villages virtuels ===\n"
                + String.join("\n", lines)), false);
        return lines.size();
    }

    private static int listTestVillages(CommandContext<CommandSourceStack> context) {
        ServerLevel level = context.getSource().getLevel();
        List<String> lines = new ArrayList<>();
        EconomyData.get(level.getServer()).getAll().stream()
                .filter(economy -> economy.getId().isTest() && economy.getId().dimension().equals(level.dimension()))
                .forEach(economy -> lines.add("  " + economy.getId().colonyId() + " : " + economy.getName()
                        + " (trésor " + economy.getTreasury() + ")"));
        String header = "=== Villages de test de cette dimension : " + lines.size() + " ===";
        context.getSource().sendSuccess(() -> Component.literal(header
                + (lines.isEmpty() ? "" : "\n" + String.join("\n", lines))), false);
        return lines.size();
    }

    private static int removeTestVillage(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerLevel level = context.getSource().getLevel();
        VillageEconomy economy = villageByNumber(level, IntegerArgumentType.getInteger(context, "villageId")).economy();
        EconomyData.get(level.getServer()).remove(economy.getId());
        return reply(context, "Village de test " + economy.getName() + " supprimé.");
    }

    /** Shows the base value of an item and which config entry gives it. */
    private static int showValue(CommandContext<CommandSourceStack> context) {
        ResourceLocation resource = itemId(context);
        ValueRules.Value value = ValueRules.describeValue(resource);
        context.getSource().sendSuccess(() -> Component.literal(
                "Valeur de base de " + resource + " : " + value.value() + " (" + value.source() + ")"
                        + "\n  prix intérieur : " + PriceRules.domesticPrice(resource)
                        + ", prix d'export : " + PriceRules.exportPrice(resource)), false);
        return (int) Math.min(value.value(), Integer.MAX_VALUE);
    }

    // --- Seasons ---

    private static final int FORCED_SEASON_DAYS = 24;

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> forceSeason(String name,
            fr.terresliees.season.YearSeason season) {
        return Commands.literal(name)
                .executes(context -> forceSeason(context, season, 1))
                .then(Commands.argument("day", IntegerArgumentType.integer(1, FORCED_SEASON_DAYS))
                        .executes(context -> forceSeason(context, season, IntegerArgumentType.getInteger(context, "day"))));
    }

    /** Tests: pretends it is this day of the season, until it is cleared or the server stops (the world is unchanged). */
    private static int forceSeason(CommandContext<CommandSourceStack> context, fr.terresliees.season.YearSeason season, int day) {
        fr.terresliees.season.SeasonService.force(new fr.terresliees.season.SeasonState(season, day - 1, FORCED_SEASON_DAYS));
        return showSeason(context);
    }

    private static int clearSeason(CommandContext<CommandSourceStack> context) {
        fr.terresliees.season.SeasonService.force(null);
        return showSeason(context);
    }

    private static int showSeason(CommandContext<CommandSourceStack> context) {
        return reply(context, "Saison : " + describeSeason(context) + " (les villages en tiennent compte à leur prochain jour d'économie).");
    }

    private static String describeSeason(CommandContext<CommandSourceStack> context) {
        fr.terresliees.season.SeasonState state = fr.terresliees.season.SeasonService.current(context.getSource().getServer());
        if (state == null) {
            return !Config.SEASONS_ENABLED.getAsBoolean() ? "aucune (désactivées dans la config)"
                    : fr.terresliees.season.SeasonService.isModLoaded() ? "aucune (Serene Seasons illisible, voir les logs)"
                    : "aucune (Serene Seasons n'est pas installé)";
        }
        return state.season().french() + ", jour " + (state.day() + 1) + "/" + state.daysLength()
                + (fr.terresliees.season.SeasonService.isForced() ? ", forcée par commande" : "");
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
