package net.raphimc.viabedrock.api.model;

import com.viaversion.viaversion.libs.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CustomBlockLightingTest {

    @Test
    void exponentAppliesToAmbientOcclusionBeforeDirectionalDimming() {
        // Original Bedrock 1.26.60.5 emitter 0x1468c33f3 results.
        assertEquals(0.6000000238418579F, new CustomBlockLighting(0F, true).shade(0.5F, 0.6F));
        assertEquals(0.30000001192092896F, new CustomBlockLighting(1F, true).shade(0.5F, 0.6F));
        assertEquals(0.15000000596046448F, new CustomBlockLighting(2F, true).shade(0.5F, 0.6F));
        for (float exponent : new float[]{0F, 1F, 2F}) {
            assertEquals(0.5F, new CustomBlockLighting(exponent, true).shade(1F, 0.5F));
        }
        assertEquals(0.25F, new CustomBlockLighting(2F, false).shade(0.5F, 0.8F));
        assertEquals(1F, new CustomBlockLighting(0F, false).shade(0.2F, 0.5F));
        assertEquals(0F, new CustomBlockLighting(10F, true).shade(0F, 0.8F));
    }

    @Test
    void directionalDimmingUsesTheWeightedContinuousNormal() {
        // Native dimension-0 coefficients and dimming-stage results for axis and 30-degree tilted normals.
        final float[][] normals = {
            {0F, -1F, 0F}, {0F, 1F, 0F}, {0F, 0F, -1F}, {-1F, 0F, 0F},
            {0F, 0.5F, -0.8660254F}, {0.5F, 0.8660254F, 0F}, {0.5F, -0.8660254F, 0F}, {0.8660254F, 0F, 0.5F}
        };
        final float[] expected = {
            0.5F, 1F, 0.800000011920929F, 0.6000000238418579F,
            0.8544003963470459F, 0.9165151715278625F, 0.5267826914787292F, 0.6557438373565674F
        };
        for (int i = 0; i < normals.length; i++) {
            assertEquals(expected[i], CustomBlockLighting.directional(normals[i][0], normals[i][1], normals[i][2],
                    0.6F, 0.6F, 0.5F, 1F, 0.8F, 0.8F), 1E-7F);
        }
    }

    @Test
    void insetVerticesUseTheCapturedNativeNeighborhood() {
        // Bedrock 1.26.60.5 live capture: north inset quad at z=0.25 with stone at -X and -Y, glowstone at +X-Y.
        final float[][] positions = {{0.75F, 0.75F, 0.25F}, {0.75F, 0.25F, 0.25F}, {0.25F, 0.25F, 0.25F}, {0.25F, 0.75F, 0.25F}};
        final float[] normal = {0F, 0F, -1F};
        assertTrue(CustomBlockFaceLighting.perVertex(new CustomBlockLighting(1F, true), positions));
        assertFalse(CustomBlockFaceLighting.perVertex(new CustomBlockLighting(0F, true), positions));
        final var uniform = CustomBlockFaceLighting.sampleVertices(positions, normal,
                (x, y, z) -> new CustomBlockFaceLighting.Sample(15 << 20, 1F, false));
        for (final var vertex : uniform) {
            assertEquals(1F, vertex.ambient());
            assertEquals(15 << 20, vertex.light());
        }
        // Block light of the captured cells, indexed [x + 1][y + 1][z + 1].
        final int[][][] block = {
            {{12, 11, 12}, {11, 0, 11}, {10, 11, 10}},
            {{13, 0, 13}, {12, 13, 12}, {11, 12, 11}},
            {{14, 15, 14}, {13, 14, 13}, {12, 13, 12}}
        };
        final var occluded = CustomBlockFaceLighting.sampleVertices(positions, normal, (x, y, z) -> {
            final boolean opaque = x == -1 && y == 0 && z == 0 || x == 0 && y == -1 && z == 0 || x == 1 && y == -1 && z == 0;
            final int sky = opaque ? 0 : x == -1 && y == -1 && z == 0 ? 14 : 15;
            return new CustomBlockFaceLighting.Sample(block[x + 1][y + 1][z + 1] << 4 | sky << 20, opaque ? 0.2F : 1F, opaque);
        });
        final float[] expected = {0.8888822793960571F, 0.7967658638954163F, 0.7549734115600586F, 0.8560160994529724F};
        for (int i = 0; i < 4; i++) {
            assertEquals(expected[i], occluded[i].ambient(), 0F);
            assertEquals(14 << 4 | 15 << 20, occluded[i].light());
        }
    }

    @Test
    void cornerLightKeepsIndependentChannelMaximaAndDarkSamples() {
        assertEquals(0x00F000F0, CustomBlockLighting.maximumLight(0x000000F0, 0x00F00000, 0x00300040, 0));
        assertEquals(0x00900070, CustomBlockLighting.maximumLight(0, 0x00900000, 0, 0x00000070));
        assertEquals(0, CustomBlockLighting.maximumLight(0, 0, 0, 0));
        // Smooth channels can retain fractional levels after interpolation.
        assertEquals(0x00BD00E7, CustomBlockLighting.maximumLight(0x002400E7, 0x00BD0008, 0, 0x008400C9));
    }

    @Test
    void emissionPreservesSkylight() {
        assertEquals(0x003000F0, CustomBlockFaceLighting.withBlockEmission(0x00300020, 15));
        assertEquals(0x00F00080, CustomBlockFaceLighting.withBlockEmission(0x00F00080, 7));
    }

    @Test
    void fallbackFacesTakeOneLightFromTheFaceCellAndTheNextCellAlongTheNormal() {
        // Native callback 0x146acea60 fallback: max per channel of floor(centroid + 0.01 * normal) and the cell
        // one normal further. Every other cell is bright to show that the face ignores its corners' neighbors.
        // Column x = z = 0 from y = -2 to 2: block 7 sky 2, block 1 sky 5, block 6 sky 1, block 3 sky 12, block 9 sky 4.
        final int[] column = {0x00200070, 0x00500010, 0x00100060, 0x00C00030, 0x00400090};
        final CustomBlockFaceLighting.Neighborhood neighborhood = (x, y, z) -> new CustomBlockFaceLighting.Sample(
                x == 0 && z == 0 && y >= -2 && y <= 2 ? column[y + 2] : 0x00F000F0, 1F, false);
        final float[] up = {0F, 1F, 0F};
        // An outer top face larger than the per-vertex diagonal limit samples the two cells above the block.
        final float[][] large = {{-0.5F, 1F, -0.5F}, {1.5F, 1F, -0.5F}, {1.5F, 1F, 1.5F}, {-0.5F, 1F, 1.5F}};
        assertFalse(CustomBlockFaceLighting.perVertex(new CustomBlockLighting(1F, true), large));
        assertEquals(0x00C00090, CustomBlockFaceLighting.faceLight(large, up, neighborhood));
        // An inset face without an AO exponent samples its own cell and the one above it.
        final float[][] inset = {{0F, 0.5F, 0F}, {1F, 0.5F, 0F}, {1F, 0.5F, 1F}, {0F, 0.5F, 1F}};
        assertFalse(CustomBlockFaceLighting.perVertex(new CustomBlockLighting(0F, true), inset));
        assertEquals(0x00C00060, CustomBlockFaceLighting.faceLight(inset, up, neighborhood));
        // A bottom face biases below the block and steps further down.
        final float[][] bottom = {{0F, 0F, 0F}, {0F, 0F, 1F}, {1F, 0F, 1F}, {1F, 0F, 0F}};
        assertEquals(0x00500070, CustomBlockFaceLighting.faceLight(bottom, new float[]{0F, -1F, 0F}, neighborhood));
    }

    @Test
    void nativeCornerNeighborhoodsMatchMaximumLight() throws Exception {
        final String fixture = System.getProperty("stackanvil.test.nativeCornerLight");
        Assumptions.assumeTrue(fixture != null);
        final var cases = JsonParser.parseString(Files.readString(Path.of(fixture))).getAsJsonObject().getAsJsonArray("cases");
        assertFalse(cases.isEmpty());
        for (var value : cases) {
            for (var corner : value.getAsJsonObject().getAsJsonArray("corners")) {
                final var sample = corner.getAsJsonObject();
                final var inputs = sample.getAsJsonArray("inputs");
                assertEquals(javaLight(sample.get("light").getAsInt()), CustomBlockLighting.maximumLight(
                        javaLight(inputs.get(0).getAsInt()), javaLight(inputs.get(1).getAsInt()),
                        javaLight(inputs.get(2).getAsInt()), javaLight(inputs.get(3).getAsInt())));
            }
        }
    }

    private static int javaLight(final int nativeLight) {
        return (((nativeLight >>> 8) & 0xFF) << 4) | ((nativeLight & 0xFF) << 20);
    }

    @Test
    void nativeWorldReadsPreservePhysicalLightChannels() throws Exception {
        final String fixture = System.getProperty("stackanvil.test.nativeWorldLight");
        Assumptions.assumeTrue(fixture != null);
        final var cases = JsonParser.parseString(Files.readString(Path.of(fixture))).getAsJsonObject().getAsJsonArray("cases");
        assertFalse(cases.isEmpty());
        for (final var value : cases) {
            final var sample = value.getAsJsonObject();
            assertEquals(sample.get("javaLight").getAsInt(), javaLight(sample.get("nativeLight").getAsInt()));
        }
    }

    @Test
    void nativeCornerSamplesMatchMaterialCalculation() throws Exception {
        final String fixture = System.getProperty("stackanvil.test.nativeAo");
        Assumptions.assumeTrue(fixture != null);
        final var cases = JsonParser.parseString(Files.readString(Path.of(fixture))).getAsJsonObject().getAsJsonArray("cases");
        for (var value : cases) {
            final var sample = value.getAsJsonObject();
            final var lighting = new CustomBlockLighting(sample.get("exponent").getAsFloat(), true);
            final float actual = lighting.shade(sample.get("ao").getAsFloat(), sample.get("dimming").getAsFloat());
            final var colors = sample.getAsJsonArray("colors");
            for (int corner = 0; corner < 4; corner++) {
                for (int channel = 0; channel < 3; channel++) {
                    assertEquals(colors.get(corner * 4 + channel).getAsFloat(), actual, 2E-7F);
                }
                assertEquals(1F, colors.get(corner * 4 + 3).getAsFloat());
            }
            assertEquals(lighting, CustomBlockLighting.fromJson(lighting.json()));
        }
    }

}
