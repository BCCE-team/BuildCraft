package buildcraft.lib.recipe;
import com.google.gson.JsonObject;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
/** Vanilla shape matching and wire format; preserve the actual NBT-bearing output. */
public final class LegacyNbtShapedRecipe extends ShapedRecipe {
    private static final ShapedRecipe.Serializer VANILLA = new ShapedRecipe.Serializer();
    public static final RecipeSerializer<LegacyNbtShapedRecipe> SERIALIZER = new RecipeSerializer<>() {
        @Override public LegacyNbtShapedRecipe fromJson(ResourceLocation id, JsonObject json) {
            var shape = VANILLA.fromJson(id,json);
            return new LegacyNbtShapedRecipe(shape,LegacyRecipeJson.stack(json.getAsJsonObject("result"),true,true));
        }
        @Override public LegacyNbtShapedRecipe fromNetwork(ResourceLocation id,FriendlyByteBuf buf) {
            var shape=VANILLA.fromNetwork(id,buf);
            return new LegacyNbtShapedRecipe(shape,shape.getResultItem(null));
        }
        @Override public void toNetwork(FriendlyByteBuf buf,LegacyNbtShapedRecipe recipe) { VANILLA.toNetwork(buf,recipe); }
    };
    private LegacyNbtShapedRecipe(ShapedRecipe shape,ItemStack output) {
        super(shape.getId(),shape.getGroup(),shape.category(),shape.getWidth(),shape.getHeight(),shape.getIngredients(),output,shape.showNotification());
    }
    @Override public RecipeSerializer<?> getSerializer(){return SERIALIZER;}
    public static void register(){Registry.register(BuiltInRegistries.RECIPE_SERIALIZER,new ResourceLocation("buildcraftlib","nbt_shaped"),SERIALIZER);}
}
