package buildcraft.lib.recipe;
import java.util.List;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredient;
import net.fabricmc.fabric.api.recipe.v1.ingredient.CustomIngredientSerializer;
import net.minecraft.world.item.ItemStack;
/** On 1.20.1 the complete item identity is item plus NBT, not Data Components. */
public final class ExactComponentsIngredient implements CustomIngredient {
    private final ItemStack template;
    public ExactComponentsIngredient(ItemStack stack){if(stack.isEmpty())throw new IllegalArgumentException("Empty ingredient");template=stack.copy();template.setCount(1);}
    ItemStack template(){return template.copy();}
    public boolean test(ItemStack stack){return stack!=null&&!stack.isEmpty()&&ItemStack.isSameItemSameTags(template,stack);}
    public List<ItemStack> getMatchingStacks(){return List.of(template.copy());}
    public boolean requiresTesting(){return true;}
    public CustomIngredientSerializer<?> getSerializer(){return BCLibIngredientTypes.EXACT_COMPONENTS;}
}