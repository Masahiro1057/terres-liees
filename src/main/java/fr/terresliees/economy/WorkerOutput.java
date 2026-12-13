package fr.terresliees.economy;

import net.minecraft.resources.ResourceLocation;

/**
 * What one producing worker makes in a day, and why (used by the daily production and the debug command).
 *
 * @param toolFactor 0 if the worker lacks the tool of its job, otherwise the tool quality multiplier
 * @param foodFactor 0 (starving) to 1 (well fed)
 * @param units      units produced per day: unitsPerWorkerPerDay x toolFactor x foodFactor, rounded down
 */
public record WorkerOutput(int citizenId, String citizenName, ResourceLocation job, Specialty specialty,
                           double toolFactor, double foodFactor, long units) {
}
