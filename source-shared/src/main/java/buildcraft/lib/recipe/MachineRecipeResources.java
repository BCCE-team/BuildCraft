package buildcraft.lib.recipe;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/** Resource access for the machine recipe reload. Use remappable calls on obfuscated versions. */
final class MachineRecipeResources {
    private MachineRecipeResources() {}

    /** Vanilla's final resource selection is authoritative for recipes, not stack iteration order. */
    static Resource winningResource(ResourceManager manager, ResourceLocation id, List<Resource> stack) {
        return manager.getResource(id).orElseGet(() -> stack.get(stack.size() - 1));
    }

    //? if <26.1 {
    static Map<ResourceLocation, List<Resource>> stackedResources(ResourceManager manager, String prefix) {
        return manager.listResourceStacks(prefix, id -> true);
    }

    static String packName(Resource resource) {
        return resource.sourcePackId();
    }
    //?} else {
    /*?
    // 26.X is unobfuscated. Preserve the existing compatibility boundary for
    // the Selector-based resource listing introduced in 26.3.
    @SuppressWarnings("unchecked")
    static Map<ResourceLocation, List<Resource>> stackedResources(ResourceManager manager, String prefix) throws Exception {
        Map<ResourceLocation, List<Resource>> result = new LinkedHashMap<>();
        Method stacked = findListMethod(manager.getClass(), "listResourceStacks");
        if (stacked != null) {
            Map<ResourceLocation, ?> files = (Map<ResourceLocation, ?>) stacked.invoke(manager, prefix, acceptAll(stacked.getParameterTypes()[1]));
            for (var entry : files.entrySet()) result.put(entry.getKey(), new ArrayList<>((List<Resource>) entry.getValue()));
            return result;
        }
        Method list = findListMethod(manager.getClass(), "listResources");
        if (list == null) throw new IllegalStateException("ResourceManager cannot list resources");
        Map<ResourceLocation, ?> files = (Map<ResourceLocation, ?>) list.invoke(manager, prefix, acceptAll(list.getParameterTypes()[1]));
        for (ResourceLocation id : files.keySet()) {
            Method stack = findStackMethod(manager.getClass());
            if (stack != null) result.put(id, new ArrayList<>((List<Resource>) stack.invoke(manager, id)));
            else result.put(id, List.of((Resource) files.get(id)));
        }
        return result;
    }

    private static Method findListMethod(Class<?> manager, String name) {
        for (Method m : manager.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 2
                && m.getParameterTypes()[0] == String.class && Map.class.isAssignableFrom(m.getReturnType())) return m;
        }
        return null;
    }

    private static Method findStackMethod(Class<?> manager) {
        for (Method m : manager.getMethods()) {
            if ((m.getName().equals("getResourceStack") || m.getName().equals("getResources"))
                && m.getParameterCount() == 1 && List.class.isAssignableFrom(m.getReturnType())) return m;
        }
        return null;
    }

    private static Object acceptAll(Class<?> selector) {
        return Proxy.newProxyInstance(selector.getClassLoader(), new Class<?>[]{selector}, (self, method, args) -> {
            if (method.getReturnType() == boolean.class || method.getReturnType() == Boolean.class) return true;
            if (method.getName().equals("toString")) return "BCCE Recipe Selector";
            if (method.getName().equals("hashCode")) return System.identityHashCode(self);
            return null;
        });
    }

    static String packName(Resource resource) {
        for (String getter : List.of("sourcePackId", "sourcePackName", "getSourceName", "getSourcePackId")) {
            try { return String.valueOf(resource.getClass().getMethod(getter).invoke(resource)); }
            catch (ReflectiveOperationException ignored) { } // versions differ
        }
        return resource.getClass().getSimpleName();
    }

    ?*/
    //?}
}
