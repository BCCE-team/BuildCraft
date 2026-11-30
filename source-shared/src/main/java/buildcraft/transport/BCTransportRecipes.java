package buildcraft.transport;

import buildcraft.lib.platform.registry.BCRegistryBinder;
import buildcraft.lib.platform.registry.BCRegistryEntry;
import buildcraft.lib.platform.registry.BCDeferredRegister;
import buildcraft.transport.recipe.PipeRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;

/** Recipe serializers owned by the transport module. */
public final class BCTransportRecipes {
    public static final BCDeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            //? if <1.21 {
            BCDeferredRegister.create("minecraft:recipe_serializer", BCTransport.MODID);
            //?} else {
            /*?
        BCDeferredRegister.create("minecraft:recipe_serializer", BCTransport.MODID);
            ?*/
            //?}

    public static final BCRegistryEntry<RecipeSerializer<PipeRecipe>> PIPE =
            //? if <1.21 {
            SERIALIZERS.register("pipe", PipeRecipe.Serializer::new);
            //?} else if >=1.21 && <26 {
            /*?
        SERIALIZERS.register("pipe", PipeRecipe.Serializer::new);
            ?*/
            //?} else {
            /*?
        SERIALIZERS.register("pipe", PipeRecipe::serializer);
            ?*/
            //?}

    private BCTransportRecipes() {
    }

    public static void preInit(BCRegistryBinder modEventBus) {
        SERIALIZERS.register(modEventBus);
    }
}
