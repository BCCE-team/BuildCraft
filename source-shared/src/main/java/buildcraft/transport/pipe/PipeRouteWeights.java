package buildcraft.transport.pipe;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.Direction;

/** Ordered pipe route weights and atomic application of routing decisions. */
final class PipeRouteWeights {
    private PipeRouteWeights() {}

    static LinkedHashMap<Direction, Long> initialRouteWeights(Iterable<Direction> candidates) {
        LinkedHashMap<Direction, Long> weights = new LinkedHashMap<>();
        for (Direction candidate : candidates) weights.putIfAbsent(Objects.requireNonNull(candidate, "candidate"), 1L);
        return weights;
    }

    static Set<Direction> activeDirections(Map<Direction, Long> weights) {
        LinkedHashSet<Direction> active = new LinkedHashSet<>();
        for (Map.Entry<Direction, Long> entry : weights.entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0) active.add(entry.getKey());
        }
        return active;
    }

    static void applyRouteDecision(Map<Direction, Long> weights, Map<Direction, Integer> decision) {
        Objects.requireNonNull(decision, "route decision");
        LinkedHashMap<Direction, Long> nextWeights = new LinkedHashMap<>(weights);
        for (Map.Entry<Direction, Integer> entry : decision.entrySet()) {
            if (!nextWeights.containsKey(entry.getKey())) continue;
            int multiplier = Objects.requireNonNull(entry.getValue(), "route weight");
            if (multiplier <= 0) {
                nextWeights.put(entry.getKey(), 0L);
            } else {
                long previous = nextWeights.get(entry.getKey());
                long next = previous > Long.MAX_VALUE / multiplier ? Long.MAX_VALUE : previous * multiplier;
                nextWeights.put(entry.getKey(), next);
            }
        }
        weights.clear();
        weights.putAll(nextWeights);
    }
}
