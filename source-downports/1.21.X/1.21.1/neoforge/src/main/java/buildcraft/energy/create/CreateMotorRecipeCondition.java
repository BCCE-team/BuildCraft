package buildcraft.energy.create;

import buildcraft.energy.BCEnergy;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Skip Create ingredient resolution when an unsupported version or no Create is loaded. */
@EventBusSubscriber(modid = BCEnergy.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class CreateMotorRecipeCondition implements ICondition {
    private static final CreateMotorRecipeCondition INSTANCE = new CreateMotorRecipeCondition();
    private static final MapCodec<CreateMotorRecipeCondition> CODEC = MapCodec.unit(INSTANCE);

    @Override public boolean test(IContext context) { return CreateMotorRegistration.available(); }
    @Override public MapCodec<? extends ICondition> codec() { return CODEC; }

    @SubscribeEvent public static void register(RegisterEvent event) {
        event.register(NeoForgeRegistries.Keys.CONDITION_CODECS,
            ResourceLocation.fromNamespaceAndPath(BCEnergy.MODID, "create_motor_available"), () -> CODEC);
    }
}
