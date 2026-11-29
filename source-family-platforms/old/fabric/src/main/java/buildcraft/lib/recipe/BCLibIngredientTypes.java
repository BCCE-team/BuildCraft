package buildcraft.lib.recipe;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
public final class BCLibIngredientTypes {
    private static void writeStack(JsonObject json, ItemStack stack) {
        json.addProperty("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        json.addProperty("count",stack.getCount()); if(stack.hasTag())json.addProperty("nbt",stack.getTag().toString());
    }
    public static final CustomIngredientSerializer<LegacyStrictNbtIngredient> STRICT_NBT=new CustomIngredientSerializer<>() {
        public ResourceLocation getIdentifier(){return new ResourceLocation("buildcraftlib","strict_nbt");}
        public LegacyStrictNbtIngredient read(JsonObject json){return new LegacyStrictNbtIngredient(LegacyRecipeJson.stack(json,true,true));}
        public void write(JsonObject json,LegacyStrictNbtIngredient value){writeStack(json,value.template());}
        public LegacyStrictNbtIngredient read(FriendlyByteBuf buf){return new LegacyStrictNbtIngredient(buf.readItem());}
        public void write(FriendlyByteBuf buf,LegacyStrictNbtIngredient value){buf.writeItem(value.template());}
    };
    public static final CustomIngredientSerializer<ExactComponentsIngredient> EXACT_COMPONENTS=new CustomIngredientSerializer<>() {
        public ResourceLocation getIdentifier(){return new ResourceLocation("buildcraftlib","exact_components");}
        public ExactComponentsIngredient read(JsonObject json){return new ExactComponentsIngredient(LegacyRecipeJson.stack(json,true,true));}
        public void write(JsonObject json,ExactComponentsIngredient value){writeStack(json,value.template());}
        public ExactComponentsIngredient read(FriendlyByteBuf buf){return new ExactComponentsIngredient(buf.readItem());}
        public void write(FriendlyByteBuf buf,ExactComponentsIngredient value){buf.writeItem(value.template());}
    };
    private static boolean registered;
    public static synchronized void register(){if(registered)return;CustomIngredientSerializer.register(STRICT_NBT);CustomIngredientSerializer.register(EXACT_COMPONENTS);LegacyNbtShapedRecipe.register();registered=true;}
}