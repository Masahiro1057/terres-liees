# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Language

Always reply to the user in French.

## Project description

Read `docs/projet.md` before starting any task: it is the project's specification (working rules, technical constraints, and the development phases, including which phase is current).

## Project

A NeoForge mod for Minecraft 1.21.1, built from the NeoForge MDK using the ModDevGradle plugin (`net.neoforged.moddev`). Targets Java 21. It is intended as an addon for **MineColonies**: MineColonies and its required libraries (Structurize, BlockUI, MultiPiston, Domum Ornamentum) are pulled from CurseMaven (`curse.maven:<slug>-<projectId>:<fileId>`) as `implementation` dependencies in `build.gradle`. To bump one, change the CurseForge file ID; keep the set mutually compatible.

The mod is **Terres Liées**: mod id `terresliees`, Java package `fr.terresliees`. It still contains the MDK sample content (example block, item, creative tab and config values).

## Commands

Use `./gradlew` (Git Bash) or `.\gradlew.bat` (PowerShell).

- `./gradlew build`: compile and produce the jar in `build/libs/` (this is what CI runs, `.github/workflows/build.yml`)
- `./gradlew runClient` / `./gradlew runServer`: launch the dev game (working dir `run/`)
- `./gradlew runGameTestServer`: run all GameTests (`terresliees` namespace) on a headless server, then exit; prints `All N required tests passed` or the failing test with its message, and exits non-zero on failure. It runs in its own folder `run-gametest/` (gitignored) so it always uses the default config, and needs no EULA. There are no JUnit tests. In a running client or server, `/test` runs individual GameTests.
- `./gradlew runData`: run data generators; output goes to `src/generated/resources/` (included as a resource source dir)
- `./gradlew --refresh-dependencies` / `./gradlew clean`: fix missing or stale libraries

The Gradle configuration cache and build cache are on (`gradle.properties`). If a change to `build.gradle` or `gradle.properties` doesn't seem to apply, rerun with `--no-configuration-cache`.

## Tests

Economy rules are covered by GameTests in `fr.terresliees.economy.EconomyGameTests` (same package, so package-private methods like `ProductionRules.split` and `EconomyData.load` can be tested). Tests build their own `new EconomyData()` and test villages, never the real save, and assume the default config values. They all use the empty 1x1x1 template `data/terresliees/structure/empty.nbt`. Add tests for each new economy step and run `./gradlew runGameTestServer` before asking the user to test in game; anything that needs a real MineColonies colony (land analysis, workers, colony events) still has to be checked in game.

## Architecture

- **Mod metadata is templated.** `src/main/templates/META-INF/neoforge.mods.toml` is expanded by the `generateModMetadata` task using properties from `gradle.properties` (`mod_id`, `mod_name`, `mod_version`, `neo_version`, version ranges, and so on). Edit `gradle.properties` and the template, never a generated `neoforge.mods.toml`. MineColonies is declared there as a required dependency; its minimum version is `minecolonies_version` in `gradle.properties` and must match the version string in MineColonies' own `neoforge.mods.toml` (e.g. `1.1.1300-1.21.1`), so update it when bumping the CurseMaven file ID. `gradle.properties` is read as ISO-8859-1, so write accented characters there as `\u00e9`; the TOML template is UTF-8 and takes them directly.
- **The mod id appears in several places** that must stay in sync: `mod_id`/`mod_group_id` in `gradle.properties`, `MODID` in `TerresLiees.java`, the Java package, the `assets/<modid>/` folder and the translation keys.
- **Entry points.** `TerresLiees` (`@Mod`) is the common entry point. Its constructor receives the mod `IEventBus` and `ModContainer`, registers `DeferredRegister`s (blocks, items, creative tabs) on the mod bus, and registers the `COMMON` config. `TerresLieesClient` (`@Mod(dist = Dist.CLIENT)`) holds client-only code such as the config screen and client setup. Keep client classes (`net.minecraft.client.*`) out of common code so dedicated servers don't crash.
- **Two event buses.** Lifecycle and registration events go on the mod bus (`modEventBus.addListener`). Gameplay events go on `NeoForge.EVENT_BUS` (`register(this)` plus `@SubscribeEvent`, or `@EventBusSubscriber`).
- **Config.** `Config.java` builds a `ModConfigSpec`. Config option translations belong in `assets/terresliees/lang/en_us.json`, which the auto-generated config screen uses.
- **Village economy** (`fr.terresliees.economy`): plain data, no entities. `EconomyData` is a `SavedData` on the overworld (`data/terresliees_economy.dat`) holding one `VillageEconomy` per MineColonies colony, keyed by `VillageId` (dimension + colony id, since colony ids are only unique per dimension). Get it server-side with `EconomyData.get(server)`. Every mutator must call `onChange` (which is `setDirty`) or the change is not saved. Amounts are `long`, never floating point. Bump `DATA_VERSION` and convert in `load()` when the save format changes; never rename `Specialty` values (stored by name). Each village gets a name once, at creation, from `VillageNames` (a temporary fixed list, to be replaced by origin-based names); it is saved, not recomputed. Always go through `VillageService.getOrCreate(level, colony)` (not `EconomyData` directly): it creates the village and runs `ResourceAnalyzer` once if the land has not been analysed yet. `VillageService` also subscribes to MineColonies' own event bus (`IMinecoloniesAPI.getInstance().getEventBus()`, colony created/deleted), registered in common setup. `ResourceAnalyzer` only uses block/biome tags from the config (mod-agnostic) and never loads chunks. Natural resources (what the land offers) are separate from stocks (what the village holds). `SpecialtyRules` picks the specialty after the analysis (natural resources grouped by configurable item tags, scored with per-specialty weights) and maps colony citizen count to a level 1-3; levels only go up (`raiseLevelTo`), and each level unlocks a `TradeTier`. The level is refreshed on MineColonies' citizen-added event. Productions are computed, never edited: `ProductionRules` gives each worker of a producing job (config `production.jobSpecialties`, job id -> specialty) a daily amount (`unitsPerWorkerPerDay` x tool factor x food factor, rounded down: no required tool in its inventory = 0, tool quality read from the tier's `incorrect_for_*` block tag; food factor from MineColonies saturation 0-20), summed per specialty and split over the village's natural resources of that specialty (largest-remainder split, so totals are exact). `DailyEconomy` checks the overworld day number each server tick and, when it changes, runs `getOrCreate` + `applyProduction` for every MineColonies colony (colony data stays in memory, so far-away villages keep producing). Stocks only grow through production, so a village can only sell what it produced. Money between villages is only a number: move goods and money together with `VillageTrade.trade` (checks everything, then applies all four changes; never creates or destroys money; overflow-safe), not with separate deposit/withdraw/stock calls. New villages start with `money.startingTreasury`. `ValueRules` gives each resource a base value (config `values.baseValues`: exact item first, then first matching `#tag` in list order, then `defaultValue`); it is the GDP unit and the starting point of future prices. Each day `DailyEconomy` computes GDP = sum(production x base value) and pays `taxRatePercent` of it into the treasury (money created for now; salaries come in step 8), and stores the last day's GDP and taxes on the village. Money and stock arithmetic uses `Math.addExact`/`multiplyExact`. Salaries (`SalaryRules.payDay`, run daily after taxes) form a closed circuit: savings of gone citizens return to the treasury, the treasury pays each adult's salary (job base salary x (1 + experienceBonusPercent x best MineColonies skill level)) into a virtual per-citizen wallet stored on the village (pro rata if the treasury is short, shortfall recorded as unpaid), then each adult pays rent (if housed), food and `spendingPercent` of the rest back to the treasury. Treasury + wallets is constant during a pay day (`SalaryRules.totalMoney`); wallet mutators are package-private so only `SalaryRules` moves that money. `VillageService.citizenPays(colony)` builds the input from MineColonies; tests pass hand-made `CitizenPay` lists. Emeralds only appear in player trades (trading post, step 11).
- **Debug command** (`fr.terresliees.command.VillageDebugCommand`, operators only): `/terresliees village here|<colonyId> info|workers|citizens|analyze|rename|treasury|stock|level|specialty ...` shows and edits a village's economy; `/terresliees runday` runs one economy day for all villages; `/terresliees value <item>` shows an item's base value and its source; `/terresliees trade <sellerId> <buyerId> <item> <amount> <unitPrice>` trades between two villages. Test villages (`/terresliees testvillage create [name] | list | remove <id>`) are fictitious villages with no colony, for testing trades: they have negative ids (`VillageId.isTest()`; MineColonies ids start at 1), are addressed with the same commands (`village -1 info`, `trade 1 -1 ...`), have no natural resources and never produce (`DailyEconomy` only iterates real colonies). Code that needs a colony must handle villages without one. It only accepts existing MineColonies colonies. Use it to check economy changes in game.
- Mappings are Mojang official names plus Parchment parameter names (versions in `gradle.properties`).
- Access transformers are picked up automatically from `src/main/resources/META-INF/accesstransformer.cfg` if that file exists.
- Use `localRuntime` instead of `runtimeOnly` for dev-only runtime mods, so they aren't published as dependencies.

## References

- NeoForge docs: https://docs.neoforged.net/
- ModDevGradle: https://github.com/neoforged/ModDevGradle
