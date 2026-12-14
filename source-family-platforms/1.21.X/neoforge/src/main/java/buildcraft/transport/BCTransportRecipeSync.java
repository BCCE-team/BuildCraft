//? source if >=1.21.11
package buildcraft.transport;

import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;

/** Makes server-authoritative pipe crafting recipes available to client recipe viewers. */
@EventBusSubscriber(modid = BCTransport.MODID)
public final class BCTransportRecipeSync {
    private BCTransportRecipeSync() {}

    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        // PipeRecipe uses the vanilla crafting type. NeoForge synchronizes by type,
        // not serializer; this also works when JEI is only installed on the client.
        event.sendRecipes(RecipeType.CRAFTING);
    }
}
