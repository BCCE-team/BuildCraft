package buildcraft.lib.recipe;
import com.google.gson.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.Ingredient;
public final class LegacyRecipeJson {
    private LegacyRecipeJson() {}
    public static Ingredient ingredient(JsonElement json) {
        return Ingredient.fromJson(normalize(json));
    }
    public static JsonElement normalize(JsonElement json) {
        if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()) {
            String name = json.getAsString(); JsonObject value = new JsonObject();
            value.addProperty(name.startsWith("#") ? "tag" : "item", name.startsWith("#") ? name.substring(1) : name); return value;
        }
        if (json.isJsonArray()) { JsonArray result = new JsonArray(); json.getAsJsonArray().forEach(x -> result.add(normalize(x))); return result; }
        return json;
    }
    public static ItemStack stack(JsonObject json, boolean readNbt, boolean ignored) {
        String id = json.has("item") ? json.get("item").getAsString() : json.get("id").getAsString();
        Item item = BuiltInRegistries.ITEM.getOptional(new ResourceLocation(id)).orElseThrow(() -> new JsonParseException("Unknown item " + id));
        int count = json.has("count") ? json.get("count").getAsInt() : 1;
        if (item == Items.AIR || count < 1 || count > 64) throw new JsonParseException("Invalid recipe output " + id);
        ItemStack result = new ItemStack(item, count);
        if (readNbt && json.has("nbt")) try {
            JsonElement nbt = json.get("nbt"); result.setTag(TagParser.parseTag(nbt.isJsonPrimitive() ? nbt.getAsString() : nbt.toString()));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) { throw new JsonParseException("Invalid item NBT", ex); }
        return result;
    }
}