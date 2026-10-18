package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import com.viaversion.viaversion.api.type.Types;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldClockTrackerTest {

    @Test
    void daylightRuleFreezesExplicitOverworldAcrossSyncsAndResumesWithoutPausedElapsedTicks() throws Exception {
        final var tracker = new WorldClockTracker();
        final ByteBuf payload = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.write(payload, 1);
            BedrockTypes.UNSIGNED_VAR_INT.write(payload, 2);
            for (int i = 0; i < 2; i++) {
                BedrockTypes.UNSIGNED_VAR_LONG.write(payload, 42L + i);
                BedrockTypes.STRING.write(payload, i == 0 ? "minecraft:overworld" : "test:season");
                BedrockTypes.VAR_INT.write(payload, i == 0 ? 13_000 : 6_000);
                Types.BOOLEAN.write(payload, false);
                BedrockTypes.UNSIGNED_VAR_INT.write(payload, 0);
            }
            tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, payload, null), 100);
            assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", 13_000L, true),
                tracker.updateDayCycle(0L, 100, false).orElseThrow());
            assertEquals(List.of(new WorldClockTracker.ClockUpdate("minecraft:overworld", 13_000L, true),
                new WorldClockTracker.ClockUpdate("test:season", 6_400L, false)), tracker.currentClocks(500));

            payload.clear();
            BedrockTypes.UNSIGNED_VAR_INT.write(payload, 0);
            BedrockTypes.UNSIGNED_VAR_INT.write(payload, 1);
            BedrockTypes.UNSIGNED_VAR_LONG.write(payload, 42L);
            BedrockTypes.VAR_INT.write(payload, 13_000);
            Types.BOOLEAN.write(payload, false);
            assertEquals(List.of(new WorldClockTracker.ClockUpdate("minecraft:overworld", 13_000L, true)),
                tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, payload, null), 500));
            assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", 13_000L, false),
                tracker.updateDayCycle(0L, 700, true).orElseThrow());
            assertEquals(13_010L, tracker.currentClocks(710).getFirst().time());

            payload.clear();
            BedrockTypes.UNSIGNED_VAR_INT.write(payload, 0);
            BedrockTypes.UNSIGNED_VAR_INT.write(payload, 1);
            BedrockTypes.UNSIGNED_VAR_LONG.write(payload, 42L);
            BedrockTypes.VAR_INT.write(payload, 13_100);
            Types.BOOLEAN.write(payload, true);
            tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, payload, null), 710);
            tracker.updateDayCycle(0L, 720, false);
            assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", 13_100L, true),
                tracker.updateDayCycle(0L, 730, true).orElseThrow());
            assertEquals(13_100L, tracker.currentClocks(740).getFirst().time());
        } finally {
            payload.release();
        }
    }

    @Test
    void retainsLatestExplicitStateAcrossJoinAndAdvancesOnlyRunningClocks() throws Exception {
        final WorldClockTracker tracker = new WorldClockTracker();
        final ByteBuf initialization = Unpooled.buffer();
        final ByteBuf sync = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 1);
            BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 2);
            for (int i = 0; i < 2; i++) {
                BedrockTypes.UNSIGNED_VAR_LONG.write(initialization, 42L + i);
                BedrockTypes.STRING.write(initialization, i == 0 ? "minecraft:overworld" : "minecraft:the_end");
                BedrockTypes.VAR_INT.write(initialization, 48_000 + i);
                Types.BOOLEAN.write(initialization, i == 1);
                BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 0);
            }
            tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, initialization, null), 20);
            assertEquals(List.of(new WorldClockTracker.ClockUpdate("minecraft:overworld", 48_050L, false),
                new WorldClockTracker.ClockUpdate("minecraft:the_end", 48_001L, true)), tracker.currentClocks(70));
            BedrockTypes.UNSIGNED_VAR_INT.write(sync, 0);
            BedrockTypes.UNSIGNED_VAR_INT.write(sync, 1);
            BedrockTypes.UNSIGNED_VAR_LONG.write(sync, 42L);
            BedrockTypes.VAR_INT.write(sync, 72_000);
            Types.BOOLEAN.write(sync, true);
            tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, sync, null), 70);
            assertEquals(72_000L, tracker.currentClocks(7_000).get(0).time());
            tracker.setLegacyTime(200L, 1_000L, false);
            assertEquals(List.of(new WorldClockTracker.ClockUpdate("minecraft:the_end", 48_001L, true)), tracker.currentClocks(7_000));
            sync.clear();
            BedrockTypes.UNSIGNED_VAR_INT.write(sync, 0);
            BedrockTypes.UNSIGNED_VAR_INT.write(sync, 1);
            BedrockTypes.UNSIGNED_VAR_LONG.write(sync, 42L);
            BedrockTypes.VAR_INT.write(sync, 96_000);
            Types.BOOLEAN.write(sync, false);
            assertEquals(List.of(new WorldClockTracker.ClockUpdate("minecraft:overworld", 96_000L, true)),
                tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, sync, null), 7_000));
            assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", 96_000L, false),
                tracker.updateDayCycle(201L, 7_000, true).orElseThrow());
            assertTrue(tracker.currentClocks(7_010).contains(new WorldClockTracker.ClockUpdate("minecraft:overworld", 96_010L, false)));
        } finally {
            initialization.release();
            sync.release();
        }
    }

    @Test
    void pausesAndResumesTheCurrentLegacyTimeWithoutResettingDayCounts() {
        final WorldClockTracker tracker = new WorldClockTracker();
        tracker.setLegacyTime(100L, 48_001L, true);
        assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", 48_021L, true),
            tracker.updateDayCycle(120L, 0, false).orElseThrow());
        assertTrue(tracker.updateDayCycle(10_000L, 0, false).isEmpty());
        assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", 48_021L, false),
            tracker.updateDayCycle(20_000L, 0, true).orElseThrow());
        assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", 48_052L, true),
            tracker.updateDayCycle(20_031L, 0, false).orElseThrow());
    }

    @Test
    void appliesNewServerTimeWhilePausedAndKeepsUnrelatedExplicitClocksIndependent() throws Exception {
        final WorldClockTracker tracker = new WorldClockTracker();
        tracker.setLegacyTime(100L, 12_445L, true);
        assertEquals(12_445L, tracker.updateDayCycle(100L, 0, false).orElseThrow().time());
        tracker.setLegacyTime(500L, -6_000L, false);
        final ByteBuf initialization = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 1);
            BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 1);
            BedrockTypes.UNSIGNED_VAR_LONG.write(initialization, 43L);
            BedrockTypes.STRING.write(initialization, "minecraft:the_end");
            BedrockTypes.VAR_INT.write(initialization, 6_000);
            Types.BOOLEAN.write(initialization, false);
            BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 0);
            tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, initialization, null));
            assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", -6_000L, false),
                tracker.updateDayCycle(25_000L, 0, true).orElseThrow());
            assertEquals(-5_960L, tracker.updateDayCycle(25_040L, 0, false).orElseThrow().time());
        } finally {
            initialization.release();
        }
    }

    @Test
    void tracksClockIdsAcrossInitializationAndStateUpdates() throws Exception {
        final WorldClockTracker tracker = new WorldClockTracker();
        tracker.setLegacyTime(100L, 12_445L, true);
        final ByteBuf initialization = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 1); // initialize registry
            BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 2); // clocks
            BedrockTypes.UNSIGNED_VAR_LONG.write(initialization, 42L);
            BedrockTypes.STRING.write(initialization, "minecraft:overworld");
            BedrockTypes.VAR_INT.write(initialization, 18_000);
            Types.BOOLEAN.write(initialization, false);
            BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 2); // time markers
            BedrockTypes.UNSIGNED_VAR_LONG.write(initialization, 7L);
            BedrockTypes.STRING.write(initialization, "midnight");
            BedrockTypes.VAR_INT.write(initialization, 18_000);
            Types.BOOLEAN.write(initialization, true);
            BedrockTypes.INT_LE.write(initialization, 24_000);
            BedrockTypes.UNSIGNED_VAR_LONG.write(initialization, 8L);
            BedrockTypes.STRING.write(initialization, "one-shot");
            BedrockTypes.VAR_INT.write(initialization, 19_000);
            Types.BOOLEAN.write(initialization, false);
            BedrockTypes.UNSIGNED_VAR_LONG.write(initialization, 43L);
            BedrockTypes.STRING.write(initialization, "minecraft:the_end");
            BedrockTypes.VAR_INT.write(initialization, 6_000);
            Types.BOOLEAN.write(initialization, true);
            BedrockTypes.UNSIGNED_VAR_INT.write(initialization, 0); // time markers

            assertEquals(List.of(
                    new WorldClockTracker.ClockUpdate("minecraft:overworld", 18_000, false),
                    new WorldClockTracker.ClockUpdate("minecraft:the_end", 6_000, true)),
                    tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, initialization, null)));
            assertEquals(0, initialization.readableBytes());
            assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", 18_000L, true),
                tracker.updateDayCycle(200L, 0, false).orElseThrow());
        } finally {
            initialization.release();
        }

        final ByteBuf sync = Unpooled.buffer();
        try {
            BedrockTypes.UNSIGNED_VAR_INT.write(sync, 0); // sync state
            BedrockTypes.UNSIGNED_VAR_INT.write(sync, 2); // clocks
            BedrockTypes.UNSIGNED_VAR_LONG.write(sync, 43L);
            BedrockTypes.VAR_INT.write(sync, 6_100);
            Types.BOOLEAN.write(sync, true);
            BedrockTypes.UNSIGNED_VAR_LONG.write(sync, 42L);
            BedrockTypes.VAR_INT.write(sync, 1_000);
            Types.BOOLEAN.write(sync, false);

            assertEquals(List.of(
                    new WorldClockTracker.ClockUpdate("minecraft:the_end", 6_100, true),
                    new WorldClockTracker.ClockUpdate("minecraft:overworld", 1_000, true)),
                    tracker.readUpdates(new PacketWrapperImpl(ClientboundBedrockPackets.SYNC_WORLD_CLOCKS, sync, null)));
            assertEquals(0, sync.readableBytes());
            assertEquals(new WorldClockTracker.ClockUpdate("minecraft:overworld", 1_000L, false),
                tracker.updateDayCycle(300L, 0, true).orElseThrow());
        } finally {
            sync.release();
        }
    }

}
