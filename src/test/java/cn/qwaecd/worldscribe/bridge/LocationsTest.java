package cn.qwaecd.worldscribe.bridge;

import cn.qwaecd.worldscribe.api.Position;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.BlockResolver;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LocationsTest {
    private static final String DIM = "minecraft:overworld";
    private static final String SCHEME = "test:plot_v1";
    private static final BlockPos INPUT = new BlockPos(5, 6, 7);
    private static final Position WORLD = Position.world(DIM, 5, 6, 7);
    private static final Position LOCAL = new Position(DIM, SCHEME, "ship", 1, 2, 3);
    private static final BlockResolver CLAIM = (level, input) ->
            new BlockResolver.Local("ship", new BlockPos(1, 2, 3), () -> input);

    @Test void groundNeedsNeitherResolverNorSample() {
        var empty = new Locations(Map.of(), Set.of(), true);
        var absent = new Locations(Map.of(SCHEME, (l, p) -> BlockResolver.NotApplicable.INSTANCE), Set.of(), true);
        var ground = new BlockLocation(WORLD, null);
        assertEquals(ground, empty.resolve(null, DIM, INPUT, true));
        assertEquals(ground, absent.resolve(null, DIM, INPUT, true));
    }

    @Test void lookupAndDisabledSamplingNeverProjectAndPastSamplesStayFrozen() {
        var projections = new AtomicInteger();
        BlockResolver resolver = (l, p) -> new BlockResolver.Local("ship", new BlockPos(1, 2, 3), () -> {
            projections.incrementAndGet();
            return p;
        });
        var off = new Locations(Map.of(SCHEME, resolver), Set.of(), false);
        assertEquals(new BlockLocation(LOCAL, null), off.resolve(null, DIM, INPUT, true));
        var on = new Locations(Map.of(SCHEME, resolver), Set.of(SCHEME), true);
        assertEquals(new BlockLocation(LOCAL, null), on.resolve(null, DIM, INPUT, false));
        assertEquals(0, projections.get());
        var sample = on.resolve(null, DIM, INPUT, true);
        assertEquals(new BlockLocation(LOCAL, WORLD), sample);
        assertEquals(LOCAL, on.resolve(null, DIM, INPUT.east(5), false).primary());
        assertEquals(1, projections.get());
    }

    @Test void projectionFailureKeepsOnlyThePrimaryAndReportsLoss() {
        var broken = new Locations(Map.of(SCHEME, (l, p) -> new BlockResolver.Local("ship",
                new BlockPos(1, 2, 3), () -> { throw new IllegalStateException("no pose"); })), Set.of(), true);
        assertEquals(new BlockLocation(LOCAL, null), broken.resolve(null, DIM, INPUT, true));
        assertTrue(broken.status().contains(SCHEME + "/sample=1"));
    }

    @Test void noWorldFallbackOnMissingUnknownConflictingMalformedOrThrowingResolvers() {
        reject(new Locations(Map.of(), Set.of(SCHEME), false), "missing");
        reject(new Locations(Map.of(SCHEME, CLAIM, "other:cell", CLAIM), Set.of(), true), "conflict");
        for (BlockResolver failure : new BlockResolver[] {
                (l, p) -> new BlockResolver.Unresolved("unloaded"),
                (l, p) -> null, (l, p) -> new BlockResolver.Local("", INPUT, null),
                (l, p) -> { throw new IllegalStateException("error"); }}) {
            reject(new Locations(Map.of(SCHEME, failure, "other:cell", CLAIM), Set.of(), true), SCHEME);
        }
    }

    private void reject(Locations policy, String source) {
        for (boolean sample : new boolean[]{true, false}) {
            assertThrows(BlockLocation.Unresolved.class, () -> policy.resolve(null, DIM, INPUT, sample));
        }
        assertTrue(policy.status().contains(source + "=2"));
    }
}
