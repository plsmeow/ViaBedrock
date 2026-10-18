package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.storage.WorldClockTracker;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

final class InitialClockStateTest {

    @Test
    void initialExplicitOverworldHonorsTheRuleReceivedAfterItsRegistry() throws Exception {
        final var tracker = new WorldClockTracker();
        initialize(tracker, "minecraft:overworld", 13_000, false);
        assertEquals(List.of(new WorldPackets.JavaClockUpdate(0, 13_000L, false)),
            WorldPackets.initialClockUpdates(tracker, registry(), 0, 5_000L, 6_000L, false));
        assertEquals(List.of(new WorldClockTracker.ClockUpdate("minecraft:overworld", 13_000L, true)), tracker.currentClocks(500));
    }

    @Test
    void explicitClockSurvivesJoinAndGameruleChangesWithoutLegacyOverwrite() throws Exception {
        final var tracker = new WorldClockTracker();
        initialize(tracker, "overworld", 72_045, true);
        assertEquals(List.of(new WorldPackets.JavaClockUpdate(0, 72_045L, false)),
            WorldPackets.initialClockUpdates(tracker, registry(), 60, 5_000L, 6_000L, true));
        assertTrue(tracker.updateDayCycle(5_020L, 0, true).isEmpty());
        assertEquals(72_045L, tracker.currentClocks(600).get(0).time());
    }

    @Test
    void unrelatedClockPreservesLegacyFallbackAndRunningTicks() throws Exception {
        final var tracker = new WorldClockTracker();
        initialize(tracker, "minecraft:the_end", 50_000, false);
        assertEquals(List.of(new WorldPackets.JavaClockUpdate(0, 6_000L, false),
                new WorldPackets.JavaClockUpdate(1, 50_040L, true)),
            WorldPackets.initialClockUpdates(tracker, registry(), 40, 5_000L, 6_000L, false));
        assertEquals(6_000L, tracker.updateDayCycle(7_000L, 0, true).orElseThrow().time());
        initialize(tracker, "minecraft:unmapped_clock", 99_000, true);
        assertEquals(List.of(new WorldPackets.JavaClockUpdate(0, 7_000L, true)),
            WorldPackets.initialClockUpdates(tracker, registry(), 0, 7_000L, 7_000L, true));
    }

    private static CompoundTag registry() {
        final var registry = new CompoundTag();
        registry.put("minecraft:overworld", new CompoundTag());
        registry.put("minecraft:the_end", new CompoundTag());
        return registry;
    }

    private static void initialize(final WorldClockTracker tracker, final String name, final int time, final boolean paused) throws Exception {
        final var payload = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.write(payload, 1);
            BedrockTypes.UNSIGNED_VAR_INT.write(payload, 1);
            BedrockTypes.UNSIGNED_VAR_LONG.write(payload, 42L);
            BedrockTypes.STRING.write(payload, name);
            BedrockTypes.VAR_INT.write(payload, time);
            Types.BOOLEAN.write(payload, paused);
            BedrockTypes.UNSIGNED_VAR_INT.write(payload, 0);
            tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, payload, null));
            assertFalse(payload.isReadable());
        } finally {
            payload.release();
        }
    }

}
