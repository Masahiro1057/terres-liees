package fr.terresliees.construction;

import com.ldtteam.domumornamentum.client.model.data.MaterialTextureData;
import com.ldtteam.domumornamentum.recipe.architectscutter.ArchitectsCutterRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Recipes of the starter workshop (phase 3, step 9d), read from the game (server side):
 * <ul>
 *   <li>a plain item: every crafting table and stonecutter recipe that makes it (no recipe that needs the item
 *       itself, no special recipe);</li>
 *   <li>a Domum Ornamentum block (an item with texture data): one unit of each of its texture blocks per craft, as
 *       in the architect's cutter, which makes the count of its recipe for that block.</li>
 * </ul>
 */
public final class WorkshopRecipes {

    private WorkshopRecipes() {
    }

    public static List<WorkshopRules.Recipe> forItem(ServerLevel level, ItemStack target) {
        if (!target.isComponentsPatchEmpty()) {
            return domum(level, target);
        }
        List<WorkshopRules.Recipe> result = new ArrayList<>();
        RecipeManager manager = level.getRecipeManager();
        HolderLookup.Provider registries = level.registryAccess();
        for (RecipeHolder<?> holder : manager.getAllRecipesFor(RecipeType.CRAFTING)) {
            add(holder.value(), target, registries, result);
        }
        for (RecipeHolder<?> holder : manager.getAllRecipesFor(RecipeType.STONECUTTING)) {
            add(holder.value(), target, registries, result);
        }
        return result;
    }

    private static void add(Recipe<?> recipe, ItemStack target, HolderLookup.Provider registries,
                            List<WorkshopRules.Recipe> result) {
        if (recipe.isSpecial()) {
            return;
        }
        ItemStack output = recipe.getResultItem(registries);
        if (output.isEmpty() || !output.is(target.getItem()) || !output.isComponentsPatchEmpty()) {
            return;
        }
        ResourceLocation targetId = BuiltInRegistries.ITEM.getKey(target.getItem());
        Map<List<ResourceLocation>, Integer> grouped = new LinkedHashMap<>();
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (ingredient.isEmpty()) {
                continue;
            }
            List<ResourceLocation> accepted = new ArrayList<>();
            for (ItemStack option : ingredient.getItems()) {
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(option.getItem());
                if (option.isComponentsPatchEmpty() && !accepted.contains(id)) {
                    accepted.add(id);
                }
            }
            if (accepted.isEmpty() || accepted.contains(targetId)) {
                return; // nothing usable, or a recipe going round in circles
            }
            grouped.merge(accepted, 1, Integer::sum);
        }
        if (grouped.isEmpty()) {
            return;
        }
        List<WorkshopRules.Input> inputs = new ArrayList<>();
        grouped.forEach((accepted, count) -> inputs.add(new WorkshopRules.Input(List.copyOf(accepted), count)));
        result.add(new WorkshopRules.Recipe(inputs, output.getCount()));
    }

    private static List<WorkshopRules.Recipe> domum(ServerLevel level, ItemStack target) {
        MaterialTextureData textures = MaterialTextureData.readFromItemStack(target);
        if (textures == null || textures.isEmpty()) {
            return List.of();
        }
        Map<ResourceLocation, Integer> blocks = new LinkedHashMap<>();
        for (Block block : textures.getTexturedComponents().values()) {
            Item item = block.asItem();
            if (item == Items.AIR) {
                return List.of(); // a texture with no item: cannot be made from the stock
            }
            blocks.merge(BuiltInRegistries.ITEM.getKey(item), 1, Integer::sum);
        }
        int count = 1;
        if (target.getItem() instanceof BlockItem blockItem) {
            for (RecipeHolder<?> holder : level.getRecipeManager().getRecipes()) {
                if (holder.value() instanceof ArchitectsCutterRecipe cutter && cutter.getBlock() == blockItem.getBlock()) {
                    count = Math.max(1, cutter.getCount());
                    break;
                }
            }
        }
        List<WorkshopRules.Input> inputs = new ArrayList<>();
        blocks.forEach((item, units) -> inputs.add(new WorkshopRules.Input(List.of(item), units)));
        return List.of(new WorkshopRules.Recipe(inputs, count));
    }
}
