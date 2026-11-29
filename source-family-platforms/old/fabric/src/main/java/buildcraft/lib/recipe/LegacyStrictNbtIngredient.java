package buildcraft.lib.recipe;
import com.google.gson.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredient;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import java.util.List;
public final class LegacyStrictNbtIngredient implements CustomIngredient {
    private final ItemStack template;
    public LegacyStrictNbtIngredient(ItemStack stack) { if (stack.isEmpty()) throw new IllegalArgumentException("Empty ingredient"); template=stack.copy(); }
    ItemStack template() {return template.copy();}
    public boolean test(ItemStack stack) {return stack != null && !stack.isEmpty() && ItemStack.isSameItemSameTags(template,stack);}
    public List<ItemStack> getMatchingStacks(){return List.of(template.copy());}
    public boolean requiresTesting(){return true;}
    public CustomIngredientSerializer<?> getSerializer(){return BCLibIngredientTypes.STRICT_NBT;}
}