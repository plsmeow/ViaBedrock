package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.VillagerData;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.nbt.tag.ByteArrayTag;
import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.viaversion.api.minecraft.data.StructuredData;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.minecraft.item.data.Fireworks;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.generated.java.EntityDataFields;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.model.FireworkData;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class EntityMetadataRewriterTest {

    @Test
    void sparseVillagerUpdatesComposeOneMetadataValue() throws Exception {
        final var mappings = BedrockProtocol.MAPPINGS;
        final var fields = mappings.getClass().getDeclaredField("javaEntityDataFields");
        fields.setAccessible(true);
        final Object previousFields = fields.get(mappings);
        final List<String> metadata = List.of(EntityDataFields.VILLAGER_DATA);
        try {
            fields.set(mappings, Map.of(EntityTypes26_3.VILLAGER, metadata, EntityTypes26_3.ZOMBIE_VILLAGER, metadata));
            for (final var type : List.of(EntityTypes26_3.VILLAGER, EntityTypes26_3.ZOMBIE_VILLAGER)) {
                final var villager = new Entity(null, 1, 1, type == EntityTypes26_3.VILLAGER ? "minecraft:villager_v2" : "minecraft:zombie_villager_v2", 1, null, type);
                final List<EntityData> translated = new ArrayList<>();
                for (final var id : List.of(ActorDataIds.MARK_VARIANT, ActorDataIds.VARIANT, ActorDataIds.TRADE_TIER)) {
                    final int value = id == ActorDataIds.TRADE_TIER ? 9 : 1;
                    final var incoming = new EntityData(id.getValue(), EntityDataTypesBedrock.INT, value);
                    villager.entityData().put(id, incoming);
                    assertTrue(EntityMetadataRewriter.rewrite(null, villager, id, incoming, translated));
                }
                assertEquals(1, translated.size());
                assertEquals(VersionedTypes.V26_3.entityDataTypes().villagerDataType, translated.getFirst().dataType());
                assertEquals(new VillagerData(0, 5, 5), translated.getFirst().getValue());
            }
        } finally {
            fields.set(mappings, previousFields);
        }
    }

    @BeforeAll
    static void initializeTypes() throws ClassNotFoundException {
        // Bootstrap item component keys before the versioned codecs, matching ViaVersion.
        Class.forName(StructuredDataKey.class.getName());
    }

    @Test
    void preservesLlamaCoatsOnJavaRenderingAndDefaultsInvalidVariants() throws Exception {
        final var field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("javaEntityDataFields");
        field.setAccessible(true);
        final Object previous = field.get(BedrockProtocol.MAPPINGS);
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
        final List<String> fields = List.of(EntityDataFields.STRENGTH, EntityDataFields.VARIANT);
        try {
            field.set(BedrockProtocol.MAPPINGS, Map.of(EntityTypes26_3.LLAMA, fields, EntityTypes26_3.TRADER_LLAMA, fields));
            for (final EntityTypes26_3 type : List.of(EntityTypes26_3.LLAMA, EntityTypes26_3.TRADER_LLAMA)) {
                final Entity llama = new Entity(user, 1, 1, type.identifier(), 1, null, type);
                for (final int variant : new int[]{0, 1, 2, 3, -1, 4}) {
                    final List<EntityData> translated = new ArrayList<>();
                    EntityMetadataRewriter.rewrite(user, llama, ActorDataIds.VARIANT,
                            new EntityData(ActorDataIds.VARIANT.getValue(), EntityDataTypesBedrock.INT, variant), translated);
                    assertEquals(1, translated.size());
                    assertEquals(1, translated.getFirst().id());
                    assertEquals(VersionedTypes.V26_3.entityDataTypes().varIntType, translated.getFirst().dataType());
                    assertEquals(Integer.valueOf(variant >= 0 && variant < 4 ? variant : 0), translated.getFirst().getValue());
                }
            }
        } finally {
            field.set(BedrockProtocol.MAPPINGS, previous);
        }
    }

    @Test
    void crystalBeamCanBeSetClearedAndRetargetedWithoutPointingAtTheOrigin() throws Exception {
        final var field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("javaEntityDataFields");
        field.setAccessible(true);
        final Object previous = field.get(BedrockProtocol.MAPPINGS);
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
        try {
            field.set(BedrockProtocol.MAPPINGS, Map.of(EntityTypes26_3.END_CRYSTAL, List.of(EntityDataFields.BEAM_TARGET)));
            final Entity crystal = new Entity(user, 1, 1, "minecraft:ender_crystal", 1, null, EntityTypes26_3.END_CRYSTAL);
            for (final BlockPosition target : List.of(new BlockPosition(5, 70, -2), new BlockPosition(0, 0, 0), new BlockPosition(0, 64, 0))) {
                final List<EntityData> translated = new ArrayList<>();
                EntityMetadataRewriter.rewrite(user, crystal, ActorDataIds.BLOCK_TARGET,
                        new EntityData(ActorDataIds.BLOCK_TARGET.getValue(), EntityDataTypesBedrock.BLOCK_POSITION, target), translated);
                assertEquals(1, translated.size());
                assertEquals(VersionedTypes.V26_3.entityDataTypes().optionalBlockPositionType, translated.getFirst().dataType());
                assertEquals(target.y() == 0 ? null : target, translated.getFirst().getValue());
            }
        } finally {
            field.set(BedrockProtocol.MAPPINGS, previous);
        }
    }

    @Test
    void convertsRocketUserDataThroughTheSharedItemPathWithoutMutatingMetadata() {
        final CompoundTag explosion = new CompoundTag();
        explosion.putByte("FireworkType", (byte) 3);
        explosion.put("FireworkColor", new ByteArrayTag(new byte[]{1}));
        explosion.put("FireworkFade", new ByteArrayTag(new byte[]{4}));
        explosion.putByte("FireworkTrail", (byte) 1);
        final ListTag<CompoundTag> explosions = new ListTag<>(CompoundTag.class);
        explosions.add(explosion);
        final CompoundTag fireworks = new CompoundTag();
        fireworks.putByte("Flight", (byte) 3);
        fireworks.put("Explosions", explosions);
        final CompoundTag metadata = new CompoundTag();
        metadata.put("Fireworks", fireworks);
        final CompoundTag before = metadata.copy();
        final Item result = EntityMetadataRewriter.fireworkDisplayItem(
                new EntityData(16, EntityDataTypesBedrock.TAG, metadata), stack -> {
                    assertEquals("minecraft:firework_rocket", stack.getString("Name"));
                    assertEquals(1, stack.getByte("Count"));
                    assertEquals(metadata, stack.getCompoundTag("tag"));
                    final Item item = convertedRocket(stack);
                    stack.getCompoundTag("tag").clear();
                    return item;
                });
        final Fireworks component = result.dataContainer().getData(StructuredDataKey.FIREWORKS).value();
        assertEquals(3, component.flightDuration());
        assertEquals(1, component.explosions().length);
        assertEquals(3, component.explosions()[0].shape());
        assertArrayEquals(new int[]{11546150}, component.explosions()[0].colors());
        assertArrayEquals(new int[]{3949738}, component.explosions()[0].fadeColors());
        assertTrue(component.explosions()[0].hasTrail());
        assertEquals(before, metadata);
    }

    @Test
    void emptyRocketMetadataClearsFlightAndExplosions() {
        final Item result = EntityMetadataRewriter.fireworkDisplayItem(
                new EntityData(16, EntityDataTypesBedrock.TAG, new CompoundTag()), EntityMetadataRewriterTest::convertedRocket);
        final Fireworks component = result.dataContainer().getData(StructuredDataKey.FIREWORKS).value();
        assertEquals(0, component.flightDuration());
        assertEquals(0, component.explosions().length);
    }

    @Test
    void numericMinecartDisplayDataDoesNotReachRocketItemConversion() {
        assertNull(EntityMetadataRewriter.fireworkDisplayItem(new EntityData(16, EntityDataTypesBedrock.INT, 42), stack -> {
            fail("The overloaded field must retain its native type");
            return null;
        }));
    }

    private static Item convertedRocket(final CompoundTag stack) {
        final Fireworks fireworks = FireworkData.fireworks(stack.getCompoundTag("tag").getCompoundTag("Fireworks"));
        return new StructuredItem(1, 1, new StructuredDataContainer(new StructuredData<?>[]{
            StructuredData.of(StructuredDataKey.FIREWORKS, fireworks, 1)
        }));
    }

    @Test
    void omitsBedrockItemProjectileAndExperienceOrbLabelsFromJavaCustomNames() {
        for (final EntityTypes26_3 type : new EntityTypes26_3[] {
            EntityTypes26_3.ITEM, EntityTypes26_3.EGG, EntityTypes26_3.ARROW,
            EntityTypes26_3.FIREBALL, EntityTypes26_3.SMALL_FIREBALL,
            EntityTypes26_3.EYE_OF_ENDER, EntityTypes26_3.EXPERIENCE_ORB
        }) {
            final Entity entity = new Entity(null, 1, 1, type.identifier(), 1, null, type);
            assertFalse(EntityMetadataRewriter.shouldTranslateName(entity), type.name());
        }

        for (final EntityTypes26_3 type : new EntityTypes26_3[] {EntityTypes26_3.PLAYER, EntityTypes26_3.SHEEP, EntityTypes26_3.CUSHION}) {
            final Entity entity = new Entity(null, 1, 1, type.identifier(), 1, null, type);
            assertTrue(EntityMetadataRewriter.shouldTranslateName(entity), type.name());
        }
    }

    @Test
    void reversesBedrockCushionVariantsForJavaDyeColors() {
        for (int bedrockVariant = 0; bedrockVariant < 16; bedrockVariant++) {
            assertEquals(15 - bedrockVariant, EntityMetadataRewriter.cushionColor(bedrockVariant));
        }
        assertEquals(-1, EntityMetadataRewriter.cushionColor(-1));
        assertEquals(-1, EntityMetadataRewriter.cushionColor(16));
    }

    @Test
    void mapsBlockingAndItemUseToJavaActiveHandFlags() {
        assertEquals((byte) 0, EntityMetadataRewriter.livingUseFlags(Set.of(), true));
        assertEquals((byte) 1, EntityMetadataRewriter.livingUseFlags(Set.of(ActorFlags.USINGITEM), true));
        assertEquals((byte) 1, EntityMetadataRewriter.livingUseFlags(Set.of(ActorFlags.BLOCKING), false));
        assertEquals((byte) 3, EntityMetadataRewriter.livingUseFlags(Set.of(ActorFlags.BLOCKING), true));
    }

    @Test
    void translatesSnowGolemPumpkinAcrossShearingAndSparseFlagUpdates() throws Exception {
        Class.forName("com.viaversion.viaversion.api.minecraft.data.StructuredDataKey");
        final var field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("javaEntityDataFields");
        field.setAccessible(true);
        final Object previous = field.get(BedrockProtocol.MAPPINGS);
        final List<String> fields = List.of(EntityDataFields.SHARED_FLAGS, EntityDataFields.LIVING_ENTITY_FLAGS,
                EntityDataFields.SILENT, EntityDataFields.NO_GRAVITY, EntityDataFields.MOB_FLAGS, EntityDataFields.PUMPKIN);
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> {
                    if (method.getName().equals("get")) {
                        return null;
                    }
                    throw new AssertionError("Unexpected connection operation: " + method.getName());
                });
        try {
            field.set(BedrockProtocol.MAPPINGS, Map.of(EntityTypes26_3.SNOW_GOLEM, fields));
            final Entity golem = new Entity(user, 1, 1, "minecraft:snow_golem", 1, null, EntityTypes26_3.SNOW_GOLEM);
            for (final boolean sheared : new boolean[]{false, true, false}) {
                final List<EntityData> translated = new ArrayList<>();
                final long flags = sheared ? 1L << ActorFlags.SHEARED.getValue() : 0;
                golem.entityData().put(ActorDataIds.RESERVED_0,
                        new EntityData(0, EntityDataTypesBedrock.LONG, flags));
                EntityMetadataRewriter.rewrite(user, golem, ActorDataIds.RESERVED_0,
                        golem.entityData().get(ActorDataIds.RESERVED_0), translated);
                final EntityData pumpkin = translated.stream()
                        .filter(data -> data.id() == fields.indexOf(EntityDataFields.PUMPKIN)).findFirst().orElseThrow();
                assertEquals(VersionedTypes.V26_3.entityDataTypes().byteType, pumpkin.dataType());
                assertEquals((byte) (sheared ? 0 : 0x10), (byte) pumpkin.value());
                translated.clear();
                EntityMetadataRewriter.rewrite(user, golem, ActorDataIds.RESERVED_092,
                        new EntityData(92, EntityDataTypesBedrock.LONG, 0L), translated);
                assertEquals(pumpkin, translated.stream()
                        .filter(data -> data.id() == pumpkin.id()).findFirst().orElseThrow());
            }
        } finally {
            field.set(BedrockProtocol.MAPPINGS, previous);
        }
    }

    @Test
    void drawsNativeFoxSittingStalkingInterestedAndSleepingPosesOnJava() {
        assertEquals((byte) 0x00, EntityMetadataRewriter.foxFlags(Set.of()));
        assertEquals((byte) 0x0D, EntityMetadataRewriter.foxFlags(Set.of(ActorFlags.SITTING, ActorFlags.STALKING, ActorFlags.INTERESTED)));
        assertEquals((byte) 0x20, EntityMetadataRewriter.foxFlags(Set.of(ActorFlags.SLEEPING, ActorFlags.BABY)));
    }

    @Test
    void selectsTheJavaSpellWhoseParticleColorMatchesTheNativeEvokerSpell() {
        assertEquals((byte) 1, EntityMetadataRewriter.javaSpell(0xFFB3B3CC));
        assertEquals((byte) 2, EntityMetadataRewriter.javaSpell(0xFF664D59));
        assertEquals((byte) 3, EntityMetadataRewriter.javaSpell(0xFFB38033));
    }

    @Test
    void drawsNativePandaSneezeRollSitAndLyingPosesOnJava() {
        assertEquals((byte) 0x1E, EntityMetadataRewriter.pandaFlags(Set.of(ActorFlags.SNEEZING, ActorFlags.ROLLING, ActorFlags.SITTING, ActorFlags.LAYING_DOWN)));
        assertEquals((byte) 0x00, EntityMetadataRewriter.pandaFlags(Set.of(ActorFlags.EATING)));
    }

    @Test
    void keepsBeeAngerWhenNectarChanges() {
        assertEquals((byte) 0x0A, EntityMetadataRewriter.beeFlags(Set.of(ActorFlags.ANGRY), true));
        assertEquals((byte) 0x02, EntityMetadataRewriter.beeFlags(Set.of(ActorFlags.ANGRY), false));
        assertEquals((byte) 0x08, EntityMetadataRewriter.beeFlags(Set.of(), true));
    }

    @Test
    void keepsSheepColorAndShearedStateAcrossPartialUpdates() {
        final Entity sheep = new Entity(null, 1, 1, EntityTypes26_3.SHEEP.identifier(), 1, null, EntityTypes26_3.SHEEP);
        sheep.entityData().put(ActorDataIds.COLOR_INDEX, new EntityData(ActorDataIds.COLOR_INDEX.getValue(), EntityDataTypesBedrock.INT, 14));
        assertEquals((byte) 14, EntityMetadataRewriter.sheepWool(sheep));

        sheep.entityData().put(ActorDataIds.RESERVED_0, new EntityData(ActorDataIds.RESERVED_0.getValue(), EntityDataTypesBedrock.LONG, 1L << ActorFlags.SHEARED.getValue()));
        assertEquals((byte) 30, EntityMetadataRewriter.sheepWool(sheep));

        sheep.entityData().put(ActorDataIds.COLOR_INDEX, new EntityData(ActorDataIds.COLOR_INDEX.getValue(), EntityDataTypesBedrock.INT, 3));
        assertEquals((byte) 19, EntityMetadataRewriter.sheepWool(sheep));
    }

    @Test
    void usesSalmonModelSizeWithoutScalingItTwice() {
        final Entity salmon = new Entity(null, 1, 1, EntityTypes26_3.SALMON.identifier(), 1, null, EntityTypes26_3.SALMON);

        assertEquals(0, EntityMetadataRewriter.salmonType(0.5f));
        assertEquals(1, EntityMetadataRewriter.salmonType(1f));
        assertEquals(2, EntityMetadataRewriter.salmonType(1.5f));
        assertEquals(1f, EntityMetadataRewriter.javaScale(salmon, 0.5f));
        assertEquals(1f, EntityMetadataRewriter.javaScale(salmon, 1.5f));
        assertEquals(0.8f, EntityMetadataRewriter.javaScale(salmon, 0.8f));
    }

    @Test
    void compensatesForGoatBabyModelScaleWhenAgeChanges() {
        final Entity goat = new Entity(null, 1, 1, EntityTypes26_3.GOAT.identifier(), 1, null, EntityTypes26_3.GOAT);
        goat.entityData().put(ActorDataIds.RESERVED_0, new EntityData(ActorDataIds.RESERVED_0.getValue(), EntityDataTypesBedrock.LONG, 1L << ActorFlags.BABY.getValue()));
        assertEquals(1f, EntityMetadataRewriter.javaScale(goat, 0.5f));

        goat.entityData().put(ActorDataIds.RESERVED_0, new EntityData(ActorDataIds.RESERVED_0.getValue(), EntityDataTypesBedrock.LONG, 0L));
        assertEquals(0.5f, EntityMetadataRewriter.javaScale(goat, 0.5f));
    }

    @Test
    void usesJavaBabyModelsWithoutApplyingBedrockRenderScaleTwice() {
        for (final EntityTypes26_3 type : new EntityTypes26_3[] {
            EntityTypes26_3.CHICKEN, EntityTypes26_3.COW, EntityTypes26_3.SHEEP,
            EntityTypes26_3.WOLF, EntityTypes26_3.AXOLOTL
        }) {
            final Entity baby = new Entity(null, 1, 1, type.identifier(), 1, null, type);
            baby.entityData().put(ActorDataIds.RESERVED_0, new EntityData(
                    ActorDataIds.RESERVED_0.getValue(), EntityDataTypesBedrock.LONG,
                    1L << ActorFlags.BABY.getValue()));
            assertEquals(1f, EntityMetadataRewriter.javaScale(baby, 0.5f), type.name());

            baby.entityData().put(ActorDataIds.RESERVED_0, new EntityData(
                    ActorDataIds.RESERVED_0.getValue(), EntityDataTypesBedrock.LONG, 0L));
            assertEquals(0.5f, EntityMetadataRewriter.javaScale(baby, 0.5f), type.name());
        }
    }

    @Test
    void combinesTropicalFishPatternAndColorsAcrossPartialUpdates() {
        final Entity fish = new Entity(null, 1, 1, EntityTypes26_3.TROPICAL_FISH.identifier(), 1, null, EntityTypes26_3.TROPICAL_FISH);
        fish.entityData().put(ActorDataIds.VARIANT, new EntityData(ActorDataIds.VARIANT.getValue(), EntityDataTypesBedrock.INT, 1));
        fish.entityData().put(ActorDataIds.MARK_VARIANT, new EntityData(ActorDataIds.MARK_VARIANT.getValue(), EntityDataTypesBedrock.INT, 4));
        fish.entityData().put(ActorDataIds.COLOR_INDEX, new EntityData(ActorDataIds.COLOR_INDEX.getValue(), EntityDataTypesBedrock.INT, 3));
        fish.entityData().put(ActorDataIds.COLOR_2_INDEX, new EntityData(ActorDataIds.COLOR_2_INDEX.getValue(), EntityDataTypesBedrock.INT, 14));

        assertEquals(0x0E030401, EntityMetadataRewriter.tropicalFishVariant(fish));

        fish.entityData().put(ActorDataIds.MARK_VARIANT, new EntityData(ActorDataIds.MARK_VARIANT.getValue(), EntityDataTypesBedrock.INT, 2));
        assertEquals(0x0E030201, EntityMetadataRewriter.tropicalFishVariant(fish));
    }

    @Test
    void translatesBoatPaddleTimesToTurningFlags() {
        final Entity boat = new Entity(null, 1, 1, EntityTypes26_3.OAK_BOAT.identifier(), 1, null, EntityTypes26_3.OAK_BOAT);
        assertFalse(EntityMetadataRewriter.boatPaddleTurning(boat, ActorDataIds.ROW_TIME_LEFT));

        boat.entityData().put(ActorDataIds.ROW_TIME_LEFT,
                new EntityData(ActorDataIds.ROW_TIME_LEFT.getValue(), EntityDataTypesBedrock.FLOAT, 0.4f));
        assertTrue(EntityMetadataRewriter.boatPaddleTurning(boat, ActorDataIds.ROW_TIME_LEFT));
        assertFalse(EntityMetadataRewriter.boatPaddleTurning(boat, ActorDataIds.ROW_TIME_RIGHT));
    }

    @Test
    void onlyDisplaysMinecartBlockWhenBedrockEnablesIt() {
        final Entity minecart = new Entity(null, 1, 1, EntityTypes26_3.MINECART.identifier(), 1, null, EntityTypes26_3.MINECART);
        minecart.entityData().put(ActorDataIds.DISPLAY_TILE_RUNTIME_ID,
                new EntityData(ActorDataIds.DISPLAY_TILE_RUNTIME_ID.getValue(), EntityDataTypesBedrock.INT, 42));
        assertEquals(0, EntityMetadataRewriter.minecartDisplayBlockState(minecart, id -> id + 100));

        minecart.entityData().put(ActorDataIds.CUSTOM_DISPLAY,
                new EntityData(ActorDataIds.CUSTOM_DISPLAY.getValue(), EntityDataTypesBedrock.BYTE, (byte) 1));
        assertEquals(142, EntityMetadataRewriter.minecartDisplayBlockState(minecart, id -> id + 100));
        assertEquals(0, EntityMetadataRewriter.minecartDisplayBlockState(minecart, id -> -1));
    }

    @Test
    void hitVehiclesWobbleWithNativeHurtDirectionAndLostIntegrity() throws Exception {
        final var field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("javaEntityDataFields");
        field.setAccessible(true);
        final Object previous = field.get(BedrockProtocol.MAPPINGS);
        final List<String> fields = List.of(EntityDataFields.HURT, EntityDataFields.HURTDIR, EntityDataFields.DAMAGE);
        try {
            field.set(BedrockProtocol.MAPPINGS, Map.of(EntityTypes26_3.MINECART, fields, EntityTypes26_3.OAK_BOAT, fields,
                    EntityTypes26_3.ARMOR_STAND, fields));
            final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                    new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
            for (final var type : List.of(EntityTypes26_3.MINECART, EntityTypes26_3.OAK_BOAT)) {
                final Entity vehicle = new Entity(user, 1, 1, type.identifier(), 1, null, type);
                final List<EntityData> translated = new ArrayList<>();
                EntityMetadataRewriter.rewrite(user, vehicle, ActorDataIds.HURT,
                        new EntityData(ActorDataIds.HURT.getValue(), EntityDataTypesBedrock.INT, 10), translated);
                EntityMetadataRewriter.rewrite(user, vehicle, ActorDataIds.HURT_DIR,
                        new EntityData(ActorDataIds.HURT_DIR.getValue(), EntityDataTypesBedrock.INT, -1), translated);
                EntityMetadataRewriter.rewrite(user, vehicle, ActorDataIds.STRUCTURAL_INTEGRITY,
                        new EntityData(ActorDataIds.STRUCTURAL_INTEGRITY.getValue(), EntityDataTypesBedrock.INT, 30), translated);
                EntityMetadataRewriter.rewrite(user, vehicle, ActorDataIds.STRUCTURAL_INTEGRITY,
                        new EntityData(ActorDataIds.STRUCTURAL_INTEGRITY.getValue(), EntityDataTypesBedrock.INT, 45), translated);

                assertEquals(List.of(0, 1, 2, 2), translated.stream().map(EntityData::id).toList());
                assertEquals(VersionedTypes.V26_3.entityDataTypes().varIntType, translated.get(0).dataType());
                assertEquals(10, (int) translated.get(0).value());
                assertEquals(-1, (int) translated.get(1).value());
                assertEquals(VersionedTypes.V26_3.entityDataTypes().floatType, translated.get(2).dataType());
                assertEquals(10F, (float) translated.get(2).value());
                assertEquals(0F, (float) translated.get(3).value());
            }

            final Entity armorStand = new Entity(user, 1, 1, "minecraft:armor_stand", 1, null, EntityTypes26_3.ARMOR_STAND);
            final List<EntityData> translated = new ArrayList<>();
            EntityMetadataRewriter.rewrite(user, armorStand, ActorDataIds.HURT,
                    new EntityData(ActorDataIds.HURT.getValue(), EntityDataTypesBedrock.INT, 10), translated);
            assertTrue(translated.isEmpty());
        } finally {
            field.set(BedrockProtocol.MAPPINGS, previous);
        }
    }

    @Test
    void reversesNativeShulkerDyesAndKeepsTheUndyedVariant() throws Exception {
        Class.forName("com.viaversion.viaversion.api.minecraft.data.StructuredDataKey");
        final var field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("javaEntityDataFields");
        field.setAccessible(true);
        final Object previous = field.get(BedrockProtocol.MAPPINGS);
        try {
            field.set(BedrockProtocol.MAPPINGS, Map.of(EntityTypes26_3.SHULKER, List.of(EntityDataFields.COLOR)));
            final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                    new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
            final Entity shulker = new Entity(user, 1, 1, "minecraft:shulker", 1, null, EntityTypes26_3.SHULKER);
            for (int nativeColor = 0; nativeColor <= 16; nativeColor++) {
                final List<EntityData> translated = new ArrayList<>();
                EntityMetadataRewriter.rewrite(user, shulker, ActorDataIds.VARIANT,
                        new EntityData(ActorDataIds.VARIANT.getValue(), EntityDataTypesBedrock.INT, nativeColor), translated);
                assertEquals(1, translated.size());
                assertEquals((byte) (nativeColor == 16 ? 16 : 15 - nativeColor), (byte) translated.getFirst().value());
                assertEquals(VersionedTypes.V26_3.entityDataTypes().byteType, translated.getFirst().dataType());
            }
        } finally {
            field.set(BedrockProtocol.MAPPINGS, previous);
        }
    }

    @Test
    void arcticFoxesUseTheJavaSnowType() throws Exception {
        Class.forName("com.viaversion.viaversion.api.minecraft.data.StructuredDataKey");
        final var field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField("javaEntityDataFields");
        field.setAccessible(true);
        final Object previous = field.get(BedrockProtocol.MAPPINGS);
        try {
            field.set(BedrockProtocol.MAPPINGS, Map.of(EntityTypes26_3.FOX, List.of(EntityDataFields.TYPE)));
            final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                    new Class<?>[]{UserConnection.class}, (proxy, method, args) -> null);
            final Entity fox = new Entity(user, 1, 1, "minecraft:fox", 1, null, EntityTypes26_3.FOX);
            for (final int[] variant : new int[][]{{0, 0}, {1, 1}}) {
                final List<EntityData> translated = new ArrayList<>();
                EntityMetadataRewriter.rewrite(user, fox, ActorDataIds.VARIANT,
                        new EntityData(ActorDataIds.VARIANT.getValue(), EntityDataTypesBedrock.INT, variant[0]), translated);
                assertEquals(1, translated.size());
                assertEquals(variant[1], (int) translated.getFirst().value());
                assertEquals(VersionedTypes.V26_3.entityDataTypes().varIntType, translated.getFirst().dataType());
            }
        } finally {
            field.set(BedrockProtocol.MAPPINGS, previous);
        }
    }

}
