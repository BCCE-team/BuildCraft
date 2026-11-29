package buildcraft.lib.nbt;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
//? if >=1.21.11 {
/*?
import buildcraft.lib.compat.GameProfileCompat;
import buildcraft.lib.compat.NbtCompat;
?*/
//?}

/** The existing Id/Name ownership format used by tiles and oil springs. */
public final class LegacyGameProfileNbt {
    private LegacyGameProfileNbt() { }

    @Nullable
    public static GameProfile readGameProfile(CompoundTag nbt) {
        //? if <1.21.11 {
        UUID id = nbt.hasUUID("Id") ? nbt.getUUID("Id") : null;
        String name = nbt.contains("Name", Tag.TAG_STRING) ? nbt.getString("Name") : null;
        if (id == null && (name == null || name.isBlank())) {
            return null;
        }
        return new GameProfile(id, name);
        //?} else {
        /*?
        UUID id = NbtCompat.hasUUID(nbt, "Id") ? NbtCompat.getUUID(nbt, "Id") : null;
        String name = NbtCompat.contains(nbt, "Name", Tag.TAG_STRING) ? NbtCompat.getString(nbt, "Name") : null;
        if (id == null && (name == null || name.isBlank())) {
            return null;
        }
        return new GameProfile(id, name);
        ?*/
        //?}
    }

    public static CompoundTag writeGameProfile(GameProfile profile) {
        //? if <1.21.11 {
        CompoundTag nbt = new CompoundTag();
        if (profile.getId() != null) {
            nbt.putUUID("Id", profile.getId());
        }
        if (profile.getName() != null) {
            nbt.putString("Name", profile.getName());
        }
        return nbt;
        //?} else {
        /*?
        CompoundTag nbt = new CompoundTag();
        if (GameProfileCompat.id(profile) != null) {
            NbtCompat.putUUID(nbt, "Id", GameProfileCompat.id(profile));
        }
        if (GameProfileCompat.name(profile) != null) {
            nbt.putString("Name", GameProfileCompat.name(profile));
        }
        return nbt;
        ?*/
        //?}
    }
}
