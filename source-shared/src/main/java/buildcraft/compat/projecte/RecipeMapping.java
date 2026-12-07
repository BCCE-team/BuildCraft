//? if <=1.21.1 {
package buildcraft.compat.projecte;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import moze_intel.projecte.api.mapper.collector.IMappingCollector;
import moze_intel.projecte.api.mapper.recipe.INSSFakeGroupManager;
import moze_intel.projecte.api.nss.NSSFake;
import moze_intel.projecte.api.nss.NSSItem;
import moze_intel.projecte.api.nss.NormalizedSimpleStack;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;

/** Contributes conversions to ProjectE's graph, never calculates an EMC value. */
final class RecipeMapping {
    private final IMappingCollector<NormalizedSimpleStack, Long> collector;
    private final INSSFakeGroupManager groups;
    private final String scope;
    private final Map<Set<Map<NormalizedSimpleStack, Integer>>, NormalizedSimpleStack> localGroups = new LinkedHashMap<>();
    private int nextGroup;

    RecipeMapping(IMappingCollector<NormalizedSimpleStack, Long> collector, INSSFakeGroupManager groups, String scope) {
        this.collector = collector;
        this.groups = groups;
        this.scope = scope;
    }

    static Object2IntOpenHashMap<NormalizedSimpleStack> inputs() {
        return new Object2IntOpenHashMap<>();
    }

    static List<ItemStack> choices(Ingredient ingredient) {
        return choices(ingredient, stack -> true);
    }

    static List<ItemStack> choices(Ingredient ingredient, Predicate<ItemStack> accepts) {
        if (ingredient.isEmpty()) return List.of();
        return Arrays.stream(ingredient.getItems())
            .filter(stack -> !stack.isEmpty())
            // NeoForge can represent an empty tag with a named barrier stack.
            .filter(stack -> stack.getItem() != Items.BARRIER || !stack.getHoverName().getString().startsWith("Empty Tag: "))
            .filter(ingredient::test).filter(accepts)
            .map(stack -> { ItemStack copy = stack.copy(); copy.setCount(1); return copy; })
            .toList();
    }

    private static void merge(Object2IntOpenHashMap<NormalizedSimpleStack> target, NormalizedSimpleStack item, int count) {
        int amount = Math.addExact(target.getInt(item), count);
        if (amount == 0) target.removeInt(item);
        else target.put(item, amount);
    }

    boolean ingredient(Object2IntOpenHashMap<NormalizedSimpleStack> target, Ingredient ingredient, int count, boolean crafting) {
        return alternatives(target, choices(ingredient), count, crafting);
    }

    boolean alternatives(Object2IntOpenHashMap<NormalizedSimpleStack> target, List<ItemStack> choices, int count, boolean crafting) {
        if (count <= 0 || choices.isEmpty()) return false;
        Set<Map<NormalizedSimpleStack, Integer>> alternatives = new LinkedHashSet<>();
        Set<NormalizedSimpleStack> simple = new LinkedHashSet<>();
        boolean allSimple = true;
        for (ItemStack stack : choices) {
            if (stack.isEmpty()) continue;
            var item = NSSItem.createItem(stack);
            var net = inputs();
            merge(net, item, 1);
            if (crafting) {
                //? if <1.21 {
                ItemStack remainder = stack.copy().getCraftingRemainingItem();
                //?} else {
                ItemStack remainder = buildcraft.lib.compat.ItemCompat.getCraftingRemainingItem(stack.copy());
                //?}
                if (!remainder.isEmpty()) merge(net, NSSItem.createItem(remainder), -remainder.getCount());
            }
            // A non-consumed ingredient is not a source of EMC. Do not invent a free conversion.
            if (net.isEmpty()) return true;
            alternatives.add(Map.copyOf(net));
            if (net.size() == 1 && net.getInt(item) == 1) simple.add(item);
            else allSimple = false;
        }
        if (alternatives.isEmpty()) return false;
        if (alternatives.size() == 1) {
            alternatives.iterator().next().forEach((item, amount) -> merge(target, item, Math.multiplyExact(amount, count)));
            return true;
        }
        NormalizedSimpleStack dummy;
        if (allSimple && groups != null && crafting) {
            var group = groups.getOrCreateFakeGroup(simple);
            //? if <1.21 {
            dummy = group.getA();
            if (group.getB()) for (var item : simple) {
                var single = inputs();
                single.put(item, 1);
                collector.addConversion(1, dummy, single);
            }
            //?} else {
            dummy = group.dummy();
            //?}
        } else {
            // Machine recipes are outside PE's CraftingMapper. Keep their fake
            // groups local to this mapping pass and use a BCCE-specific name.
            // Also use separate groups for crafting ingredients with remainders.
            var key = Set.copyOf(alternatives);
            dummy = localGroups.get(key);
            if (dummy == null) {
                dummy = NSSFake.create("bcce:" + scope + ":" + nextGroup++);
                localGroups.put(key, dummy);
                for (var alternative : key) {
                    var amounts = inputs();
                    alternative.forEach((item, amount) -> amounts.put(item, amount.intValue()));
                    collector.addConversion(1, dummy, amounts);
                }
            }
        }
        merge(target, dummy, count);
        return true;
    }

    boolean conversion(ItemStack output, Object2IntOpenHashMap<NormalizedSimpleStack> inputs) {
        if (output == null || output.isEmpty() || inputs.isEmpty()) return false;
        boolean hasPositive = false;
        for (int amount : inputs.values()) if (amount > 0) { hasPositive = true; break; }
        if (!hasPositive) return false;
        collector.addConversion(output.getCount(), NSSItem.createItem(output), inputs);
        return true;
    }

    boolean exact(ItemStack output, ItemStack... ingredients) {
        var amounts = inputs();
        for (ItemStack input : ingredients) {
            if (input.isEmpty()) return false;
            merge(amounts, NSSItem.createItem(input), input.getCount());
        }
        return conversion(output, amounts);
    }
}
//?}
