package net.raphimc.viabedrock.api.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class MotionFrictionTest {

    @Test
    void smallKnockbackCoastsUntilTheNativeCutoff() {
        final float friction = 0.6F * 0.91F;
        float positive = 0.002F;
        float negative = -0.002F;
        for (int tick = 0; tick < 17; tick++) {
            positive = MotionFriction.apply(positive, friction);
            negative = MotionFriction.apply(negative, friction);
            assertTrue(positive > 0F);
            assertTrue(negative < 0F);
        }
        // Original 1.26.60 friction callback after seventeen retained steps.
        assertEquals(865225741, Float.floatToRawIntBits(positive));
        assertEquals(3012709389L, Integer.toUnsignedLong(Float.floatToRawIntBits(negative)));
        assertEquals(0, Float.floatToRawIntBits(MotionFriction.apply(positive, friction)));
        assertEquals(0x80000000, Float.floatToRawIntBits(MotionFriction.apply(negative, friction)));
    }

    @Test
    void appliesTheInclusiveAxisCutoffBeforeFriction() {
        final float epsilon = 0x1.0p-23F;
        assertEquals(0, Float.floatToRawIntBits(MotionFriction.apply(epsilon, 0.91F)));
        assertEquals(0x80000000, Float.floatToRawIntBits(MotionFriction.apply(-epsilon, 0.91F)));
        assertTrue(MotionFriction.apply(Math.nextUp(epsilon), 0.91F) > 0F);
        assertTrue(MotionFriction.apply(-Math.nextUp(epsilon), 0.91F) < 0F);
        assertEquals(0F, MotionFriction.apply(Math.nextDown(epsilon), Float.NaN));
        assertTrue(Float.isNaN(MotionFriction.apply(Float.NaN, 0.91F)));
    }

}
