//? source if >=1.21.11
package buildcraft.lib.compat;

import com.mojang.authlib.GameProfile;
import java.lang.reflect.Method;
import java.util.UUID;

/** Compatibility accessors for Mojang's record-style GameProfile fields in 1.21.11. */
public final class GameProfileCompat {
    private GameProfileCompat() {
    }

    public static UUID id(GameProfile profile) {
        if (profile == null) {
            return null;
        }
        Object value = call(profile, ID);
        return value instanceof UUID uuid ? uuid : null;
    }

    public static String name(GameProfile profile) {
        if (profile == null) {
            return null;
        }
        Object value = call(profile, NAME);
        return value instanceof String name ? name : null;
    }

    // Resolve both spellings once per concrete class. Keep the invocation fallback: even a
    // present primary accessor may fail on a particular instance. Cache methods, never profile values.
    private static final ClassValue<Method[]> ID = accessors("id", "getId");
    private static final ClassValue<Method[]> NAME = accessors("name", "getName");

    private static ClassValue<Method[]> accessors(String first, String fallback) {
        return new ClassValue<>() {
            @Override
            protected Method[] computeValue(Class<?> type) {
                Method primary = find(type, first);
                Method secondary = find(type, fallback);
                if (primary == null) return secondary == null ? new Method[0] : new Method[] { secondary };
                return secondary == null ? new Method[] { primary } : new Method[] { primary, secondary };
            }
        };
    }

    private static Method find(Class<?> type, String name) {
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static Object call(GameProfile profile, ClassValue<Method[]> accessors) {
        for (Method method : accessors.get(profile.getClass())) {
            try {
                return method.invoke(profile);
            } catch (ReflectiveOperationException ignored) {
                // Preserve fallback on invocation failure, not just on missing methods.
            }
        }
        return null;
    }
}
