package buildcraft.api.v2.recipe;

import java.util.Objects;

import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.ItemLike;

/** Loader-neutral counted ingredient used by BuildCraft recipe APIs. */
public final class CountedIngredient {
    private final Ingredient ingredient;
    private final TagKey<Item> tag;
    private final ItemStack exactStack;
    private final int count;

    private CountedIngredient(Ingredient ingredient, TagKey<Item> tag, ItemStack exactStack, int count) {
        if (ingredient == null && tag == null) throw new NullPointerException("ingredient/tag");
        this.ingredient = ingredient;
        this.tag = tag;
        this.exactStack = exactStack;
        if (count <= 0) throw new IllegalArgumentException("count must be > 0");
        this.count = count;
    }

    public static CountedIngredient of(Ingredient ingredient, int count) {
        return new CountedIngredient(ingredient, null, null, count);
    }

    public static CountedIngredient of(ItemLike item, int count) {
        return of(Ingredient.of(Objects.requireNonNull(item, "item")), count);
    }

    public static CountedIngredient of(ItemStack stack, int count) {
        Objects.requireNonNull(stack, "stack");
        if (stack.isEmpty()) throw new IllegalArgumentException("stack must not be empty");
        ItemStack exactStack = stack.copy();
        return new CountedIngredient(Ingredient.of(stack.getItem()), null, exactStack, count);
    }

    public static CountedIngredient of(TagKey<Item> tag, int count) {
        // Keep the key itself rather than the currently-bound HolderSet. Addons may register definitions before
        // datapack tags are bound, and tags may be rebound on reload. ingredient() resolves the live set on demand.
        return new CountedIngredient(null, Objects.requireNonNull(tag, "tag"), null, count);
    }

    @SuppressWarnings("unchecked")
    public Ingredient ingredient() {
        if (tag == null) return ingredient;
        HolderSet<Item> values = BuiltInRegistries.ITEM.get(tag)
            .map(set -> (HolderSet<Item>) set)
            .orElseGet(() -> HolderSet.emptyNamed(BuiltInRegistries.ITEM, tag));
        return Ingredient.of(values);
    }
    public int count() { return count; }

    /** Exact stack constraint, or an empty stack for an ordinary ingredient. */
    public ItemStack exactStack() { return exactStack == null ? ItemStack.EMPTY : exactStack.copy(); }

    /** Test item identity and components without imposing the required count. */
    public boolean matchesItem(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (exactStack != null) return ItemStack.isSameItemSameComponents(stack, exactStack);
        if (tag != null) return stack.is(tag);
        return ingredient.test(stack);
    }

    public static boolean sameItemAndData(ItemStack first, ItemStack second) {
        return first != null && second != null && ItemStack.isSameItemSameComponents(first, second);
    }

    public boolean test(ItemStack stack) {
        return matchesItem(stack) && stack.getCount() >= count;
    }
}
