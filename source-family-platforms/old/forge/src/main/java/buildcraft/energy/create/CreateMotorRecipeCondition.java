package buildcraft.energy.create;

import buildcraft.energy.BCEnergy;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.common.crafting.conditions.ICondition;
import net.minecraftforge.common.crafting.conditions.IConditionSerializer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;

/** Do not deserialize Create ingredient IDs unless the supported version is present. */
@Mod.EventBusSubscriber(modid = BCEnergy.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CreateMotorRecipeCondition implements ICondition {
    private static final ResourceLocation ID = new ResourceLocation(BCEnergy.MODID, "create_motor_available");

    @Override public ResourceLocation getID() { return ID; }
    @Override public boolean test(IContext context) { return CreateMotorRegistration.available(); }

    @SubscribeEvent public static void register(RegisterEvent event) {
        if (event.getRegistryKey().equals(ForgeRegistries.Keys.RECIPE_SERIALIZERS)) {
            CraftingHelper.register(new IConditionSerializer<CreateMotorRecipeCondition>() {
                @Override public void write(JsonObject json, CreateMotorRecipeCondition value) {}
                @Override public CreateMotorRecipeCondition read(JsonObject json) { return new CreateMotorRecipeCondition(); }
                @Override public ResourceLocation getID() { return ID; }
            });
        }
    }
}
