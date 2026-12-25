package fr.terresliees.economy;

import net.minecraft.resources.ResourceLocation;

/**
 * What one producing worker makes in a day, and why (used by the daily production and the debug command).
 *
 * @param toolFactor 0 if the worker lacks the tool of its job, otherwise the tool quality multiplier
 * @param foodFactor 0 (starving) to 1 (well fed)
 * @param ageFactor   1, or aging.elderProductionPercent / 100 for an elder (phase 3, step 3)
 * @param levelFactor 1 + production.levelBonusPercent / 100 per level of its workplace above 1 (phase 3, step 9b)
 * @param seasonFactor 1, or the season's percentage / 100 for a farmer (season.SeasonRules)
 * @param units       units produced per day: unitsPerWorkerPerDay x toolFactor x foodFactor x ageFactor x
 *                    levelFactor x seasonFactor, rounded down
 */
public record WorkerOutput(int citizenId, String citizenName, ResourceLocation job, Specialty specialty,
                           double toolFactor, double foodFactor, double ageFactor, double levelFactor, double seasonFactor,
                           long units) {

    /** A worker out of season effects (season factor 1). */
    public WorkerOutput(int citizenId, String citizenName, ResourceLocation job, Specialty specialty,
                        double toolFactor, double foodFactor, double ageFactor, double levelFactor, long units) {
        this(citizenId, citizenName, job, specialty, toolFactor, foodFactor, ageFactor, levelFactor, 1.0, units);
    }

    /** A worker whose workplace is level 1 (level factor 1). */
    public WorkerOutput(int citizenId, String citizenName, ResourceLocation job, Specialty specialty,
                        double toolFactor, double foodFactor, double ageFactor, long units) {
        this(citizenId, citizenName, job, specialty, toolFactor, foodFactor, ageFactor, 1.0, units);
    }

    /** A worker who is not an elder (age factor 1). */
    public WorkerOutput(int citizenId, String citizenName, ResourceLocation job, Specialty specialty,
                        double toolFactor, double foodFactor, long units) {
        this(citizenId, citizenName, job, specialty, toolFactor, foodFactor, 1.0, units);
    }
}
