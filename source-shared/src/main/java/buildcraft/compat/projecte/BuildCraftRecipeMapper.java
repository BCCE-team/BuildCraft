//? if <=1.21.1 {
package buildcraft.compat.projecte;

import buildcraft.lib.recipe.AssemblyRecipeBasic;
import buildcraft.lib.recipe.RecipeBlacklist;
import buildcraft.silicon.BCSiliconConfig;
import buildcraft.silicon.BCSiliconItems;
import buildcraft.silicon.BCSiliconRecipes;
import buildcraft.silicon.gate.EnumGateLogic;
import buildcraft.silicon.gate.EnumGateMaterial;
import buildcraft.silicon.gate.EnumGateModifier;
import buildcraft.silicon.gate.GateVariant;
import buildcraft.silicon.plug.FacadeStateManager;
import buildcraft.silicon.recipe.FacadeAssemblyRecipes;
import buildcraft.silicon.recipe.FacadeSwapRecipe;
import buildcraft.silicon.recipe.GateLogicChangeRecipe;
import buildcraft.transport.item.ItemPipeHolder;
import buildcraft.transport.recipe.PipeRecipe;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import moze_intel.projecte.api.mapper.collector.IMappingCollector;
import moze_intel.projecte.api.mapper.recipe.INSSFakeGroupManager;
import moze_intel.projecte.api.mapper.recipe.IRecipeTypeMapper;
import moze_intel.projecte.api.mapper.recipe.RecipeTypeMapper;
import moze_intel.projecte.api.nss.NormalizedSimpleStack;
//? if >=1.20 {
import net.minecraft.core.RegistryAccess;
//?}
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
//? if >=1.21 {
import net.minecraft.world.item.crafting.RecipeHolder;
//?}
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.StainedGlassBlock;

/** PE discovers this mapper itself; no ProjectE linkage in BCCE's entry points. */
@RecipeTypeMapper(priority = 100, requiredMods = "buildcraftlib")
public final class BuildCraftRecipeMapper implements IRecipeTypeMapper {
    @Override public String getName() { return "BuildCraftRecipes"; }
    @Override public String getDescription() { return "BuildCraft assembly table, pipe, gate and facade recipes."; }
    //? if >=1.21 {
    @Override public String getTranslationKey() { return "buildcraft.projecte.recipes"; }
    //?}

    @Override public boolean canHandle(RecipeType<?> type) {
        return type == BCSiliconRecipes.ASSEMBLY_TYPE.get() || type == RecipeType.CRAFTING;
    }

    @Override
    //? if <1.20 {
    public boolean handleRecipe(IMappingCollector<NormalizedSimpleStack, Long> collector, Recipe<?> recipe,
                                INSSFakeGroupManager groups) {
        var id = recipe.getId();
    //?} else if <1.21 {
    public boolean handleRecipe(IMappingCollector<NormalizedSimpleStack, Long> collector, Recipe<?> recipe,
                                RegistryAccess registries, INSSFakeGroupManager groups) {
        var id = recipe.getId();
    //?} else {
    public boolean handleRecipe(IMappingCollector<NormalizedSimpleStack, Long> collector, RecipeHolder<?> holder,
                                RegistryAccess registries, INSSFakeGroupManager groups) {
        var recipe = holder.value();
        var id = holder.id();
    //?}
        var mapping = new RecipeMapping(collector, groups, "recipe/" + id);
        if (recipe instanceof AssemblyRecipeBasic assembly) {
            // A denied recipe is handled, but must not fall through to PE's fallback.
            if (RecipeBlacklist.isDenied("assembly_table", id)) return true;
            if (assembly instanceof FacadeAssemblyRecipes) {
                if (BCSiliconConfig.enableFacades) for (var info : FacadeStateManager.getIndexedStates()) {
                    if (!info.isVisible || info.requiredStack.isEmpty()) continue;
                    assemblyOutput(mapping, assembly, FacadeAssemblyRecipes.createFacadeStack(info, false));
                    assemblyOutput(mapping, assembly, FacadeAssemblyRecipes.createFacadeStack(info, true));
                }
            } else {
                var outputs = assembly.getOutputPreviews();
                if (outputs.isEmpty()) {
                    //? if <1.20 {
                    assemblyOutput(mapping, assembly, assembly.getResultItem());
                    //?} else {
                    assemblyOutput(mapping, assembly, assembly.getResultItem(registries));
                    //?}
                } else for (var output : outputs) assemblyOutput(mapping, assembly, output);
            }
            return true;
        }
        if (recipe instanceof PipeRecipe pipe) {
            mapPipe(mapping, pipe);
            return true;
        }
        if (recipe instanceof GateLogicChangeRecipe) {
            // Gate variants have identical cost only within one material/modifier.
            //? if <1.20 {
            // 1.19.2's legacy logic recipe has a separate NBT bug. See its fix.
            //?}
            var gate = BCSiliconItems.PLUG_GATE_ITEM.get();
            for (var material : EnumGateMaterial.VALUES) {
                for (var modifier : EnumGateModifier.VALUES) {
                    if (!material.canBeModified && modifier != EnumGateModifier.NO_MODIFIER) continue;
                    var and = gate.getStack(new GateVariant(EnumGateLogic.AND, material, modifier));
                    var or = gate.getStack(new GateVariant(EnumGateLogic.OR, material, modifier));
                    mapping.exact(and, or);
                    mapping.exact(or, and);
                }
            }
            return true;
        }
        if (recipe instanceof FacadeSwapRecipe) {
            if (BCSiliconConfig.enableFacades) for (var info : FacadeStateManager.getIndexedStates()) {
                if (!info.isVisible || info.requiredStack.isEmpty()) continue;
                var solid = FacadeAssemblyRecipes.createFacadeStack(info, false);
                var hollow = FacadeAssemblyRecipes.createFacadeStack(info, true);
                solid.setCount(1);
                hollow.setCount(1);
                mapping.exact(solid, hollow);
                mapping.exact(hollow, solid);
            }
            return true;
        }
        // Leave vanilla and other mods' crafting/cooking recipes to PE's own mappers.
        return false;
    }

    private static void assemblyOutput(RecipeMapping mapping, AssemblyRecipeBasic recipe, ItemStack output) {
        if (output == null || output.isEmpty()) return;
        var inputs = RecipeMapping.inputs();
        for (var input : recipe.getInputsFor(output)) {
            if (!mapping.ingredient(inputs, input.ingredient, input.count, false)) return;
        }
        mapping.conversion(output, inputs);
    }

    private static void mapPipe(RecipeMapping mapping, PipeRecipe pipe) {
        var ingredients = pipe.getIngredients();
        if (pipe.hasShapedBasePattern()) {
            if (ingredients.size() != 3) return;
            // Group by the *actual* color of the glass, not by a guessed item ID.
            Map<DyeColor, List<ItemStack>> glasses = new LinkedHashMap<>();
            for (var glass : RecipeMapping.choices(ingredients.get(1))) {
                DyeColor color = glass.getItem() instanceof BlockItem block
                    && block.getBlock() instanceof StainedGlassBlock stained ? stained.getColor() : null;
                glasses.computeIfAbsent(color, unused -> new ArrayList<>()).add(glass);
            }
            for (var group : glasses.entrySet()) {
                var inputs = RecipeMapping.inputs();
                if (!mapping.ingredient(inputs, ingredients.get(0), 1, true)
                    || !mapping.alternatives(inputs, group.getValue(), 1, true)
                    || !mapping.ingredient(inputs, ingredients.get(2), 1, true)) continue;
                var output = pipe.getDisplayResult();
                ItemPipeHolder.setPipeColor(output, group.getKey());
                mapping.conversion(output, inputs);
            }
        } else {
            if (ingredients.isEmpty() || ingredients.size() > 2) return;
            var sources = RecipeMapping.choices(ingredients.get(0));
            List<DyeColor> colors = new ArrayList<>();
            colors.add(null);
            colors.addAll(List.of(DyeColor.values()));
            for (var color : colors) {
                List<ItemStack> colored = new ArrayList<>();
                for (var source : sources) {
                    // Upgrades copy the input's color, and cannot use a different
                    // colored pipe as a cheaper input for the requested output.
                    if (color != null && !(source.getItem() instanceof ItemPipeHolder)) continue;
                    var stack = source.copy();
                    ItemPipeHolder.setPipeColor(stack, color);
                    if (ingredients.get(0).test(stack)) colored.add(stack);
                }
                var inputs = RecipeMapping.inputs();
                if (!mapping.alternatives(inputs, colored, 1, true)) continue;
                if (ingredients.size() == 2 && !mapping.ingredient(inputs, ingredients.get(1), 1, true)) continue;
                var output = pipe.getDisplayResult();
                ItemPipeHolder.setPipeColor(output, color);
                mapping.conversion(output, inputs);
            }
        }
    }
}
//?}
