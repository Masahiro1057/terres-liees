package fr.terresliees;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import fr.terresliees.economy.Specialty;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

// An example config class. This is not required, but it's a good idea to have one to keep your config organized.
// Demonstrates how to use Neo's config APIs
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue LOG_DIRT_BLOCK = BUILDER
            .comment("Whether to log the dirt block on common setup")
            .define("logDirtBlock", true);

    public static final ModConfigSpec.IntValue MAGIC_NUMBER = BUILDER
            .comment("A magic number")
            .defineInRange("magicNumber", 42, 0, Integer.MAX_VALUE);

    public static final ModConfigSpec.ConfigValue<String> MAGIC_NUMBER_INTRODUCTION = BUILDER
            .comment("What you want the introduction message to be for the magic number")
            .define("magicNumberIntroduction", "The magic number is... ");

    // a list of strings that are treated as resource locations for items
    public static final ModConfigSpec.ConfigValue<List<? extends String>> ITEM_STRINGS = BUILDER
            .comment("A list of items to log on common setup.")
            .defineListAllowEmpty("items", List.of("minecraft:iron_ingot"), () -> "", Config::validateItemName);

    // --- Resource analysis (phase 2, step 3) ---

    static {
        BUILDER.comment("How a new village analyses the land around it to find its natural resources.",
                "The analysis runs once, when the village is created, and only reads chunks that are already loaded.")
                .push("resourceAnalysis");
    }

    public static final ModConfigSpec.IntValue SCAN_RADIUS = BUILDER
            .comment("Radius, in blocks, of the area analysed around the colony center.")
            .defineInRange("scanRadius", 48, 16, 128);

    public static final ModConfigSpec.IntValue SCAN_STEP = BUILDER
            .comment("One column of blocks is analysed every N blocks (higher = faster but less precise).")
            .defineInRange("scanStep", 4, 1, 16);

    public static final ModConfigSpec.IntValue SCAN_DEPTH = BUILDER
            .comment("How many blocks below the surface each column is analysed.")
            .defineInRange("scanDepth", 64, 8, 256);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> RESOURCE_BLOCK_TAGS = BUILDER
            .comment("Block tags that count as natural resources. A block found in one of these tags",
                    "gives the village the matching item as a resource. Tags work with blocks from any mod.")
            .defineListAllowEmpty("resourceBlockTags",
                    List.of("minecraft:logs", "c:ores", "c:sands", "c:gravels"),
                    () -> "", Config::isResourceLocation);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> BIOME_RESOURCES = BUILDER
            .comment("Resources given by biomes, as \"biome_tag=item\". The more of the area is covered by",
                    "a biome with this tag, the more abundant the resource. Works with biomes from any mod.")
            .defineListAllowEmpty("biomeResources",
                    List.of("c:is_ocean=minecraft:cod", "c:is_river=minecraft:salmon",
                            "c:is_plains=minecraft:wheat", "c:is_plains=minecraft:potato", "c:is_plains=minecraft:carrot",
                            "c:is_forest=minecraft:wheat", "c:is_forest=minecraft:carrot",
                            "c:is_taiga=minecraft:potato", "c:is_taiga=minecraft:beetroot",
                            "c:is_savanna=minecraft:wheat", "c:is_savanna=minecraft:beetroot"),
                    () -> "", Config::isBiomeResource);

    public static final ModConfigSpec.IntValue MIN_ABUNDANCE = BUILDER
            .comment("Resources less abundant than this (estimated number of blocks) are ignored.")
            .defineInRange("minAbundance", 16, 1, Integer.MAX_VALUE);

    static {
        BUILDER.pop();
    }

    // --- Specialties and levels (phase 2, step 4) ---

    static {
        BUILDER.comment("How a village's specialty is chosen from its natural resources, and how it gains levels.")
                .push("specialties");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> SPECIALTY_RESOURCES = BUILDER
            .comment("Which natural resources count for which specialty, as \"SPECIALTY=item_tag\".",
                    "Specialties: " + specialtyNames() + ". Item tags work with items from any mod.")
            .defineListAllowEmpty("specialtyResources",
                    List.of("WOOD=minecraft:logs", "ORE=c:ores", "FISHING=c:foods/raw_fish",
                            "CONSTRUCTION=c:sands", "CONSTRUCTION=c:gravels", "CONSTRUCTION=c:cobblestones",
                            "CONSTRUCTION=c:sandstone/blocks", "FARMING=c:crops", "FARMING=terresliees:farm_goods"),
                    () -> "", Config::isSpecialtyResource);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> SPECIALTY_WEIGHTS = BUILDER
            .comment("Multiplier applied to the abundance of each specialty's resources before comparing them,",
                    "as \"SPECIALTY=weight\". Fish is counted by water area (large numbers) and ores are rare,",
                    "so weights keep one specialty from always winning. Missing specialties have a weight of 1.")
            .defineListAllowEmpty("specialtyWeights",
                    List.of("WOOD=1.0", "ORE=4.0", "FISHING=0.25", "CONSTRUCTION=0.5", "FARMING=0.25"),
                    () -> "", Config::isSpecialtyWeight);

    public static final ModConfigSpec.IntValue LEVEL_2_CITIZENS = BUILDER
            .comment("Citizens a colony needs for its village to reach level 2 (crafted items).")
            .defineInRange("level2Citizens", 10, 1, 1000);

    public static final ModConfigSpec.IntValue LEVEL_3_CITIZENS = BUILDER
            .comment("Citizens a colony needs for its village to reach level 3 (enchanted books and advanced items).",
                    "Should be higher than level2Citizens.")
            .defineInRange("level3Citizens", 25, 1, 1000);

    static {
        BUILDER.pop();
    }

    // --- Money (phase 2, step 6) ---

    static {
        BUILDER.comment("Virtual money of villages. Between villages, money is only a number in each treasury.")
                .push("money");
    }

    public static final ModConfigSpec.LongValue STARTING_TREASURY = BUILDER
            .comment("Money in the treasury of a newly created village.")
            .defineInRange("startingTreasury", 1000L, 0L, Long.MAX_VALUE / 2);

    public static final ModConfigSpec.IntValue TAX_RATE_PERCENT = BUILDER
            .comment("Taxes: percentage of the village's daily GDP paid into its treasury every day (rounded down).")
            .defineInRange("taxRatePercent", 5, 0, 100);

    static {
        BUILDER.pop();
    }

    // --- Prices (phase 2, step 9) ---

    static {
        BUILDER.comment("Prices, as a percentage of the resource's base value (values.baseValues). The treasury buys",
                "its producers' goods at the domestic price and sells to other villages at the export price:",
                "the difference is the treasury's margin.").push("prices");
    }

    public static final ModConfigSpec.IntValue DOMESTIC_PRICE_PERCENT = BUILDER
            .comment("Price at which the treasury buys its own producers' goods (rounded down).")
            .defineInRange("domesticPricePercent", 80, 1, 1000);

    public static final ModConfigSpec.IntValue MIN_DOMESTIC_PRICE_PERCENT = BUILDER
            .comment("The domestic price never goes below this (rounded up), and never below 1 for a resource",
                    "that has a value.")
            .defineInRange("minDomesticPricePercent", 50, 0, 1000);

    public static final ModConfigSpec.IntValue EXPORT_PRICE_PERCENT = BUILDER
            .comment("Price at which the village sells to other villages (rounded down). Never below the domestic price.")
            .defineInRange("exportPricePercent", 120, 1, 1000);

    static {
        BUILDER.pop();
    }

    // --- Market: supply and demand (phase 2, step 10) ---

    static {
        BUILDER.comment("Supply and demand: each village's prices go up when its stock of a resource is low compared",
                "with how much it sells, and down when the stock piles up. Applies to export and domestic prices",
                "(the domestic price never goes below prices.minDomesticPricePercent).").push("market");
    }

    public static final ModConfigSpec.IntValue DEMAND_SMOOTHING_DAYS = BUILDER
            .comment("The demand is the average of daily sales, smoothed over about this many days.")
            .defineInRange("demandSmoothingDays", 5, 1, 100);

    public static final ModConfigSpec.IntValue REFERENCE_STOCK_DAYS = BUILDER
            .comment("Reference stock: this many days of demand. At the reference stock, prices are normal.")
            .defineInRange("referenceStockDays", 7, 1, 365);

    public static final ModConfigSpec.LongValue MIN_REFERENCE_STOCK = BUILDER
            .comment("Reference stock of a resource that sells little or nothing.")
            .defineInRange("minReferenceStock", 64L, 1L, 1_000_000L);

    public static final ModConfigSpec.IntValue MAX_PRICE_PERCENT = BUILDER
            .comment("Price multiplier, in percent, when the stock is empty.")
            .defineInRange("maxPricePercent", 150, 100, 1000);

    public static final ModConfigSpec.IntValue MIN_PRICE_PERCENT = BUILDER
            .comment("Lowest price multiplier, in percent, when the stock piles up.")
            .defineInRange("minPricePercent", 50, 1, 100);

    public static final ModConfigSpec.IntValue GLUT_STOCK_RATIO = BUILDER
            .comment("The lowest multiplier is reached when the stock is this many times the reference stock.")
            .defineInRange("glutStockRatio", 3, 2, 100);

    static {
        BUILDER.pop();
    }

    // --- Salaries (phase 2, step 8) ---

    static {
        BUILDER.comment("Daily salaries: the treasury pays each working citizen into a virtual wallet. The citizen",
                "pays rent and food back to the treasury, spends part of the rest in the village (also back to the",
                "treasury) and saves the remainder. Money is never lost.").push("salaries");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> JOB_SALARIES = BUILDER
            .comment("Base daily salary by job, as \"job_id=amount\". Citizens without a job and children earn nothing.")
            .defineListAllowEmpty("jobSalaries",
                    List.of("minecolonies:lumberjack=10", "minecolonies:fisherman=10", "minecolonies:quarrier=12",
                            "minecolonies:miner=14", "minecolonies:builder=14"),
                    () -> "", Config::isJobAmount);

    public static final ModConfigSpec.LongValue MIN_PRODUCER_INCOME = BUILDER
            .comment("Minimum daily income of a producer (lumberjack, miner...), who is otherwise paid for its",
                    "production. Also paid to a producer who produced nothing (no tool, starving).")
            .defineInRange("minProducerIncome", 8L, 0L, 1_000_000L);

    public static final ModConfigSpec.LongValue DEFAULT_SALARY = BUILDER
            .comment("Base daily salary of a job that is not listed in jobSalaries.")
            .defineInRange("defaultSalary", 10L, 0L, 1_000_000L);

    public static final ModConfigSpec.IntValue EXPERIENCE_BONUS_PERCENT = BUILDER
            .comment("Salary bonus, in percent, per level of the citizen's best MineColonies skill (rounded down).")
            .defineInRange("experienceBonusPercent", 1, 0, 100);

    public static final ModConfigSpec.LongValue RENT_PER_DAY = BUILDER
            .comment("Daily rent paid to the treasury by a citizen who has a home.")
            .defineInRange("rentPerDay", 3L, 0L, 1_000_000L);

    public static final ModConfigSpec.LongValue FOOD_PER_DAY = BUILDER
            .comment("Daily food cost paid to the treasury by every adult citizen.")
            .defineInRange("foodPerDay", 4L, 0L, 1_000_000L);

    public static final ModConfigSpec.IntValue SPENDING_PERCENT = BUILDER
            .comment("Percentage of the money left in a citizen's wallet (after rent and food) spent in the village",
                    "each day. The rest is saved.")
            .defineInRange("spendingPercent", 50, 0, 100);

    static {
        BUILDER.pop();
    }

    // --- Values (phase 2, step 7) ---

    static {
        BUILDER.comment("Base value of resources, in virtual money. Used for the GDP, and later as the starting",
                "point of prices.").push("values");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> BASE_VALUES = BUILDER
            .comment("Base value per unit, as \"item=value\" or \"#item_tag=value\". An exact item wins; otherwise",
                    "the FIRST matching tag of the list is used, so put precise tags (#c:ores/diamond) before",
                    "general ones (#c:ores). Tags work with items from any mod.")
            .defineListAllowEmpty("baseValues",
                    List.of("#c:ores/diamond=50", "#c:ores/emerald=40", "#c:ores/gold=12", "#c:ores/iron=8",
                            "#c:ores/lapis=8", "#c:ores/redstone=6", "#c:ores/quartz=6", "#c:ores/copper=4",
                            "#c:ores/coal=4", "#c:ores=5", "#minecraft:logs=2", "#c:foods/raw_fish=3",
                            "#c:sands=1", "#c:gravels=1",
                            "#c:crops/wheat=1", "#c:crops=2", "#c:foods/bread=4", "#c:foods/cooked_fish=5",
                            "#c:foods/raw_meat=4", "#c:foods/cooked_meat=6",
                            "minecraft:baked_potato=3", "minecraft:iron_pickaxe=27", "minecraft:iron_axe=27",
                            "minecraft:iron_shovel=11", "minecraft:iron_hoe=19"),
                    () -> "", Config::isBaseValue);

    public static final ModConfigSpec.LongValue DEFAULT_VALUE = BUILDER
            .comment("Value of a resource that matches no entry of baseValues.")
            .defineInRange("defaultValue", 1L, 0L, 1_000_000L);

    static {
        BUILDER.pop();
    }

    // --- Production (phase 2, step 5) ---

    static {
        BUILDER.comment("Daily production of villages: once per Minecraft day, every worker of a producing job",
                "adds resources to the village stock, taken from the village's natural resources.")
                .push("production");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> JOB_SPECIALTIES = BUILDER
            .comment("Which MineColonies jobs produce which specialty's resources, as \"job_id=SPECIALTY\".",
                    "A worker only produces natural resources of the village that belong to this specialty",
                    "(see specialties.specialtyResources).")
            .defineListAllowEmpty("jobSpecialties",
                    List.of("minecolonies:lumberjack=WOOD", "minecolonies:miner=ORE",
                            "minecolonies:fisherman=FISHING", "minecolonies:quarrier=CONSTRUCTION",
                            "minecolonies:farmer=FARMING"),
                    () -> "", Config::isJobSpecialty);

    public static final ModConfigSpec.IntValue UNITS_PER_WORKER_PER_DAY = BUILDER
            .comment("Resources produced by one worker in one Minecraft day.")
            .defineInRange("unitsPerWorkerPerDay", 16, 0, 10000);

    public static final ModConfigSpec.IntValue LEVEL_BONUS_PERCENT = BUILDER
            .comment("Production bonus of a worker for each level of its workplace above 1 (phase 3, step 9b).")
            .defineInRange("levelBonusPercent", 25, 0, 1000);

    public static final ModConfigSpec.IntValue MAX_CATCH_UP_DAYS = BUILDER
            .comment("When several days pass at once (for example /time add), at most this many days of production",
                    "are counted.")
            .defineInRange("maxCatchUpDays", 7, 1, 365);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> JOB_TOOLS = BUILDER
            .comment("Tool a worker needs in its inventory to produce, as \"job_id=item_tag\".",
                    "Without it, the worker produces nothing. Jobs not listed here need no tool.")
            .defineListAllowEmpty("jobTools",
                    List.of("minecolonies:lumberjack=minecraft:axes", "minecolonies:miner=minecraft:pickaxes",
                            "minecolonies:fisherman=c:tools/fishing_rod", "minecolonies:quarrier=minecraft:pickaxes",
                            "minecolonies:farmer=minecraft:hoes"),
                    () -> "", Config::isJobTool);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> TOOL_TIER_MULTIPLIERS = BUILDER
            .comment("Production multiplier by tool quality, as \"tier_block_tag=multiplier\". The quality of a tool",
                    "is recognised by its tier's \"incorrect for\" block tag, which tools from other mods also use.",
                    "Tools without a tier (fishing rods) or with an unlisted tier have a multiplier of 1.")
            .defineListAllowEmpty("toolTierMultipliers",
                    List.of("minecraft:incorrect_for_wooden_tool=0.75", "minecraft:incorrect_for_gold_tool=0.75",
                            "minecraft:incorrect_for_stone_tool=1.0", "minecraft:incorrect_for_iron_tool=1.25",
                            "minecraft:incorrect_for_diamond_tool=1.5", "minecraft:incorrect_for_netherite_tool=1.5"),
                    () -> "", Config::isTagMultiplier);

    public static final ModConfigSpec.DoubleValue WELL_FED_SATURATION = BUILDER
            .comment("MineColonies saturation (0 to 20) from which a worker is well fed and produces 100%.",
                    "Below it, production goes down in proportion to saturation; at 0 the worker produces nothing.")
            .defineInRange("wellFedSaturation", 10.0, 0.1, 20.0);

    public static final ModConfigSpec.DoubleValue HUNGRY_MIN_FACTOR = BUILDER
            .comment("Lowest production factor of a hungry worker who still has some saturation (0.25 = 25%).")
            .defineInRange("hungryMinFactor", 0.25, 0.0, 1.0);

    static {
        BUILDER.pop();
    }

    // --- Crafting (before phase 3, step 9c) ---

    static {
        BUILDER.comment("Craftsmen turn raw materials of the virtual stock into goods, really using up the inputs.")
                .push("crafting");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> CRAFTING_RECIPES = BUILDER
            .comment("Recipes as \"job_id=input*n+input*n>output*n@cap\": inputs are items or #item_tags (*n: units, 1 if",
                    "left out); output an item. A worker of the job makes the recipe only while the village holds less",
                    "than cap units of the output (no cap: always). Each worker goes through its job's recipes in turn.")
            .defineListAllowEmpty("recipes", List.of(
                    "minecolonies:blacksmith=#c:ores/iron*3+#minecraft:logs>minecraft:iron_pickaxe@8",
                    "minecolonies:blacksmith=#c:ores/iron*3+#minecraft:logs>minecraft:iron_axe@8",
                    "minecolonies:blacksmith=#c:ores/iron+#minecraft:logs>minecraft:iron_shovel@8",
                    "minecolonies:blacksmith=#c:ores/iron*2+#minecraft:logs>minecraft:iron_hoe@8",
                    "minecolonies:cook=minecraft:cod>minecraft:cooked_cod@64",
                    "minecolonies:cook=minecraft:salmon>minecraft:cooked_salmon@64",
                    "minecolonies:cook=minecraft:potato>minecraft:baked_potato@64",
                    "minecolonies:cook=#c:crops/wheat*3>minecraft:bread@64",
                    "minecolonies:baker=#c:crops/wheat*3>minecraft:bread@64",
                    "minecolonies:sawmill=#minecraft:logs>minecraft:oak_planks*4@128",
                    "minecolonies:cowboy=#c:crops/wheat*4>minecraft:beef*2@64"),
                    () -> "", Config::isRecipe);

    public static final ModConfigSpec.IntValue CRAFTS_PER_WORKER_PER_DAY = BUILDER
            .comment("Recipes one craftsman makes in a day, times its food, age and workplace level factors (rounded down).")
            .defineInRange("craftsPerWorkerPerDay", 8, 0, 10000);

    static {
        BUILDER.pop();
    }

    // --- Trading post (phase 2, step 11) ---

    static {
        BUILDER.comment("Trading post: the Terres Liees building where players trade with the village.").push("tradingPost");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends Integer>> MERCHANTS_PER_LEVEL = BUILDER
            .comment("Number of merchants the trading post can host, for building levels 1, 2, 3, 4 and 5.",
                    "Missing levels use the last value. Merchants themselves come in phases 3 and 4.")
            .defineList("merchantsPerLevel", List.of(1, 2, 4, 6, 8), () -> 1,
                    value -> value instanceof Integer number && number >= 0 && number <= 1000);

    public static final ModConfigSpec.IntValue EMERALD_VALUE = BUILDER
            .comment("Exchange rate: one emerald is worth this much treasury money. Players pay and are paid in emeralds;",
                    "what does not make a whole emerald stays as the player's credit at that village's trading post.")
            .defineInRange("emeraldValue", 10, 1, 1_000_000);

    public static final ModConfigSpec.IntValue LOT_SIZE = BUILDER
            .comment("Players trade by lots of this many units. Each lot is priced with the stock left by the previous",
                    "lots: each lot bought costs a bit more, each lot sold earns a bit less.")
            .defineInRange("lotSize", 5, 1, 64);

    public static final ModConfigSpec.IntValue RESERVE_PERCENT = BUILDER
            .comment("Percentage of its stock of each resource that the village always keeps (never sold to players).")
            .defineInRange("reservePercent", 10, 0, 100);

    public static final ModConfigSpec.IntValue MAX_DAILY_PURCHASE_PERCENT = BUILDER
            .comment("Each player can buy at most this percentage of a village's stock of a resource per game day.")
            .defineInRange("maxDailyPurchasePercent", 25, 0, 100);

    public static final ModConfigSpec.IntValue MIN_TREASURY_PERCENT = BUILDER
            .comment("The village only buys from players while its treasury stays at or above this percentage of what",
                    "it was at the start of the day.")
            .defineInRange("minTreasuryPercent", 50, 0, 100);

    public static final ModConfigSpec.IntValue MAX_UNITS_PER_TRADE = BUILDER
            .comment("Most units of a resource a player can buy or sell in one trade (they can trade again).")
            .defineInRange("maxUnitsPerTrade", 640, 1, 100_000);

    public static final ModConfigSpec.IntValue MAX_TRADE_DISTANCE = BUILDER
            .comment("Players must stand within this many blocks of the trading post hut to trade.")
            .defineInRange("maxTradeDistance", 8, 1, 64);

    static {
        BUILDER.pop();
    }

    // --- Governors (phase 3, step 1) ---

    static {
        BUILDER.comment("Governors: each village has one, drawn at random when the village is created.").push("governors");
    }

    public static final ModConfigSpec.IntValue GOVERNOR_START_AGE_MIN = BUILDER
            .comment("Youngest age (in years) of a new governor, at the village's creation or as a successor.")
            .defineInRange("startAgeMin", 25, 0, 200);

    public static final ModConfigSpec.IntValue GOVERNOR_START_AGE_MAX = BUILDER
            .comment("Oldest age (in years) of a new governor.")
            .defineInRange("startAgeMax", 45, 0, 200);

    public static final ModConfigSpec.IntValue GOVERNOR_SUCCESSION_TRAIT_VARIATION = BUILDER
            .comment("A successor inherits each trait of the dead governor, plus or minus a random change up to this value.")
            .defineInRange("successionTraitVariation", 15, 0, 100);

    public static final ModConfigSpec.IntValue GOVERNOR_TRAIT_MIN = BUILDER
            .comment("Lowest value of a governor's traits (ambition, prudence, generosity, aggressiveness) when drawn.")
            .defineInRange("traitMin", 0, 0, 100);

    public static final ModConfigSpec.IntValue GOVERNOR_TRAIT_MAX = BUILDER
            .comment("Highest value of a governor's traits when drawn.")
            .defineInRange("traitMax", 100, 0, 100);

    public static final ModConfigSpec.IntValue GOVERNOR_PRIORITY_RANDOMNESS = BUILDER
            .comment("The priority follows the matching trait (wealth: ambition, power: aggressiveness, knowledge:",
                    "prudence, well-being: generosity) plus a random bonus from 0 to this value. 0: always the highest trait.")
            .defineInRange("priorityRandomness", 30, 0, 100);

    public static final ModConfigSpec.IntValue GOVERNOR_CAUTIOUS_MIN_PRUDENCE = BUILDER
            .comment("A governor is cautious if its prudence is at least this, and at least its ambition.")
            .defineInRange("cautiousMinPrudence", 60, 0, 100);

    public static final ModConfigSpec.IntValue GOVERNOR_OPPORTUNIST_MIN_AMBITION = BUILDER
            .comment("Otherwise it is an opportunist if its ambition is at least this...")
            .defineInRange("opportunistMinAmbition", 60, 0, 100);

    public static final ModConfigSpec.IntValue GOVERNOR_OPPORTUNIST_MAX_GENEROSITY = BUILDER
            .comment("...and its generosity below this. Otherwise it is loyal.")
            .defineInRange("opportunistMaxGenerosity", 50, 0, 101);

    static {
        BUILDER.pop();
    }

    // --- Aging (phase 3, step 2; used by governors, and by villagers from step 3) ---

    static {
        BUILDER.comment("Calendar and old age.").push("aging");
    }

    public static final ModConfigSpec.IntValue DAYS_PER_YEAR = BUILDER
            .comment("Economy days in one year of age. The mod's calendar moves on by one day at each economy day",
                    "(each Minecraft day, and each /terresliees runday). Changing it changes every age.")
            .defineInRange("daysPerYear", 10, 1, 1000);

    public static final ModConfigSpec.IntValue OLD_AGE_START = BUILDER
            .comment("Age (in years) from which one can die of old age.")
            .defineInRange("oldAgeStart", 60, 0, 1000);

    public static final ModConfigSpec.IntValue DEATH_CHANCE_AT_OLD_AGE = BUILDER
            .comment("Chance of dying of old age each day at oldAgeStart, in ten-thousandths (100 = 1%).",
                    "With the defaults (25 and 10, 10 days per year), the average age at death is about 70.")
            .defineInRange("deathChanceAtOldAge", 25, 0, 10000);

    public static final ModConfigSpec.IntValue DEATH_CHANCE_INCREASE_PER_YEAR = BUILDER
            .comment("Added to that daily chance for each year past oldAgeStart, in ten-thousandths (10 = 0.1%).")
            .defineInRange("deathChanceIncreasePerYear", 10, 0, 10000);

    public static final ModConfigSpec.IntValue ADULT_AGE = BUILDER
            .comment("Age (in years) of a villager when MineColonies makes it grow up (MineColonies decides when).")
            .defineInRange("adultAge", 18, 1, 1000);

    public static final ModConfigSpec.IntValue NEW_ADULT_AGE_MIN = BUILDER
            .comment("Youngest age (in years) of a villager who arrives as an adult (or was already there before ages existed).")
            .defineInRange("newAdultAgeMin", 18, 0, 1000);

    public static final ModConfigSpec.IntValue NEW_ADULT_AGE_MAX = BUILDER
            .comment("Oldest age (in years) of a villager who arrives as an adult.")
            .defineInRange("newAdultAgeMax", 40, 0, 1000);

    public static final ModConfigSpec.IntValue ELDER_PRODUCTION_PERCENT = BUILDER
            .comment("Villagers are elders from oldAgeStart. An elder producer makes this percentage of a normal production.")
            .defineInRange("elderProductionPercent", 70, 0, 100);

    public static final ModConfigSpec.BooleanValue IMMORTALITY = BUILDER
            .comment("If true, no one dies of old age (neither governors nor villagers).")
            .define("immortality", false);

    public static final ModConfigSpec.BooleanValue VILLAGERS_DIE_OF_OLD_AGE = BUILDER
            .comment("If false, villagers never die of old age (governors still do, unless immortality is true).",
                    "When true, a villager who dies of old age is removed from its MineColonies colony.")
            .define("villagersDieOfOldAge", true);

    static {
        BUILDER.pop();
    }

    // --- Well-being (phase 3, step 5) ---

    static {
        BUILDER.comment("Well-being of a village, 0 to 100, from five gauges computed each day after the pay day.",
                "The score is the weighted average of the gauges.").push("wellbeing");
    }

    public static final ModConfigSpec.IntValue WELLBEING_WEIGHT_FOOD = BUILDER
            .comment("Weight of the food gauge (average saturation of the citizens, full at production.wellFedSaturation).")
            .defineInRange("weightFood", 20, 0, 1000);

    public static final ModConfigSpec.IntValue WELLBEING_WEIGHT_HOUSING = BUILDER
            .comment("Weight of the housing gauge (share of citizens who have a home).")
            .defineInRange("weightHousing", 20, 0, 1000);

    public static final ModConfigSpec.IntValue WELLBEING_WEIGHT_SAFETY = BUILDER
            .comment("Weight of the health and safety gauge (average of: share of citizens not sick, and guards compared",
                    "with guardsPerHundredCitizens).")
            .defineInRange("weightSafety", 20, 0, 1000);

    public static final ModConfigSpec.IntValue WELLBEING_WEIGHT_EMPLOYMENT = BUILDER
            .comment("Weight of the employment gauge (share of adults who have a job).")
            .defineInRange("weightEmployment", 20, 0, 1000);

    public static final ModConfigSpec.IntValue WELLBEING_WEIGHT_SALARY = BUILDER
            .comment("Weight of the salary gauge (last day's average pay per adult compared with rent + food).")
            .defineInRange("weightSalary", 20, 0, 1000);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> GUARD_JOBS = BUILDER
            .comment("MineColonies jobs that count as guards for the safety gauge.")
            .defineListAllowEmpty("guardJobs", List.of("minecolonies:knight", "minecolonies:ranger", "minecolonies:druid"),
                    () -> "", Config::isResourceLocation);

    public static final ModConfigSpec.IntValue GUARDS_PER_HUNDRED_CITIZENS = BUILDER
            .comment("Guards per 100 citizens for full protection (0: protection always full).")
            .defineInRange("guardsPerHundredCitizens", 10, 0, 100);

    public static final ModConfigSpec.IntValue SALARY_COMFORT_PERCENT = BUILDER
            .comment("The salary gauge is full when the average pay per adult reaches this percentage of",
                    "salaries.rentPerDay + salaries.foodPerDay.")
            .defineInRange("salaryComfortPercent", 200, 1, 10000);

    static {
        BUILDER.pop();
    }

    // --- Relations and reputation (phase 3, step 6) ---

    static {
        BUILDER.comment("Relations between villages: one gauge from -100 to +100 per pair of villages that know each other.")
                .push("relations");
    }

    public static final ModConfigSpec.IntValue RELATION_ALLY_THRESHOLD = BUILDER
            .comment("Allies from this value up.")
            .defineInRange("allyThreshold", 50, -100, 100);

    public static final ModConfigSpec.IntValue RELATION_TENSE_THRESHOLD = BUILDER
            .comment("Tense at this value or below (and above the embargo threshold). Neutral between tense and ally.")
            .defineInRange("tenseThreshold", -20, -100, 100);

    public static final ModConfigSpec.IntValue RELATION_EMBARGO_THRESHOLD = BUILDER
            .comment("Embargo at this value or below: no trade between the two villages.")
            .defineInRange("embargoThreshold", -50, -100, 100);

    public static final ModConfigSpec.IntValue RELATION_CONFLICT_THRESHOLD = BUILDER
            .comment("Conflict at this value or below: no trade either.")
            .defineInRange("conflictThreshold", -80, -100, 100);

    public static final ModConfigSpec.IntValue RELATION_DECAY_PER_DAY = BUILDER
            .comment("Every decayIntervalDays days, every gauge moves back towards 0 (neutral) by this much.")
            .defineInRange("decayPerDay", 1, 0, 200);

    public static final ModConfigSpec.IntValue RELATION_DECAY_INTERVAL_DAYS = BUILDER
            .comment("Gauges move back towards neutral once every this many calendar days (1 = every day).")
            .defineInRange("decayIntervalDays", 3, 1, 365);

    public static final ModConfigSpec.IntValue RELATION_PER_TRADE = BUILDER
            .comment("A trade between two villages that know each other raises their gauge by this much.")
            .defineInRange("relationPerTrade", 1, 0, 200);

    public static final ModConfigSpec.IntValue RELATION_MAX_TRADE_GAIN_PER_DAY = BUILDER
            .comment("Most points a pair of villages can gain in one day from trades (contracts included), however many",
                    "trades they make. Other changes (contract defaults, breaches, completions) are not limited.")
            .defineInRange("maxTradeGainPerDay", 2, 0, 200);

    public static final ModConfigSpec.IntValue KNOWN_NEIGHBORS = BUILDER
            .comment("A new village knows this many of its nearest neighbours from the start (each one knows it too).")
            .defineInRange("knownNeighbors", 3, 0, 100);

    public static final ModConfigSpec.IntValue KNOWN_NEIGHBORS_RADIUS = BUILDER
            .comment("...within this distance in blocks (between colony centers, same dimension).")
            .defineInRange("knownNeighborsRadius", 3000, 0, 1_000_000);

    public static final ModConfigSpec.IntValue REPUTATION_EMERALDS_PER_POINT = BUILDER
            .comment("A player's reputation with a village (-100 to +100) goes up by one point per this many emeralds",
                    "of value traded at its trading post (rounded down per trade).")
            .defineInRange("reputationEmeraldsPerPoint", 8, 1, 100000);

    static {
        BUILDER.pop();
    }

    // --- Supply contracts (phase 3, step 7) ---

    static {
        BUILDER.comment("Supply contracts between villages that know each other.").push("contracts");
    }

    public static final ModConfigSpec.BooleanValue CONTRACT_REQUIRE_MERCHANT_SLOT = BUILDER
            .comment("A continuous contract takes a merchant place at the buyer's trading post (an exchange: one at each",
                    "trading post). If true, a village without a free place cannot sign. Test villages are never limited.")
            .define("requireMerchantSlot", true);

    public static final ModConfigSpec.IntValue CONTRACT_PENALTY_PERCENT = BUILDER
            .comment("Penalty paid by the party in default, as a percentage of the value it failed to deliver or pay,",
                    "never more than its treasury holds.")
            .defineInRange("penaltyPercent", 25, 0, 1000);

    public static final ModConfigSpec.IntValue CONTRACT_DEFAULT_RELATION_LOSS = BUILDER
            .comment("Relation points lost by the pair on each day of default.")
            .defineInRange("defaultRelationLoss", 5, 0, 200);

    public static final ModConfigSpec.IntValue CONTRACT_MAX_CONSECUTIVE_DEFAULTS = BUILDER
            .comment("A continuous contract is broken after this many days of default in a row.")
            .defineInRange("maxConsecutiveDefaults", 3, 1, 1000);

    public static final ModConfigSpec.IntValue CONTRACT_BREACH_RELATION_LOSS = BUILDER
            .comment("Relation points lost when a contract is broken (or cancelled by one of the parties).")
            .defineInRange("breachRelationLoss", 15, 0, 200);

    public static final ModConfigSpec.IntValue CONTRACT_COMPLETION_RELATION_GAIN = BUILDER
            .comment("Relation points gained when a continuous contract reaches its end.")
            .defineInRange("completionRelationGain", 5, 0, 200);

    public static final ModConfigSpec.IntValue DIRECT_ORDER_MAX_DAYS = BUILDER
            .comment("A direct order not fully delivered after this many days is closed (no penalty).")
            .defineInRange("directOrderMaxDays", 10, 1, 1000);

    static {
        BUILDER.pop();
    }

    // --- Needs (phase 3, step 8a) ---

    static {
        BUILDER.comment("Basic needs of a village: the stock it wants to hold per inhabitant. Governors buy what is missing",
                "and only sell what is beyond it (step 8). No consumption yet (step 9).").push("needs");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> BASIC_NEEDS = BUILDER
            .comment("\"category=units per inhabitant\": a category is an item id or an item tag (#namespace:path);",
                    "the amount may have decimals. The village wants floor(inhabitants x amount) units of the category.",
                    "The first category is the food category (governors with the well-being priority see to it first).")
            .defineListAllowEmpty("basicNeeds", List.of("#c:foods=3", "#minecraft:logs=2", "#c:tools=0.2"),
                    () -> "", Config::isNeed);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> CONSUMPTION_PER_INHABITANT = BUILDER
            .comment("Daily consumption (phase 3, step 9a): \"category=units per inhabitant per day\" (item or #tag,",
                    "decimals allowed). Taken from the village's virtual stock, the largest stock of the category first.",
                    "The first category is food: its shortage lowers the food gauge of autonomous villages.",
                    "A player's colony only consumes on days its colony is not active (otherwise its citizens eat for real).")
            .defineListAllowEmpty("consumptionPerInhabitant", List.of("#c:foods=1", "#minecraft:logs=0.2"),
                    () -> "", Config::isNeed);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> CONSUMPTION_PER_PRODUCER = BUILDER
            .comment("Daily wear per producing worker: \"category=units per worker per day\" (0.02: one tool in 50 days).")
            .defineListAllowEmpty("consumptionPerProducer", List.of("#c:tools=0.02"), () -> "", Config::isNeed);

    public static final ModConfigSpec.IntValue PRUDENCE_RESERVE_MAX_PERCENT = BUILDER
            .comment("Safety reserve kept on top of a need's target (or of the stock, for a resource that is no need),",
                    "as a percentage at prudence 100; it grows with the governor's prudence (0 at prudence 0).")
            .defineInRange("prudenceReserveMaxPercent", 50, 0, 1000);

    static {
        BUILDER.pop();
    }

    // --- Governors' decisions (phase 3, step 8b) ---

    static {
        BUILDER.comment("Daily decisions of the governors of autonomous villages: scores, not a real AI.").push("decisions");
    }

    public static final ModConfigSpec.IntValue DECISION_WEIGHT_PRICE = BUILDER
            .comment("Weight of the price in a partner's score (100 x base value / the partner's export price - 100).",
                    "Doubled for an opportunist governor.")
            .defineInRange("weightPrice", 1, 0, 100);

    public static final ModConfigSpec.IntValue DECISION_WEIGHT_RELATION = BUILDER
            .comment("Weight of the relation gauge (-100..100) in a partner's score. Doubled for a loyal governor.")
            .defineInRange("weightRelation", 1, 0, 100);

    public static final ModConfigSpec.IntValue DECISION_WEIGHT_DISTANCE = BUILDER
            .comment("Points lost per 100 blocks between the two villages.")
            .defineInRange("weightDistance", 1, 0, 100);

    public static final ModConfigSpec.IntValue DECISION_SPECIALTY_BONUS = BUILDER
            .comment("Bonus for a partner whose land offers the resource (one of its natural resources).")
            .defineInRange("specialtyBonus", 20, 0, 1000);

    public static final ModConfigSpec.IntValue DECISION_LOYAL_PARTNER_BONUS = BUILDER
            .comment("Bonus a loyal governor gives to a village it already has a contract with.")
            .defineInRange("loyalPartnerBonus", 30, 0, 1000);

    public static final ModConfigSpec.IntValue DECISION_CAUTIOUS_ALLY_BONUS = BUILDER
            .comment("Bonus a cautious governor gives to an ally (it refuses partners with a negative relation).")
            .defineInRange("cautiousAllyBonus", 50, 0, 1000);

    public static final ModConfigSpec.IntValue DECISION_SMALL_DEFICIT = BUILDER
            .comment("A deficit of this many units or less is bought with a direct order rather than a continuous contract.")
            .defineInRange("smallDeficit", 16, 0, 1_000_000);

    public static final ModConfigSpec.IntValue DECISION_FOOD_FIRST_PERCENT = BUILDER
            .comment("Governors buy first what they lack most, in share of the target stock. One with the well-being priority",
                    "buys food before anything else once at least this percentage of the food target is missing, and one with",
                    "the wealth priority then buys before it sells.")
            .defineInRange("foodFirstPercent", 25, 0, 100);

    public static final ModConfigSpec.IntValue DECISION_CONTRACT_DAYS_MIN = BUILDER
            .comment("Shortest continuous contract a governor proposes (prudence 100).")
            .defineInRange("contractDaysMin", 5, 1, 10000);

    public static final ModConfigSpec.IntValue DECISION_CONTRACT_DAYS_MAX = BUILDER
            .comment("Longest continuous contract a governor proposes (prudence 0).")
            .defineInRange("contractDaysMax", 20, 1, 10000);

    public static final ModConfigSpec.IntValue DECISION_CAUTIOUS_NEUTRAL_PERCENT = BUILDER
            .comment("With a partner that is not an ally, a cautious governor signs the shortest contracts, for this",
                    "percentage of the amount.")
            .defineInRange("cautiousNeutralPercent", 50, 1, 100);

    static {
        BUILDER.pop();
    }

    // --- Right hand (phase 3, step 8c) ---

    static {
        BUILDER.comment("The right hand of a player's colony: it recommends, the player decides.").push("rightHand");
    }

    public static final ModConfigSpec.IntValue PROPOSAL_EXPIRY_DAYS = BUILDER
            .comment("Days a proposal waits for the player's decision before it expires.")
            .defineInRange("proposalExpiryDays", 3, 1, 1000);

    static {
        BUILDER.pop();
    }

    // --- Autonomy or trade (phase 3, step 9b) ---

    static {
        BUILDER.comment("How a governor chooses between importing what is missing and producing it at home.").push("autonomy");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> NEED_BUILDINGS = BUILDER
            .comment("Buildings that produce a need: \"category=building,building\" (MineColonies building ids). Producing at",
                    "home means upgrading the lowest of them. Only jobs in production.jobSpecialties produce virtual goods.")
            .defineListAllowEmpty("needBuildings",
                    List.of("#c:foods=minecolonies:farmer,minecolonies:fisherman", "#minecraft:logs=minecolonies:lumberjack",
                            "#c:tools=minecolonies:blacksmith"),
                    () -> "", Config::isNeedBuildings);

    public static final ModConfigSpec.ConfigValue<String> BUILDER_BUILDING = BUILDER
            .comment("The builder's hut: no building can be upgraded above its level, so it is upgraded first.")
            .define("builderBuilding", "minecolonies:builder", Config::isResourceLocation);

    public static final ModConfigSpec.IntValue AUTONOMY_PRUDENCE_WEIGHT = BUILDER
            .comment("\"Produce at home\" score: prudence x this weight...")
            .defineInRange("prudenceWeight", 1, 0, 100);

    public static final ModConfigSpec.IntValue AUTONOMY_SHORTAGE_DAY_POINTS = BUILDER
            .comment("...plus these points per day in a row of shortage of the need (at most shortageDaysCap days)...")
            .defineInRange("shortageDayPoints", 10, 0, 1000);

    public static final ModConfigSpec.IntValue AUTONOMY_SHORTAGE_DAYS_CAP = BUILDER
            .defineInRange("shortageDaysCap", 10, 0, 1000);

    public static final ModConfigSpec.LongValue AUTONOMY_TREASURY_COMFORT = BUILDER
            .comment("...plus treasuryPoints if the treasury holds at least this much.")
            .defineInRange("treasuryComfort", 500L, 0L, Long.MAX_VALUE / 2);

    public static final ModConfigSpec.IntValue AUTONOMY_TREASURY_POINTS = BUILDER
            .defineInRange("treasuryPoints", 20, 0, 1000);

    public static final ModConfigSpec.IntValue AUTONOMY_AMBITION_WEIGHT = BUILDER
            .comment("\"Import\" score: ambition x this weight, plus partnerPoints, if a partner can sell it. Producing",
                    "wins when its score is higher, or when no partner can sell.")
            .defineInRange("ambitionWeight", 1, 0, 100);

    public static final ModConfigSpec.IntValue AUTONOMY_PARTNER_POINTS = BUILDER
            .defineInRange("partnerPoints", 20, 0, 1000);

    static {
        BUILDER.pop();
    }

    // --- Building sites of autonomous villages (phase 3, step 9c) ---

    static {
        BUILDER.comment("Building sites of autonomous villages: the governor's project is ordered in MineColonies and its",
                "builder is supplied from the virtual stock. Only for autonomous villages, only while the colony is loaded.")
                .push("construction");
    }

    public static final ModConfigSpec.IntValue CONSTRUCTION_CHECK_INTERVAL_TICKS = BUILDER
            .comment("Ticks between two checks of a loaded autonomous colony (1200 = one minute).")
            .defineInRange("checkIntervalTicks", 1200, 20, 72000);

    public static final ModConfigSpec.BooleanValue CONSTRUCTION_START_PROJECTS = BUILDER
            .comment("Order the governor's project (an upgrade) in MineColonies by itself.")
            .define("startProjects", true);

    public static final ModConfigSpec.BooleanValue CONSTRUCTION_ORDER_MISSING = BUILDER
            .comment("Buy what the builder lacks and the stock and the workshop cannot give, by direct order from a",
                    "neighbouring autonomous village that holds it. Otherwise the builder waits.")
            .define("orderMissingMaterials", true);

    public static final ModConfigSpec.IntValue CONSTRUCTION_FEED_BELOW_SATURATION = BUILDER
            .comment("A working citizen whose MineColonies saturation (0-20) is below this gets food from the virtual",
                    "stock in its workplace, if there is none it can eat there. 0: never.")
            .defineInRange("feedBelowSaturation", 6, 0, 20);

    public static final ModConfigSpec.IntValue CONSTRUCTION_FOOD_PER_DELIVERY = BUILDER
            .comment("Units of food put into the workplace at a time. They count in the village's daily food consumption.")
            .defineInRange("foodPerDelivery", 4, 1, 64);

    static {
        BUILDER.pop();
    }

    // --- Starter workshop (phase 3, step 9d) ---

    static {
        BUILDER.comment("Starter workshop of autonomous villages: makes the blocks their builder needs (vanilla recipes,",
                "Domum Ornamentum blocks) from the virtual stock, with labour paid by the treasury into the villagers'",
                "savings. Off once the colony has its own craftsmen.").push("workshop");
    }

    public static final ModConfigSpec.BooleanValue WORKSHOP_ENABLED = BUILDER
            .define("enabled", true);

    public static final ModConfigSpec.IntValue WORKSHOP_LABOR_PER_CRAFT = BUILDER
            .comment("Money the treasury pays the villagers for each craft (one recipe made once).")
            .defineInRange("laborPerCraft", 1, 0, 10000);

    public static final ModConfigSpec.IntValue WORKSHOP_MAX_CRAFTS_PER_CHECK = BUILDER
            .comment("Most crafts the workshop makes for one colony in one check.")
            .defineInRange("maxCraftsPerCheck", 64, 1, 10000);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> WORKSHOP_CRAFTSMEN_BUILDINGS = BUILDER
            .comment("MineColonies buildings that make building blocks: once the colony has one, the workshop stops.")
            .defineListAllowEmpty("craftsmenBuildings", List.of("minecolonies:sawmill", "minecolonies:stonemason"),
                    () -> "", obj -> obj instanceof String text && ResourceLocation.tryParse(text) != null);

    static {
        BUILDER.pop();
    }

    // --- Migrations (phase 3, step 10) ---

    static {
        BUILDER.comment("Migrations: villagers leave a village that lives badly for a known one that lives better.")
                .push("migration");
    }

    public static final ModConfigSpec.BooleanValue MIGRATION_ENABLED = BUILDER
            .comment("Villagers decide to migrate (step 10a).")
            .define("enabled", true);

    public static final ModConfigSpec.BooleanValue MIGRATION_REAL = BUILDER
            .comment("Migrants really move (step 10b): they leave their colony and arrive as a visitor at the tavern of",
                    "the destination, or as a new citizen at its town hall when it has no tavern or a full one. Off: the",
                    "decisions are only noted.")
            .define("realMigrations", true);

    public static final ModConfigSpec.IntValue MIGRATION_RECRUIT_COST_PERCENT = BUILDER
            .comment("Recruitment cost of a migrant at the tavern, in percent of MineColonies' usual cost (at least 1).")
            .defineInRange("recruitCostPercent", 50, 0, 100);

    public static final ModConfigSpec.IntValue MIGRATION_MIN_POPULATION = BUILDER
            .comment("Inhabitants a village needs before anybody leaves it (a hamlet).")
            .defineInRange("minPopulation", 30, 0, 100000);

    public static final ModConfigSpec.IntValue MIGRATION_MIN_CHANCE = BUILDER
            .comment("Daily chance, in ten-thousandths, that one adult decides to leave a village at well-being 100.")
            .defineInRange("minChance", 5, 0, 10000);

    public static final ModConfigSpec.IntValue MIGRATION_MAX_CHANCE = BUILDER
            .comment("Same, at well-being 0 (straight line in between).")
            .defineInRange("maxChance", 150, 0, 10000);

    public static final ModConfigSpec.IntValue MIGRATION_MAX_DEPARTURES_PER_DAY = BUILDER
            .comment("Most villagers leaving one village in one day.")
            .defineInRange("maxDeparturesPerDay", 1, 0, 1000);

    public static final ModConfigSpec.IntValue MIGRATION_MIN_WELLBEING_GAIN = BUILDER
            .comment("A destination's well-being score must be at least this much above the village's.")
            .defineInRange("minWellbeingGain", 5, 0, 100);

    public static final ModConfigSpec.IntValue MIGRATION_WELLBEING_WEIGHT = BUILDER
            .comment("Destination score: well-being gained x this, plus relation x relationWeight, minus distance in",
                    "hundreds of blocks x distanceWeight. The best score wins.")
            .defineInRange("wellbeingWeight", 2, 0, 100);

    public static final ModConfigSpec.IntValue MIGRATION_RELATION_WEIGHT = BUILDER
            .defineInRange("relationWeight", 1, 0, 100);

    public static final ModConfigSpec.IntValue MIGRATION_DISTANCE_WEIGHT = BUILDER
            .defineInRange("distanceWeight", 5, 0, 1000);

    public static final ModConfigSpec.IntValue MIGRATION_NOTES_KEPT = BUILDER
            .comment("Migrations remembered by each village (shown by the migrations command).")
            .defineInRange("notesKept", 10, 0, 1000);

    static {
        BUILDER.pop();
    }

    // --- Limits of growth (phase 3, step 11) ---

    static {
        BUILDER.comment("Limits of growth: village ranks, and well-being falling near the cap of the buildings.")
                .push("growth");
    }

    public static final ModConfigSpec.IntValue GROWTH_HAMLET_POPULATION = BUILDER
            .comment("Inhabitants for the hamlet rank; also the cap of an outpost.")
            .defineInRange("hamletPopulation", 30, 1, 100000);

    public static final ModConfigSpec.IntValue GROWTH_TOWN_POPULATION = BUILDER
            .comment("Inhabitants for the town rank; also the cap of a hamlet.")
            .defineInRange("townPopulation", 60, 1, 100000);

    public static final ModConfigSpec.IntValue GROWTH_CITY_POPULATION = BUILDER
            .comment("Inhabitants for the city rank; also the cap of a town.")
            .defineInRange("cityPopulation", 100, 1, 100000);

    public static final ModConfigSpec.IntValue GROWTH_CITY_CAP = BUILDER
            .comment("Cap of a city (0 = no cap).")
            .defineInRange("cityCap", 150, 0, 100000);

    private static final java.util.function.Predicate<Object> BUILDING_LEVEL = obj -> obj instanceof String text
            && ResourceLocation.tryParse(text.split("=", 2)[0].trim()) != null;

    public static final ModConfigSpec.ConfigValue<List<? extends String>> GROWTH_HAMLET_BUILDINGS = BUILDER
            .comment("Buildings a hamlet needs, as building=level (on top of those of the ranks below). They also give",
                    "the cap: the buildings of a rank raise the cap to the next rank's population.")
            .defineListAllowEmpty("hamletBuildings", List.of("minecolonies:townhall=2"), () -> "", BUILDING_LEVEL);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> GROWTH_TOWN_BUILDINGS = BUILDER
            .comment("Buildings a town needs.")
            .defineListAllowEmpty("townBuildings", List.of("minecolonies:townhall=3", "terresliees:tradingpost=2",
                    "minecolonies:tavern=1"), () -> "", BUILDING_LEVEL);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> GROWTH_CITY_BUILDINGS = BUILDER
            .comment("Buildings a city needs.")
            .defineListAllowEmpty("cityBuildings", List.of("minecolonies:townhall=4", "terresliees:tradingpost=3",
                    "minecolonies:warehouse=4"), () -> "", BUILDING_LEVEL);

    public static final ModConfigSpec.IntValue GROWTH_SATURATION_START_PERCENT = BUILDER
            .comment("The housing gauge starts falling at this percent of the cap.")
            .defineInRange("saturationStartPercent", 90, 0, 100);

    public static final ModConfigSpec.IntValue GROWTH_SATURATION_MAX_PENALTY = BUILDER
            .comment("Housing points lost at the cap (straight line from saturationStartPercent).")
            .defineInRange("saturationMaxPenalty", 30, 0, 100);

    static {
        BUILDER.pop();
    }

    // --- Journals and messengers (phase 3, step 12) ---

    static {
        BUILDER.comment("Journal of each village, and news carried by messengers to the villages it knows.")
                .push("journal");
    }

    public static final ModConfigSpec.IntValue JOURNAL_ENTRIES_KEPT = BUILDER
            .comment("Entries kept in each village's journal (oldest dropped first).")
            .defineInRange("entriesKept", 40, 1, 500);

    public static final ModConfigSpec.IntValue MESSENGER_BLOCKS_PER_DAY = BUILDER
            .comment("Blocks a messenger travels in one day: news takes one day per started stretch of this distance.")
            .defineInRange("messengerBlocksPerDay", 1000, 1, 1000000);

    public static final ModConfigSpec.IntValue MESSENGER_MAX_DELAY_DAYS = BUILDER
            .comment("News never takes more days than this, however far (0 = news arrives at once).")
            .defineInRange("messengerMaxDelayDays", 3, 0, 365);

    public static final ModConfigSpec.BooleanValue JOURNAL_NOTIFY_NEWS = BUILDER
            .comment("Tell the managers of a colony in the chat when a messenger brings news.")
            .define("notifyNews", true);

    static {
        BUILDER.pop();
    }

    // --- Virtual starting villages (phase 4, step 0a) ---

    static {
        BUILDER.comment("Starting villages that exist only in numbers (no MineColonies colony yet): they produce, pay,",
                "consume and trade like other villages run by a governor. Their population is fixed while they are virtual.")
                .push("virtualVillages");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> VIRTUAL_PROFILES = BUILDER
            .comment("Profiles as \"name|population|tradingPostLevel|treasury|job*n,job*n\". Population and trading post",
                    "level may be ranges (min-max), drawn once at creation. Inhabitants beyond the jobs are children.")
            .defineListAllowEmpty("profiles", List.of(
                    "bourg|30-32|2|3000|minecolonies:farmer*5,minecolonies:lumberjack*3,minecolonies:quarrier*2,"
                            + "minecolonies:fisherman*1,minecolonies:miner*1,minecolonies:sawmill*1,minecolonies:cook*1,"
                            + "minecolonies:builder*1,minecolonies:knight*2",
                    "village|15-25|1|1500|minecolonies:farmer*3,minecolonies:lumberjack*2,minecolonies:quarrier*1,"
                            + "minecolonies:fisherman*1,minecolonies:cook*1,minecolonies:builder*1,minecolonies:knight*1",
                    "grandbourg|35-50|2-3|5000|minecolonies:farmer*6,minecolonies:lumberjack*4,minecolonies:quarrier*3,"
                            + "minecolonies:fisherman*2,minecolonies:miner*2,minecolonies:sawmill*1,minecolonies:cook*2,"
                            + "minecolonies:blacksmith*1,minecolonies:builder*1,minecolonies:knight*3",
                    "grandvillage|26-35|1-2|2500|minecolonies:farmer*4,minecolonies:lumberjack*2,minecolonies:quarrier*2,"
                            + "minecolonies:fisherman*1,minecolonies:miner*1,minecolonies:cook*1,minecolonies:builder*1,"
                            + "minecolonies:knight*1"),
                    () -> "", obj -> obj instanceof String text && fr.terresliees.virtual.VirtualProfile.parse(text) != null);

    public static final ModConfigSpec.DoubleValue VIRTUAL_TOOL_FACTOR = BUILDER
            .comment("Tool factor of virtual workers (see production.toolTierMultipliers: 1.0 = stone tools).")
            .defineInRange("toolFactor", 1.0, 0.0, 10.0);

    public static final ModConfigSpec.IntValue VIRTUAL_STARTING_STOCK_DAYS = BUILDER
            .comment("A new virtual village starts with this many days of its production in stock.")
            .defineInRange("startingStockDays", 5, 0, 365);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> VIRTUAL_BASE_RESOURCES = BUILDER
            .comment("Natural resources of every virtual village, as \"item=abundance\" (estimated blocks), since its land",
                    "is not generated yet. The biomes of the site add their resources (resourceAnalysis.biomeResources).")
            .defineListAllowEmpty("baseResources", List.of("minecraft:oak_log=400", "minecraft:birch_log=150",
                    "minecraft:cobblestone=400", "minecraft:sand=120", "minecraft:gravel=120", "minecraft:coal_ore=80",
                    "minecraft:iron_ore=40", "minecraft:copper_ore=40"), () -> "", Config::isJobAmount);

    public static final ModConfigSpec.IntValue VIRTUAL_BIOME_SAMPLE_RADIUS = BUILDER
            .comment("Radius, in blocks, of the area whose biomes are read around a virtual village (without loading chunks).")
            .defineInRange("biomeSampleRadius", 48, 0, 256);

    public static final ModConfigSpec.IntValue VIRTUAL_BIOME_SAMPLE_STEP = BUILDER
            .comment("One biome is read every N blocks in that area.")
            .defineInRange("biomeSampleStep", 12, 4, 64);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> VIRTUAL_CLIMATES = BUILDER
            .comment("Climates of virtual villages, as \"name|biome_tag,biome_tag|item=abundance,...|job=job,...\". A village whose",
                    "site is in one of these biomes (first match) has these natural resources instead of baseResources, and its",
                    "workers of the first job of each pair do the second one instead. Items of absent mods are ignored.")
            .defineListAllowEmpty("climates", List.of(
                    "aride|c:is_desert,c:is_badlands|minecraft:wheat=250,minecraft:melon_slice=500,minecraft:sugar_cane=100,"
                            + "minecraft:cactus=80,minecolonies:chickpea=50,minecolonies:durum=50,minecraft:sand=600,"
                            + "minecraft:sandstone=600,minecraft:cobblestone=300,minecraft:coal_ore=80,minecraft:iron_ore=40,"
                            + "minecraft:copper_ore=40|minecolonies:lumberjack=minecolonies:quarrier",
                    "taiga|c:is_taiga|minecraft:potato=400,minecraft:beetroot=200,minecraft:spruce_log=1000,"
                            + "minecraft:cobblestone=400,minecraft:gravel=120,minecraft:coal_ore=80,minecraft:iron_ore=40,"
                            + "minecraft:copper_ore=40|minecolonies:fisherman=minecolonies:lumberjack",
                    "froid|c:is_snowy|minecraft:potato=400,minecraft:beetroot=200,minecraft:spruce_log=550,"
                            + "minecraft:cobblestone=400,minecraft:gravel=120,minecraft:coal_ore=80,minecraft:iron_ore=40,"
                            + "minecraft:copper_ore=40|",
                    "foret|c:is_forest|minecraft:wheat=300,minecraft:carrot=300,minecraft:oak_log=700,minecraft:birch_log=300,"
                            + "minecraft:cobblestone=400,minecraft:sand=120,minecraft:gravel=120,minecraft:coal_ore=80,"
                            + "minecraft:iron_ore=40,minecraft:copper_ore=40|minecolonies:fisherman=minecolonies:lumberjack"),
                    () -> "", obj -> obj instanceof String text && fr.terresliees.virtual.VirtualClimate.parse(text) != null);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> VIRTUAL_EXTRA_NEEDS = BUILDER
            .comment("Needs of virtual villages only, on top of needs.basicNeeds (same format: target stock per inhabitant).")
            .defineListAllowEmpty("extraNeeds", List.of("#c:cobblestones=1", "#minecraft:planks=1", "#c:ores/coal=0.5"),
                    () -> "", Config::isNeed);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> VIRTUAL_EXTRA_CONSUMPTION = BUILDER
            .comment("Daily consumption of virtual villages only, on top of needs.consumptionPerInhabitant (same format).",
                    "Running out of these has no effect on well-being: only food has.")
            .defineListAllowEmpty("extraConsumption", List.of("#c:cobblestones=0.1", "#minecraft:planks=0.2",
                    "#c:ores/coal=0.025"), () -> "", Config::isNeed);

    static {
        BUILDER.comment("New virtual villages make a lot of what their specialty is and too little of something else, so that they",
                "trade. Applied once, when the village is created.").push("specialization");
    }

    public static final ModConfigSpec.BooleanValue VIRTUAL_SPECIALIZED = BUILDER
            .comment("False: every village keeps the jobs of its profile and is nearly self-sufficient.")
            .define("enabled", true);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> VIRTUAL_JOB_MOVES = BUILDER
            .comment("Done first, in order: \"SPECIALTY|job>job=percent\", the share of the workers of the first job who take the second one.")
            .defineListAllowEmpty("jobMoves", List.of(
                    "WOOD|minecolonies:quarrier>minecolonies:sawmill=50",
                    "WOOD|minecolonies:quarrier>minecolonies:lumberjack=100",
                    "WOOD|minecolonies:miner>minecolonies:lumberjack=50",
                    "FARMING|minecolonies:quarrier>minecolonies:farmer=100",
                    "FARMING|minecolonies:sawmill>minecolonies:farmer=100",
                    "FARMING|minecolonies:miner>minecolonies:farmer=50",
                    "FARMING|minecolonies:farmer>minecolonies:cowboy=15",
                    "ORE|minecolonies:sawmill>minecolonies:miner=100"),
                    () -> "", obj -> obj instanceof String text
                            && fr.terresliees.virtual.VirtualSpecialization.JobMove.parse(text) != null);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> VIRTUAL_AUTONOMY = BUILDER
            .comment("Then: \"SPECIALTY|job|need=percent|surplus job\". The job only covers this share of the village's daily",
                    "consumption of the need: just enough workers stay, at a reduced yield, the others take the surplus job.")
            .defineListAllowEmpty("autonomy", List.of(
                    "WOOD|minecolonies:farmer|#c:foods=75|minecolonies:lumberjack",
                    "ORE|minecolonies:farmer|#c:foods=65|minecolonies:miner",
                    "ORE|minecolonies:lumberjack|#minecraft:logs=65|minecolonies:miner",
                    "FARMING|minecolonies:lumberjack|#minecraft:logs=65|minecolonies:farmer"),
                    () -> "", obj -> obj instanceof String text
                            && fr.terresliees.virtual.VirtualSpecialization.Autonomy.parse(text) != null);

    public static final ModConfigSpec.IntValue VIRTUAL_SUPPLIER_PERCENT = BUILDER
            .comment("A village is a supplier of a need if it makes at least this percentage of what it uses itself. Each village",
                    "of the far ring knows the nearest far supplier of what it lacks.")
            .defineInRange("supplierPercent", 130, 100, 10_000);

    static {
        BUILDER.pop();
        BUILDER.comment("Where a virtual village may be founded. The land is read from the world generator, without loading chunks.")
                .push("sites");
    }

    public static final ModConfigSpec.ConfigValue<List<? extends String>> SITE_EXCLUDED_BIOMES = BUILDER
            .comment("Biome tags where no village is founded. Biomes with no crops at all (see climates and",
                    "resourceAnalysis.biomeResources) are refused too: the village would starve.")
            .defineListAllowEmpty("excludedBiomes", List.of("c:is_ocean", "c:is_river", "c:is_beach", "c:is_mountain/peak"),
                    () -> "", Config::isResourceLocation);

    public static final ModConfigSpec.IntValue SITE_RADIUS = BUILDER
            .comment("The ground is measured on 9 points: the center and a square this far around it, in blocks.")
            .defineInRange("groundRadius", 40, 8, 200);

    public static final ModConfigSpec.IntValue SITE_MAX_HEIGHT_DIFFERENCE = BUILDER
            .comment("Largest height difference between these points, in blocks (steeper sites are refused).")
            .defineInRange("maxHeightDifference", 12, 0, 300);

    public static final ModConfigSpec.IntValue SITE_MAX_WET_POINTS = BUILDER
            .comment("How many of the 8 outer points may be under water (the center never is).")
            .defineInRange("maxWetPoints", 2, 0, 8);

    public static final ModConfigSpec.IntValue SITE_MIN_SPACING = BUILDER
            .comment("Smallest distance to every other village and MineColonies colony, abandoned ones included. Raised to twice",
                    "MineColonies' largest colony radius + 150 blocks if colonies are allowed to be larger.")
            .defineInRange("minSpacing", 800, 0, 100_000);

    public static final ModConfigSpec.IntValue SITE_MAX_ATTEMPTS = BUILDER
            .comment("Positions tried for each village before giving up on it.")
            .defineInRange("maxAttempts", 400, 1, 100_000);

    public static final ModConfigSpec.IntValue SITE_CANDIDATES = BUILDER
            .comment("The search for a village stops once this many good sites are found; the best is kept: flat, and in a",
                    "biome its ring does not have yet.")
            .defineInRange("candidates", 5, 1, 100);

    public static final ModConfigSpec.IntValue SITE_SAME_BIOME_PENALTY = BUILDER
            .comment("Variety: a site in a biome its ring already has counts as this many blocks steeper per village there.")
            .defineInRange("sameBiomePenalty", 10, 0, 1000);

    static {
        BUILDER.pop();
        BUILDER.comment("Villages near the first colony owned by a player (founded, or an abandoned one taken over), known to it",
                "from the start. Generated once per world.").push("nearRing");
    }

    public static final ModConfigSpec.BooleanValue NEAR_RING_ENABLED = BUILDER
            .comment("Generate these villages.")
            .define("enabled", true);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> NEAR_RING_VILLAGES = BUILDER
            .comment("Profile of each village of the ring.")
            .defineListAllowEmpty("villages", List.of("bourg", "village", "village"), () -> "", obj -> obj instanceof String);

    public static final ModConfigSpec.IntValue NEAR_RING_MIN_DISTANCE = BUILDER
            .comment("Smallest distance to the colony, in blocks (raised to sites.minSpacing if lower).")
            .defineInRange("minDistance", 800, 0, 100_000);

    public static final ModConfigSpec.IntValue NEAR_RING_MAX_DISTANCE = BUILDER
            .comment("Largest distance to the colony, in blocks.")
            .defineInRange("maxDistance", 1200, 0, 100_000);

    public static final ModConfigSpec.IntValue NEAR_RING_LAST_RESORT_DISTANCE = BUILDER
            .comment("If no site is found after half of the attempts (sea, mountains, other colonies), the search for that",
                    "village goes on a little further, up to this distance.")
            .defineInRange("lastResortDistance", 2000, 0, 100_000);

    public static final ModConfigSpec.IntValue NEAR_RING_MIN_WOODED = BUILDER
            .comment("At least this many villages of the ring have wood (are not in an arid climate), if the land allows it.")
            .defineInRange("minWooded", 2, 0, 100);

    public static final ModConfigSpec.IntValue NEAR_RING_MIN_FARMING = BUILDER
            .comment("At least this many villages of the ring are farming ones, to feed the others, if the land allows it.")
            .defineInRange("minFarming", 1, 0, 100);

    static {
        BUILDER.pop();
        BUILDER.comment("Far villages, to be found by exploring: unknown to the first colony, but already trading with each other.")
                .push("farRing");
    }

    public static final ModConfigSpec.BooleanValue FAR_RING_ENABLED = BUILDER
            .comment("Generate these villages.")
            .define("enabled", true);

    public static final ModConfigSpec.IntValue FAR_RING_MIN_VILLAGES = BUILDER
            .comment("Number of villages, towns included: drawn between minVillages and maxVillages.")
            .defineInRange("minVillages", 4, 0, 100);

    public static final ModConfigSpec.IntValue FAR_RING_MAX_VILLAGES = BUILDER
            .comment("See minVillages.")
            .defineInRange("maxVillages", 6, 0, 100);

    public static final ModConfigSpec.IntValue FAR_RING_MIN_TOWNS = BUILDER
            .comment("How many of them are towns (townProfile): drawn between minTowns and maxTowns.")
            .defineInRange("minTowns", 1, 0, 100);

    public static final ModConfigSpec.IntValue FAR_RING_MAX_TOWNS = BUILDER
            .comment("See minTowns.")
            .defineInRange("maxTowns", 2, 0, 100);

    public static final ModConfigSpec.ConfigValue<String> FAR_RING_TOWN_PROFILE = BUILDER
            .comment("Profile of the towns.")
            .define("townProfile", "grandbourg");

    public static final ModConfigSpec.ConfigValue<String> FAR_RING_VILLAGE_PROFILE = BUILDER
            .comment("Profile of the other villages.")
            .define("villageProfile", "grandvillage");

    public static final ModConfigSpec.IntValue FAR_RING_MIN_DISTANCE = BUILDER
            .comment("Smallest distance to the colony, in blocks. Raised to relations.knownNeighborsRadius + neighborMargin if",
                    "lower, so that the first colony does not know these villages from the start.")
            .defineInRange("minDistance", 3500, 0, 100_000);

    public static final ModConfigSpec.IntValue FAR_RING_MAX_DISTANCE = BUILDER
            .comment("Largest distance to the colony, in blocks.")
            .defineInRange("maxDistance", 6000, 0, 100_000);

    public static final ModConfigSpec.IntValue FAR_RING_NEIGHBOR_MARGIN = BUILDER
            .comment("See minDistance.")
            .defineInRange("neighborMargin", 500, 0, 100_000);

    public static final ModConfigSpec.IntValue FAR_RING_LINKS = BUILDER
            .comment("Each far village knows this many of its nearest far villages, whatever the distance.")
            .defineInRange("links", 2, 0, 100);

    static {
        BUILDER.pop();
    }

    static {
        BUILDER.pop();
    }

    // --- Food variety (before phase 4, step 0b) ---

    static {
        BUILDER.comment("Food variety of villages. A monotonous diet feeds: it only caps the food gauge of villages run by a",
                "governor. The player's hunger and the citizens of loaded colonies are not concerned.").push("foodVariety");
    }

    public static final ModConfigSpec.BooleanValue VARIETY_ENABLED = BUILDER
            .comment("False: only the quantity of food counts.")
            .define("enabled", true);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> FOOD_FAMILIES = BUILDER
            .comment("Food families, as \"name|item,#tag,...\"; a food belongs to the first that matches. Other foods feed, but do",
                    "not count for variety. The names are saved: a renamed family is forgotten for a few days.")
            .defineListAllowEmpty("families", List.of(
                    "céréales|#c:foods/bread,#c:foods/cookie,minecolonies:cooked_rice,minecolonies:tortillas,"
                            + "minecolonies:polenta,minecolonies:pasta_plain",
                    "légumes et fruits|#c:foods/vegetable,#c:foods/fruit,#c:foods/berry,minecraft:baked_potato,"
                            + "minecraft:beetroot_soup",
                    "viande et poisson|#c:foods/raw_meat,#c:foods/cooked_meat,#c:foods/raw_fish,#c:foods/cooked_fish"),
                    () -> "", obj -> obj instanceof String text
                            && fr.terresliees.population.FoodVariety.Family.parse(text) != null);

    public static final ModConfigSpec.IntValue VARIETY_MEAL_SHARE_PERCENT = BUILDER
            .comment("Each family in stock gives at least this percentage of a day's food; the rest comes from the largest stock.",
                    "The total eaten does not change.")
            .defineInRange("mealSharePercent", 15, 0, 100);

    public static final ModConfigSpec.IntValue VARIETY_WINDOW_DAYS = BUILDER
            .comment("A family counts for variety if it was eaten within this many days.")
            .defineInRange("windowDays", 7, 1, 1000);

    public static final ModConfigSpec.ConfigValue<List<? extends Integer>> VARIETY_GAUGE_CAPS = BUILDER
            .comment("Highest food gauge with 1 family, 2 families, 3 families... (100 beyond the list).")
            .defineListAllowEmpty("gaugeCaps", List.of(78, 90, 100), () -> 100,
                    obj -> obj instanceof Integer cap && cap >= 0 && cap <= 100);

    public static final ModConfigSpec.IntValue VARIETY_STOCK_DAYS = BUILDER
            .comment("Days of its share of the meals a village keeps of each family before selling it. Also the size of the batch",
                    "it buys of a family it has none of, shortly before that family stops counting.")
            .defineInRange("stockDays", 5, 0, 1000);

    public static final ModConfigSpec.IntValue VARIETY_MIN_TREASURY = BUILDER
            .comment("A village only buys food for variety with the part of its treasury above this amount per inhabitant.")
            .defineInRange("minTreasuryPerInhabitant", 60, 0, 1_000_000);

    public static final ModConfigSpec.IntValue VARIETY_KEEN_POPULATION = BUILDER
            .comment("From this population (or with a well-being governor), varied food is bought before the extra needs of virtual",
                    "villages (stone, planks, coal). Otherwise after every other need.")
            .defineInRange("keenPopulation", 30, 0, 100_000);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> HERDER_JOBS = BUILDER
            .comment("Jobs that raise animals (see crafting.recipes): they only work while the village holds all the food it aims",
                    "at, winter reserve included.")
            .defineListAllowEmpty("herderJobs", List.of("minecolonies:cowboy"), () -> "", Config::isResourceLocation);

    static {
        BUILDER.pop();
    }

    // --- Seasons (optional, needs Serene Seasons; before phase 4, step 0b) ---

    static {
        BUILDER.comment("Seasons and farming. Only with the Serene Seasons mod: without it nothing here applies. The season is only",
                "read; the calendar of ages (aging.daysPerYear) is separate.").push("seasons");
    }

    public static final ModConfigSpec.BooleanValue SEASONS_ENABLED = BUILDER
            .comment("False: seasons have no effect on villages, even with Serene Seasons.")
            .define("enabled", true);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> SEASON_WARM_BIOMES = BUILDER
            .comment("Biome tags of warm climates, checked first.")
            .defineListAllowEmpty("warmBiomes", List.of("c:is_desert", "c:is_badlands", "c:is_savanna", "c:is_jungle"),
                    () -> "", Config::isResourceLocation);

    public static final ModConfigSpec.ConfigValue<List<? extends String>> SEASON_COLD_BIOMES = BUILDER
            .comment("Biome tags of cold climates. Every other biome is temperate.")
            .defineListAllowEmpty("coldBiomes", List.of("c:is_snowy"), () -> "", Config::isResourceLocation);

    public static final ModConfigSpec.ConfigValue<List<? extends Integer>> SEASON_TEMPERATE = BUILDER
            .comment("Farmers' production in a temperate climate, in percent: spring, summer, autumn, winter. Applies to virtual",
                    "villages and to the simulated production of colonies, not to the fields of the world.")
            .defineList("temperateFarmingPercents", List.of(100, 120, 75, 30), () -> 100, Config::isPercent);

    public static final ModConfigSpec.ConfigValue<List<? extends Integer>> SEASON_COLD = BUILDER
            .comment("Same, in a cold climate.")
            .defineList("coldFarmingPercents", List.of(90, 110, 60, 10), () -> 100, Config::isPercent);

    public static final ModConfigSpec.ConfigValue<List<? extends Integer>> SEASON_WARM = BUILDER
            .comment("Same, in a warm climate: no winter, these villages feed the others.")
            .defineList("warmFarmingPercents", List.of(100, 100, 100, 100), () -> 100, Config::isPercent);

    public static final ModConfigSpec.IntValue SEASON_WINTER_RESERVE_DAYS = BUILDER
            .comment("Governors outside warm climates store food for this many winter days (what their winter production will not",
                    "cover), little by little from the first day of summer to the last of autumn, and use it up in winter.",
                    "A Serene Seasons winter lasts 24 days by default. 0: no reserve.")
            .defineInRange("winterReserveDays", 24, 0, 1000);

    public static final ModConfigSpec.IntValue SEASON_FARM_MARGIN = BUILDER
            .comment("In a world with seasons, new virtual villages keep enough farmers to cover their share of the food",
                    "(virtualVillages.specialization.autonomy) on average over the year, times this percentage: a margin for hard",
                    "winters. 100: no margin.")
            .defineInRange("farmMarginPercent", 115, 50, 300);

    static {
        BUILDER.pop();
    }

    private static boolean isPercent(Object obj) {
        return obj instanceof Integer percent && percent >= 0 && percent <= 1000;
    }

    static final ModConfigSpec SPEC = BUILDER.build();

    private static boolean isJobAmount(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        if (parts.length != 2 || !isResourceLocation(parts[0].trim())) {
            return false;
        }
        try {
            return Long.parseLong(parts[1].trim()) >= 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isBaseValue(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        if (parts.length != 2) {
            return false;
        }
        String key = parts[0].trim();
        if (!isResourceLocation(key.startsWith("#") ? key.substring(1) : key)) {
            return false;
        }
        try {
            return Long.parseLong(parts[1].trim()) >= 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isJobTool(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        return parts.length == 2 && isResourceLocation(parts[0].trim()) && isResourceLocation(parts[1].trim());
    }

    private static boolean isTagMultiplier(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        if (parts.length != 2 || !isResourceLocation(parts[0].trim())) {
            return false;
        }
        try {
            return Double.parseDouble(parts[1].trim()) >= 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isJobSpecialty(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        return parts.length == 2 && isResourceLocation(parts[0].trim()) && isSpecialty(parts[1].trim());
    }

    private static String specialtyNames() {
        return Arrays.stream(Specialty.values())
                .filter(specialty -> specialty != Specialty.NONE)
                .map(Specialty::name)
                .collect(Collectors.joining(", "));
    }

    private static boolean isSpecialty(String name) {
        return Specialty.fromName(name) != Specialty.NONE;
    }

    private static boolean isSpecialtyResource(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        return parts.length == 2 && isSpecialty(parts[0].trim()) && isResourceLocation(parts[1].trim());
    }

    private static boolean isSpecialtyWeight(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        if (parts.length != 2 || !isSpecialty(parts[0].trim())) {
            return false;
        }
        try {
            return Double.parseDouble(parts[1].trim()) >= 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean validateItemName(final Object obj) {
        return obj instanceof String itemName && BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(itemName));
    }

    private static boolean isNeed(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        if (parts.length != 2) {
            return false;
        }
        String key = parts[0].trim();
        if (ResourceLocation.tryParse(key.startsWith("#") ? key.substring(1) : key) == null) {
            return false;
        }
        try {
            return Double.parseDouble(parts[1].trim()) >= 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isRecipe(final Object obj) {
        return obj instanceof String text && fr.terresliees.economy.CraftingRules.parse(text) != null;
    }

    private static boolean isNeedBuildings(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        if (parts.length != 2) {
            return false;
        }
        String key = parts[0].trim();
        if (ResourceLocation.tryParse(key.startsWith("#") ? key.substring(1) : key) == null) {
            return false;
        }
        for (String building : parts[1].split(",")) {
            if (ResourceLocation.tryParse(building.trim()) == null) {
                return false;
            }
        }
        return true;
    }

    private static boolean isResourceLocation(final Object obj) {
        return obj instanceof String text && ResourceLocation.tryParse(text) != null;
    }

    private static boolean isBiomeResource(final Object obj) {
        if (!(obj instanceof String text)) {
            return false;
        }
        String[] parts = text.split("=");
        return parts.length == 2 && isResourceLocation(parts[0].trim()) && isResourceLocation(parts[1].trim());
    }
}
