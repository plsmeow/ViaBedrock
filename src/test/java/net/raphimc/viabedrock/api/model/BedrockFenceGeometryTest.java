package net.raphimc.viabedrock.api.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BedrockFenceGeometryTest {

    @Test
    void preservesConnectionsHeightAndSeparateCollisionArms() {
        for (int mask = 0; mask < 16; mask++) {
            final var geometry = new BedrockFenceGeometry((mask & 1) != 0, (mask & 2) != 0, (mask & 4) != 0, (mask & 8) != 0);
            final var boxes = geometry.collisionBoxes(-11, 90, 12);
            assertEquals((mask & 5) != 0 && (mask & 10) != 0 ? 2 : 1, boxes.size());
            for (final var box : boxes) {
                assertEquals(90, box.minY());
                assertEquals(91.5F, box.maxY());
            }
            final var outline = geometry.outline(-11, 90, 12);
            final var camera = geometry.cameraCollision(-11, 90, 12);
            assertEquals((mask & 8) != 0 ? -11 : -10.625F, outline.minX());
            assertEquals((mask & 2) != 0 ? -10 : -10.375F, outline.maxX());
            assertEquals((mask & 1) != 0 ? 12 : 12.375F, outline.minZ());
            assertEquals((mask & 4) != 0 ? 13 : 12.625F, outline.maxZ());
            assertEquals(91, outline.maxY());
            assertEquals(91.5F, camera.maxY());
            assertEquals(outline.minX(), camera.minX());
            assertEquals(outline.maxZ(), camera.maxZ());
        }
    }

    @Test
    void keepsCollisionGapInsideTheOutlineEnvelopeAndNativeAppendOrder() {
        final var fence = new BedrockFenceGeometry(true, true, false, false);
        final var boxes = fence.collisionBoxes(0, 0, 0);
        assertEquals(new BedrockFenceGeometry.Box(0.375F, 0, 0, 0.625F, 1.5F, 0.625F), boxes.getFirst());
        assertEquals(new BedrockFenceGeometry.Box(0.375F, 0, 0.375F, 1, 1.5F, 0.625F), boxes.getLast());
        assertTrue(boxes.stream().noneMatch(box -> box.minX() < 0.8F && 0.8F < box.maxX() && box.minZ() < 0.1F && 0.1F < box.maxZ()));
        assertEquals(new BedrockFenceGeometry.Box(0.375F, 0, 0, 1, 1, 0.625F), fence.outline(0, 0, 0));
    }

    @Test
    void roundsWorldBoundsBeforeDroppingCollapsedCollisionBoxes() {
        final var fence = new BedrockFenceGeometry(false, false, false, false);
        assertTrue(fence.collisionBoxes(16_777_216, 0, 0).isEmpty());
        assertEquals(16_777_216F, fence.outline(16_777_216, 0, 0).minX());
        assertEquals(16_777_216F, fence.outline(16_777_216, 0, 0).maxX());
    }

}
