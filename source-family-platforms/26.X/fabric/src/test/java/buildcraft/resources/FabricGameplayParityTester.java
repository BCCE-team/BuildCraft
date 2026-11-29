/* Copyright (c) 2026 the BuildCraft Community Edition contributors.
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
 */
package buildcraft.resources;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * Standalone resource/source guards for confirmed Fabric parity regressions.
 * Use the recipe schema and output representation of the materialized target.
 * These deliberately avoid bootstrapping Minecraft and Fabric's registries in
 * a plain JVM; gameplay still needs integration tests with both loaders.
 */
public class FabricGameplayParityTester {
    private static JsonObject recipe(String path) throws IOException {
        return JsonParser.parseString(Files.readString(Path.of("src/main/resources", path)))
            .getAsJsonObject();
    }

    private static String ingredientItem(JsonElement ingredient) {
        //? if <1.21.11 {
        /*?
        return ingredient.getAsJsonObject().get("item").getAsString();
        ?*/
        //? } else {
        return ingredient.getAsString();
        //? }
    }

    @Test
    void lensIngredientsAndGroupMatchMainBuild() throws IOException {
        JsonObject filter = recipe("data/buildcraftsilicon/recipe/assembly/lens/lens_filter.json");
        JsonObject regular = recipe("data/buildcraftsilicon/recipe/assembly/lens/lens_regular.json");
        Assertions.assertEquals("buildcraftsilicon:lens_filters", filter.get("group").getAsString());
        Assertions.assertEquals("minecraft:glass", ingredientItem(filter.getAsJsonArray("ingredients").get(0)));
        Assertions.assertEquals("minecraft:glass", ingredientItem(regular.getAsJsonArray("ingredients").get(0)));
    }

    @Test
    void brickGateIngredientsMatchMainBuild() throws IOException {
        JsonObject clay = recipe("data/buildcraftsilicon/recipe/plug_gate_create/clay_brick_no_modifier.json");
        JsonObject nether = recipe("data/buildcraftsilicon/recipe/plug_gate_create/nether_brick_no_modifier.json");
        Assertions.assertEquals("minecraft:brick", ingredientItem(clay.getAsJsonObject("key").get("m")));
        Assertions.assertEquals("minecraft:nether_brick", ingredientItem(nether.getAsJsonObject("key").get("m")));
    }

    @Test
    void assemblyOutputUsesTargetRepresentationAndPreservesNonDamageableVariants() throws IOException {
        String java = Files.readString(Path.of("src/main/java/buildcraft/lib/recipe/AssemblyRecipe.java"));
        //? if mc_26_x {
        Assertions.assertTrue(java.contains("private final LegacyResult deferredResult;"));
        Assertions.assertTrue(java.contains("private ItemStackTemplate resultTemplate()"));
        Assertions.assertTrue(java.contains("new ItemStack(item).isDamageableItem()"));
        Assertions.assertTrue(java.contains("return ImmutableSet.of(resultTemplate().create());"));
        Assertions.assertTrue(java.contains("patch.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));"));
        //? } else {
        /*?
        // 1.21.X decodes an ItemStack directly and copies it for each output.
        // Unlike 26.X it does not need the deferred ItemStackTemplate codec.
        Assertions.assertTrue(java.contains("private static final Codec<ItemStack> LEGACY_RESULT_CODEC"));
        Assertions.assertTrue(java.contains("this.output = output.copy();"));
        Assertions.assertTrue(java.contains("? ImmutableSet.of(output.copy())"));
        Assertions.assertTrue(java.contains("return hasRequiredInputs(input) ? output.copy() : ItemStack.EMPTY;"));
        Assertions.assertTrue(java.contains("if (tag.contains(\"Damage\") && stack.isDamageableItem()) {"));
        Assertions.assertTrue(java.contains("tag.remove(\"Damage\");"));
        Assertions.assertTrue(java.contains("stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));"));
        ?*/
        //? }
    }

    @Test
    void permissionsAndCompressedNbtLimitsRemainEnforced() throws IOException {
        String interaction = Files.readString(Path.of(
            "src/main/java/buildcraft/lib/internal/api/v2/BlockInteractionServiceImpl.java"));
        String squish = Files.readString(Path.of(
            "src/main/java/buildcraft/lib/nbt/NbtSquishMapReader.java"));
        Assertions.assertTrue(interaction.contains("BuildCraftServices.PERMISSIONS"));
        Assertions.assertTrue(interaction.contains("WorldOperationKind.BLOCK_INTERACT"));
        Assertions.assertTrue(squish.contains("MAX_EXPANDED_BUDGET"));
        Assertions.assertTrue(squish.contains("chargeCopy(value, 0);"));
    }
}
