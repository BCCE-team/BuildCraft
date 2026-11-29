package buildcraft.robotics.internal;

import buildcraft.lib.internal.core.BlockIndex;
import net.minecraft.nbt.CompoundTag;
//? if >=1.21.11 {
/*?
import buildcraft.lib.compat.NbtCompat;
?*/
//?}

/** Reads a reserved target after the caller has checked that its NBT key exists. */
public final class RobotBlockTargetReader {
    private RobotBlockTargetReader() { }

    public static BlockIndex read(CompoundTag nbt, String key) {
        //? if <1.21.11 {
        return new BlockIndex(nbt.getCompound(key));
        //?} else {
        /*?
        return new BlockIndex(NbtCompat.getCompound(nbt, key));
        ?*/
        //?}
    }
}
