package fr.terresliees.population;

import fr.terresliees.journal.JournalEntry;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.IVisitorData;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.ModBuildings;
import com.minecolonies.api.entity.citizen.Skill;
import com.minecolonies.api.util.MessageUtils;
import com.minecolonies.core.colony.CitizenData;
import com.minecolonies.core.colony.buildings.modules.TavernBuildingModule;
import com.minecolonies.core.datalistener.RecruitmentItemsListener;
import fr.terresliees.Config;
import fr.terresliees.TerresLiees;
import fr.terresliees.economy.EconomyData;
import fr.terresliees.economy.VillageEconomy;
import fr.terresliees.economy.VillageId;
import fr.terresliees.economy.VillageService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Migrations with MineColonies (phase 3, step 10): reads the colonies for {@link MigrationRules#decideDay}, then
 * carries each decision out (step 10b, config {@code migration.realMigrations}). The villager arrives first (as a
 * visitor at the destination's tavern, or as a new citizen at its town hall when there is no tavern with room), with
 * its name, gender and skills; only then does it leave its colony. If it cannot arrive anywhere, nothing changes.
 */
public final class MigrationService {

    private MigrationService() {
    }

    /**
     * Today's migrations from the colony: decided, carried out, noted on both villages, logged and told to the
     * managers of both colonies.
     *
     * @return the migrations of the day, with their outcome
     */
    public static List<Migration> runDay(EconomyData data, IColony colony, VillageEconomy economy, long today,
                                         RandomSource random) {
        List<MigrationRules.Resident> residents = new ArrayList<>();
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            residents.add(new MigrationRules.Resident(citizen.getId(), citizen.getName(), citizen.isChild()));
        }
        List<Migration> done = new ArrayList<>();
        for (Migration decided : MigrationRules.decideDay(data, economy, residents, today, random)) {
            done.add(carryOut(data, colony, economy, decided));
        }
        return done;
    }

    /**
     * Carries a decided migration out (or only notes it if real migrations are off), then notes it on both villages
     * and tells the managers.
     *
     * @return the migration with its outcome
     */
    public static Migration carryOut(EconomyData data, IColony from, VillageEconomy origin, Migration decided) {
        Migration migration = decided;
        if (Config.MIGRATION_REAL.getAsBoolean()) {
            Migration.Outcome outcome;
            try {
                outcome = move(data, from, origin, decided);
            } catch (RuntimeException e) {
                TerresLiees.LOGGER.error("Village {}: migration of {} to {} failed", origin.getName(),
                        decided.citizenName(), decided.toName(), e);
                outcome = Migration.Outcome.STAYED;
            }
            migration = decided.withOutcome(outcome);
        }
        origin.addMigration(migration);
        Migration noted = migration;
        data.get(migration.to()).ifPresent(to -> to.addMigration(noted));
        report(from, migration);
        // Journals (step 12): the origin always; the destination when the migrant arrived there.
        String text = text(migration);
        origin.note(JournalEntry.Kind.MIGRATION, text);
        if (migration.outcome() == Migration.Outcome.TAVERN || migration.outcome() == Migration.Outcome.TOWN_HALL) {
            data.get(migration.to()).filter(to -> to != origin)
                    .ifPresent(to -> to.note(JournalEntry.Kind.MIGRATION, text));
        }
        return migration;
    }

    private static Migration.Outcome move(EconomyData data, IColony from, VillageEconomy origin, Migration migration) {
        ICitizenData citizen = from.getCitizenManager().getCivilian(migration.citizenId());
        IColony to = colonyOf(migration.to());
        VillageEconomy destination = data.get(migration.to()).orElse(null);
        if (citizen == null || to == null || to.getWorld() == null || destination == null || to == from
                || GrowthRules.atCap(destination)) { // at the cap of its buildings: no migrant (step 11)
            return Migration.Outcome.STAYED;
        }
        Welcome welcome = welcome(to);
        IBuilding tavern = welcome.tavern();
        TavernBuildingModule tavernModule = welcome.tavernModule();
        Migration.Outcome outcome = welcome.outcome();
        Long birthDay = origin.getCitizenBirthDay(citizen.getId());
        switch (outcome) {
            case TAVERN -> arriveAtTavern(to, tavern, tavernModule, citizen);
            case TOWN_HALL -> {
                ICitizenData newcomer = arriveAtTownHall(to, citizen);
                if (birthDay != null) {
                    destination.setCitizenBirthDay(newcomer.getId(), birthDay); // keeps its age
                }
            }
            default -> {
                return outcome;
            }
        }
        leaveColony(from, citizen);
        long savings = MigrationRules.onDeparture(origin, citizen.getId());
        TerresLiees.LOGGER.info("Village {}: {} left for {} ({}), savings {} returned to the treasury",
                origin.getName(), migration.citizenName(), migration.toName(), outcome, savings);
        return outcome;
    }

    /**
     * How a colony can welcome a migrant now: its tavern with the most room (null if none), the visitors there, and
     * its citizens and beds.
     */
    public record Welcome(IBuilding tavern, TavernBuildingModule tavernModule, int tavernVisitors, boolean townHall,
                          int citizens, int maxCitizens) {
        public int tavernLevel() {
            return tavern == null ? 0 : tavern.getBuildingLevel();
        }

        public Migration.Outcome outcome() {
            return MigrationRules.arrival(tavernLevel(), tavernVisitors, townHall, citizens, maxCitizens);
        }
    }

    public static Welcome welcome(IColony colony) {
        IBuilding tavern = null;
        TavernBuildingModule tavernModule = null;
        int bestRoom = 0;
        for (IBuilding building : colony.getServerBuildingManager().getBuildings().values()) {
            if (building.getBuildingType() != ModBuildings.tavern.get() || building.getBuildingLevel() <= 0) {
                continue;
            }
            TavernBuildingModule module = building.getFirstModuleOccurance(TavernBuildingModule.class);
            if (module == null) {
                continue;
            }
            int room = building.getBuildingLevel() * MigrationRules.VISITORS_PER_TAVERN_LEVEL
                    - module.getExternalCitizens().size();
            if (tavern == null || room > bestRoom) {
                tavern = building;
                tavernModule = module;
                bestRoom = room;
            }
        }
        return new Welcome(tavern, tavernModule, tavernModule == null ? 0 : tavernModule.getExternalCitizens().size(),
                colony.getServerBuildingManager().hasTownHall(), colony.getCitizenManager().getCurrentCitizenCount(),
                colony.getCitizenManager().getMaxCitizens());
    }

    /** A visitor at the tavern, like those MineColonies invites, with the migrant's identity and a cheaper cost. */
    private static void arriveAtTavern(IColony to, IBuilding tavern, TavernBuildingModule module, ICitizenData migrant) {
        IVisitorData visitor = (IVisitorData) to.getVisitorManager().createAndRegisterCivilianData();
        visitor.setBedPos(tavern.getPosition());
        visitor.setHomeBuilding(tavern);
        copyIdentity(migrant, visitor);
        RecruitmentItemsListener.RecruitCost usual = RecruitmentItemsListener.getRandomRecruitCost(tavern.getBuildingLevel());
        ItemStack cost = usual == null ? new ItemStack(Items.EMERALD) : usual.recruitItem().copy();
        cost.setCount(Math.min(cost.getMaxStackSize(), MigrationRules.recruitCount(cost.getCount())));
        visitor.setRecruitCosts(cost);
        to.getVisitorManager().spawnOrCreateCivilian(visitor, to.getWorld(), List.of(tavern.getPosition()), true);
        module.getExternalCitizens().add(visitor.getId());
    }

    /** A new citizen of the destination, appearing at its town hall. */
    private static ICitizenData arriveAtTownHall(IColony to, ICitizenData migrant) {
        ICitizenData newcomer = to.getCitizenManager().createAndRegisterCivilianData();
        copyIdentity(migrant, newcomer);
        BlockPos townHall = to.getServerBuildingManager().getTownHall().getPosition();
        to.getCitizenManager().spawnOrCreateCitizen(newcomer, to.getWorld(), townHall);
        return newcomer;
    }

    /** The citizen's skill levels, in MineColonies' order, e.g. "Athletics 5, Dexterity 3, ...". */
    public static String skills(ICitizenData citizen) {
        StringBuilder text = new StringBuilder();
        for (Skill skill : Skill.values()) {
            if (!text.isEmpty()) {
                text.append(", ");
            }
            text.append(skill.name()).append(' ').append(citizen.getCitizenSkillHandler().getLevel(skill));
        }
        return text.toString();
    }

    /**
     * The newcomer the migrant became in the colony (a visitor or a citizen with its name), or null. Used to check the
     * copy from the debug command.
     */
    public static ICitizenData findNewcomer(IColony colony, String name) {
        for (var civilian : colony.getVisitorManager().getCivilianDataMap().values()) {
            if (civilian instanceof ICitizenData data && name.equals(data.getName())) {
                return data;
            }
        }
        for (ICitizenData citizen : colony.getCitizenManager().getCitizens()) {
            if (name.equals(citizen.getName())) {
                return citizen;
            }
        }
        return null;
    }

    /** Name, gender and skills (simple genetics): the migrant stays the same person. */
    private static void copyIdentity(ICitizenData migrant, ICitizenData newcomer) {
        if (migrant instanceof CitizenData data) {
            newcomer.setGenderAndGenerateName(data.isFemale());
        }
        newcomer.setName(migrant.getName());
        newcomer.getCitizenSkillHandler().read(migrant.getCitizenSkillHandler().write());
        newcomer.markDirty(0);
        String before = skills(migrant);
        String after = skills(newcomer);
        if (before.equals(after)) {
            TerresLiees.LOGGER.info("Migration: skills of {} copied ({})", migrant.getName(), after);
        } else {
            TerresLiees.LOGGER.warn("Migration: skills of {} not copied: {} became {}", migrant.getName(), before, after);
        }
    }

    /** Takes the citizen out of its colony without killing it: no grave, no death message. */
    private static void leaveColony(IColony colony, ICitizenData citizen) {
        citizen.getEntity().ifPresent(entity -> entity.remove(Entity.RemovalReason.DISCARDED));
        if (colony.getCitizenManager().getCivilian(citizen.getId()) != null) {
            colony.getCitizenManager().removeCivilian(citizen);
        }
        for (ICitizenData other : colony.getCitizenManager().getCitizens()) {
            other.onDeath(citizen.getId()); // forget it as a sibling, partner or child
        }
    }

    private static IColony colonyOf(VillageId id) {
        return !id.hasColony() ? null : IColonyManager.getInstance().getColonyByDimension(id.colonyId(), id.dimension());
    }

    private static void report(IColony from, Migration migration) {
        String text = text(migration);
        TerresLiees.LOGGER.info("Migration day {}: {}", migration.day(), text);
        MessageUtils.format(Component.literal("[Terres Liées] " + text)).sendTo(from).forManagers();
        IColony to = colonyOf(migration.to());
        if (to != null && to != from && migration.outcome() != Migration.Outcome.STAYED
                && migration.outcome() != Migration.Outcome.DECIDED) {
            MessageUtils.format(Component.literal("[Terres Liées] " + text)).sendTo(to).forManagers();
        }
    }

    /** French sentence for the messages and the journals. */
    public static String text(Migration migration) {
        String who = migration.citizenName();
        return switch (migration.outcome()) {
            case DECIDED -> who + " veut partir vivre à " + migration.toName() + ", où l'on vit mieux.";
            case TAVERN -> who + " a quitté " + migration.fromName() + " pour " + migration.toName()
                    + " : arrivé(e) à l'auberge, en attente d'être accueilli(e).";
            case TOWN_HALL -> who + " a quitté " + migration.fromName() + " pour " + migration.toName()
                    + " : arrivé(e) à l'hôtel de ville, nouvel habitant.";
            case STAYED -> who + " voulait partir vivre à " + migration.toName()
                    + ", mais n'y a trouvé aucune place : il/elle reste.";
        };
    }
}
