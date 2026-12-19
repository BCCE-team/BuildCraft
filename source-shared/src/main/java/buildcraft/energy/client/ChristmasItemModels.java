package buildcraft.energy.client;

import buildcraft.energy.event.ChristmasMode;

//? if <1.21.9 {
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
//?} else {
import buildcraft.lib.platform.client.ClientModelProperties;
import com.mojang.serialization.MapCodec;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemStack;
//?}

/** Local, client-only model switch; item data is unchanged. */
public final class ChristmasItemModels {
    private ChristmasItemModels() {}

    private static float active() {
        return ChristmasMode.isActive() ? 1.0F : 0.0F;
    }

//? if <1.21.9 {
    public static void register(Item item) {
//? if <1.21 {
        var property = new ResourceLocation("buildcraftenergy", "christmas_chocolate");
//?} else {
        var property = ResourceLocation.fromNamespaceAndPath("buildcraftenergy", "christmas_chocolate");
//?}
        ItemProperties.register(item, property, (stack, level, entity, seed) -> active());
    }
//?} else {
    public static void register(ClientModelProperties.Ranges properties) {
        properties.register(Identifier.fromNamespaceAndPath("buildcraftenergy", "christmas_chocolate"),
            ChocolateProperty.CODEC);
    }

    private record ChocolateProperty() implements RangeSelectItemModelProperty {
        private static final MapCodec<ChocolateProperty> CODEC = MapCodec.unit(new ChocolateProperty());

        @Override
        public float get(ItemStack stack, ClientLevel level, ItemOwner owner, int seed) {
            return active();
        }

        @Override
        public MapCodec<ChocolateProperty> type() {
            return CODEC;
        }
    }
//?}
}
