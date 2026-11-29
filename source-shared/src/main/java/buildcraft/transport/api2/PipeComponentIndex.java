package buildcraft.transport.api2;

import buildcraft.api.v2.pipe.PipeComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Internal, ordered index over one runtime's immutable component membership. Never caches callback results. */
final class PipeComponentIndex {
    private static final PipeComponentIndex EMPTY = new PipeComponentIndex(List.of());
    private final List<PipeComponent> components;
    private final ConcurrentMap<Class<?>, List<? extends PipeComponent>> byType;

    private PipeComponentIndex(List<PipeComponent> components) {
        this.components = List.copyOf(components);
        byType = components.isEmpty() ? null : new ConcurrentHashMap<>();
    }

    static PipeComponentIndex of(List<PipeComponent> components) {
        return components.isEmpty() ? EMPTY : new PipeComponentIndex(components);
    }

    <T extends PipeComponent> List<T> ofType(Class<T> type) {
        Objects.requireNonNull(type, "type");
        if (byType == null) return List.of();
        List<? extends PipeComponent> result = byType.get(type);
        if (result == null) {
            result = byType.computeIfAbsent(type, ignored -> {
                List<T> matches = new ArrayList<>();
                for (PipeComponent component : components) {
                    if (type.isInstance(component)) matches.add(type.cast(component));
                }
                return List.copyOf(matches);
            });
        }
        // Only lists filtered with this exact Class key are stored in the index.
        @SuppressWarnings("unchecked") List<T> typed = (List<T>) result;
        return typed;
    }
}
