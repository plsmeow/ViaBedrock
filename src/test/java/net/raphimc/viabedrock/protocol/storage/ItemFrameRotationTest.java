package net.raphimc.viabedrock.protocol.storage;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ItemFrameRotationTest {

    @Test
    void convertsBedrockRotationDegreesToJavaFrameSteps() {
        // The native client turns a sword in a frame with ItemRotation 45 one eighth turn clockwise.
        assertEquals(0, EntityTracker.javaItemFrameRotation(0F, false));
        assertEquals(1, EntityTracker.javaItemFrameRotation(45F, false));
        assertEquals(7, EntityTracker.javaItemFrameRotation(315F, false));
        assertEquals(0, EntityTracker.javaItemFrameRotation(360F, false));
    }

    @Test
    void convertsMapRotationToJavaQuarterTurns() {
        assertEquals(1, EntityTracker.javaItemFrameRotation(90F, true));
        assertEquals(3, EntityTracker.javaItemFrameRotation(270F, true));
    }

}
