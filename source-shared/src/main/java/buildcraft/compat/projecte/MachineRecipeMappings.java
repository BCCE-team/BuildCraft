//? if <=1.21.1 {
package buildcraft.compat.projecte;

import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftServices;
import buildcraft.api.v2.recipe.CountedIngredient;
import buildcraft.api.v2.recipe.ProgrammingRecipeDefinition;
import buildcraft.api.v2.recipe.StaticIntegrationRecipe;
import buildcraft.lib.recipe.RecipeBlacklist;
import buildcraft.robotics.BCRoboticsBoards;
import buildcraft.robotics.BCRoboticsItems;
import buildcraft.robotics.item.ItemRedstoneBoard;
import buildcraft.robotics.recipes.RobotIntegrationRecipe;
import java.util.ArrayList;
import java.util.List;
import moze_intel.projecte.api.mapper.collector.IMappingCollector;
import moze_intel.projecte.api.nss.NormalizedSimpleStack;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

/** Maps active API v2 machine definitions that are not Minecraft Recipe objects. */
final class MachineRecipeMappings {
    private MachineRecipeMappings() {}

    static void map(IMappingCollector<NormalizedSimpleStack, Long> collector) {
        var registry = BuildCraftApi.service(BuildCraftServices.MACHINE_RECIPES);
        var mapping = new RecipeMapping(collector, null, "api_v2");
        for (var entry : registry.assemblyRecipes()) {
            if (RecipeBlacklist.isDenied("assembly_table", entry.id())) continue;
            var recipe = entry.recipe();
            for (var output : recipe.outputPreviews()) {
                if (output == null || output.isEmpty()) continue;
                counted(mapping, output, recipe.requirements(output));
            }
        }
        for (var entry : registry.recipes(ProgrammingRecipeDefinition.class)) {
            if (RecipeBlacklist.isDenied("programming_table", entry.id())) continue;
            var board = BCRoboticsBoards.getByKey(entry.recipe().boardKey());
            if (board == BCRoboticsBoards.EMPTY) continue;
            mapping.exact(ItemRedstoneBoard.createStack(board), new ItemStack(BCRoboticsItems.REDSTONE_BOARD.get()));
        }
        for (var entry : registry.recipes(StaticIntegrationRecipe.class)) {
            if (RecipeBlacklist.isDenied("integration_table", entry.id())) continue;
            var recipe = entry.recipe();
            var output = recipe.result();
            List<CountedIngredient> ingredients = new ArrayList<>();
            ingredients.add(recipe.centerIngredient());
            ingredients.addAll(recipe.requirements(output));
            counted(mapping, output, ingredients);
        }
        for (var entry : registry.recipes(RobotIntegrationRecipe.class)) {
            if (RecipeBlacklist.isDenied("integration_table", entry.id())) continue;
            // Only the deterministic integration of a new robot and a programmed
            // board. Never equate arbitrary existing robots or battery contents.
            for (var board : BCRoboticsBoards.robotEntries()) {
                var robot = new ItemStack(BCRoboticsItems.ROBOT.get());
                var program = ItemRedstoneBoard.createStack(board);
                var input = NonNullList.<ItemStack>create();
                input.add(program.copy());
                var output = entry.recipe().output(robot.copy(), input);
                if (!output.isEmpty()) mapping.exact(output, robot, program);
            }
        }
        // Distillation/heat exchange are deliberately excluded: they are governed
        // by explicit energy-based bucket EMC, not zero-cost material conversions.
    }

    private static void counted(RecipeMapping mapping, ItemStack output, List<CountedIngredient> requirements) {
        var inputs = RecipeMapping.inputs();
        for (var input : requirements) {
            var exact = input.exactStack();
            var choices = exact.isEmpty() ? RecipeMapping.choices(input.ingredient(), input::matchesItem) : List.of(exact);
            if (!mapping.alternatives(inputs, choices, input.count(), false)) return;
        }
        mapping.conversion(output, inputs);
    }
}
//?}
