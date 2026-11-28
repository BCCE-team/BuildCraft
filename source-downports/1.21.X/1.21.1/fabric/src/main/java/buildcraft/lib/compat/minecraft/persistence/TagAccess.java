package buildcraft.lib.compat.minecraft.persistence;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;

/** Minecraft NBT accessor cliff. Keep version branches here, not in machine serializers. */
final class TagAccess {
    private TagAccess() {}
    static boolean contains(CompoundTag tag, String key, int expectedType) {
        Tag value = tag.get(key);
        return value != null && (expectedType == 99 ? value instanceof NumericTag : value.getId() == expectedType);
    }
    static boolean getBoolean(CompoundTag tag, String key) { return tag.getBoolean(key); }
    static byte getByte(CompoundTag tag, String key) { return tag.getByte(key); }
    static short getShort(CompoundTag tag, String key) { return tag.getShort(key); }
    static int getInt(CompoundTag tag, String key) { return tag.getInt(key); }
    static long getLong(CompoundTag tag, String key) { return tag.getLong(key); }
    static float getFloat(CompoundTag tag, String key) { return tag.getFloat(key); }
    static double getDouble(CompoundTag tag, String key) { return tag.getDouble(key); }
    static String getString(CompoundTag tag, String key) { return tag.getString(key); }
    static byte[] getByteArray(CompoundTag tag, String key) { return tag.getByteArray(key); }
    static int[] getIntArray(CompoundTag tag, String key) { return tag.getIntArray(key); }
    static long[] getLongArray(CompoundTag tag, String key) { return tag.getLongArray(key); }
    static CompoundTag getCompound(CompoundTag tag, String key) { return tag.getCompound(key); }
    static ListTag getList(CompoundTag tag, String key, int type) { return tag.getList(key, type); }
    static UUID getUUID(CompoundTag tag, String key) { return tag.getUUID(key); }
    static boolean hasUUID(CompoundTag tag, String key) { return tag.hasUUID(key); }
    static void putUUID(CompoundTag tag, String key, UUID value) { tag.putUUID(key, value); }
}
