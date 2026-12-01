/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2025 RK_01/RaphiMC and contributors
 * Portions Copyright (C) 2026 Peaks2000 - https://github.com/Peaks2000/ViaBedrock
 *
 * The creeper SWELL_DIR and IS_IGNITED translation is adapted from Peaks2000's ViaBedrock fork:
 * https://github.com/Peaks2000/ViaBedrock/commit/1e8a269e2b8ec238fdc545603e70050e10f1bc72
 * Modified by StackAnvil in 2026: inlined the swell direction and documented the native swell rules.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.EulerAngle;
import com.viaversion.viaversion.api.minecraft.VillagerData;
import com.viaversion.viaversion.api.minecraft.Particle;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityDataType;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.CustomEntity;
import net.raphimc.viabedrock.api.model.entity.ArmadilloEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.entity.LivingEntity;
import net.raphimc.viabedrock.api.model.entity.PlayerEntity;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.api.model.entity.properties.EntityProperty;
import net.raphimc.viabedrock.api.model.entity.properties.EntityPropertyList;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.EquipmentSlot;
import net.raphimc.viabedrock.protocol.storage.EntityPropertyTracker;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ParticleType;
import net.raphimc.viabedrock.protocol.data.generated.java.EntityDataFields;
import net.raphimc.viabedrock.protocol.data.generated.java.RegistryKeys;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.InteractionHand;
import net.raphimc.viabedrock.protocol.model.EntityAttribute;
import net.raphimc.viabedrock.protocol.model.EntityProperties;
import net.raphimc.viabedrock.protocol.storage.EntityReferenceTracker;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;

import net.raphimc.viabedrock.protocol.model.BedrockItem;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;
import java.util.logging.Level;

public final class EntityMetadataRewriter {

    private static final int VEHICLE_FULL_STRUCTURAL_INTEGRITY = 40;
    private static final List<String> BEDROCK_CAT_VARIANTS = List.of(
            "minecraft:white", "minecraft:black", "minecraft:red", "minecraft:siamese", "minecraft:british_shorthair",
            "minecraft:calico", "minecraft:persian", "minecraft:ragdoll", "minecraft:tabby", "minecraft:all_black", "minecraft:jellie"
    );

    public static boolean rewrite(final UserConnection user, final Entity entity, final ActorDataIds id, final EntityData entityData, final List<EntityData> javaEntityData) {
        if ((id == ActorDataIds.VARIANT || id == ActorDataIds.MARK_VARIANT || id == ActorDataIds.TRADE_TIER)
                && (entity.type().equals("minecraft:villager_v2") || entity.type().equals("minecraft:zombie_villager_v2"))) {
            rewriteVillagerData(entity, javaEntityData);
            return true;
        }

        final EntityTracker entityTracker = user.get(EntityTracker.class);

        switch (id) {
            case NAME -> {
                if (entity instanceof PlayerEntity player) {
                    javaEntityData.add(player.javaNameData());
                    updateNameVisibility(entity, javaEntityData);
                    break;
                }
                if (!shouldTranslateName(entity)) {
                    break;
                }
                final String name = entityData.value();
                final Tag javaName = name.isEmpty() ? null : TextUtil.stringToNbt(name, user);
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.CUSTOM_NAME), VersionedTypes.V26_3.entityDataTypes().optionalComponentType, javaName));
                updateNameVisibility(entity, javaEntityData);
            }
            case NAMETAG_ALWAYS_SHOW -> {
                if (!shouldTranslateName(entity)) {
                    break;
                }
                updateNameVisibility(entity, javaEntityData);
            }
            case RESERVED_0, RESERVED_092 -> { // Entity flags mask
                final Set<ActorFlags> bedrockFlags = entity.entityFlags();
                updateSharedFlags(entity, javaEntityData);
                updatePotionItem(user, entity, javaEntityData);

                if (entity.javaType().isOrHasParent(EntityTypes26_3.LIVING_ENTITY)) {
                    javaEntityData.add(livingUseMetadata(entity));
                }

                // Java wardens play their own heartbeat unless silent; the translation plays the server's heartbeat data instead.
                final boolean javaSilent = bedrockFlags.contains(ActorFlags.SILENT) || entity.javaType() == EntityTypes26_3.WARDEN;
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.SILENT), VersionedTypes.V26_3.entityDataTypes().booleanType, javaSilent));
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.NO_GRAVITY), VersionedTypes.V26_3.entityDataTypes().booleanType, !bedrockFlags.contains(ActorFlags.HAS_GRAVITY)));

                if (entity.javaType().is(EntityTypes26_3.END_CRYSTAL)) {
                    final boolean showBottom = bedrockFlags.contains(ActorFlags.SHOW_BOTTOM);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.SHOW_BOTTOM), VersionedTypes.V26_3.entityDataTypes().booleanType, showBottom));
                }

                if (entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_ARROW)) {
                    byte arrowBitMask = 0;
                    if (bedrockFlags.contains(ActorFlags.CRITICAL)) {
                        arrowBitMask |= 0x01;
                    }
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FLAGS), VersionedTypes.V26_3.entityDataTypes().byteType, arrowBitMask));
                }

                if (entity.javaType().isOrHasParent(EntityTypes26_3.MOB)) {
                    updateMobFlags(entity, javaEntityData);
                }

                if (entity.javaType().is(EntityTypes26_3.GHAST)) {
                    final boolean attacking = bedrockFlags.contains(ActorFlags.CHARGED);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.IS_CHARGING), VersionedTypes.V26_3.entityDataTypes().booleanType, attacking));
                }

                if (entity.javaType().is(EntityTypes26_3.SNOW_GOLEM)) {
                    final byte hasPumpkin = (byte) (bedrockFlags.contains(ActorFlags.SHEARED) ? 0 : 0x10);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.PUMPKIN), VersionedTypes.V26_3.entityDataTypes().byteType, hasPumpkin));
                }

                if (entity.javaType().is(EntityTypes26_3.ALLAY)) {
                    final boolean dancing = bedrockFlags.contains(ActorFlags.DANCING);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.DANCING), VersionedTypes.V26_3.entityDataTypes().booleanType, dancing));
                }

                if (entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_AGEABLE)) {
                    final boolean isBaby = bedrockFlags.contains(ActorFlags.BABY);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.BABY), VersionedTypes.V26_3.entityDataTypes().booleanType, isBaby));

                    if (hasBedrockBabyRenderCompensation(entity)) {
                        final EntityData scaleData = entity.entityData().get(ActorDataIds.RESERVED_038);
                        if (scaleData != null) {
                            updateScale(entity, readNumber(scaleData).floatValue(), javaEntityData);
                        }
                    }
                }

                if (entity.javaType().is(EntityTypes26_3.AXOLOTL)) {
                    final boolean playingDead = bedrockFlags.contains(ActorFlags.PLAYING_DEAD);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.PLAYING_DEAD), VersionedTypes.V26_3.entityDataTypes().booleanType, playingDead));
                }

                if (entity.javaType().is(EntityTypes26_3.BEE)) {
                    final byte beeBitMask = beeFlags(bedrockFlags, entity.hasNectar());
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FLAGS), VersionedTypes.V26_3.entityDataTypes().byteType, beeBitMask));
                }

                if (entity.javaType().is(EntityTypes26_3.FOX)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FLAGS), VersionedTypes.V26_3.entityDataTypes().byteType, foxFlags(bedrockFlags)));
                }

                if (entity.javaType().is(EntityTypes26_3.PANDA)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FLAGS), VersionedTypes.V26_3.entityDataTypes().byteType, pandaFlags(bedrockFlags)));
                }

                if (entity.javaType().is(EntityTypes26_3.OCELOT)) {
                    final boolean isTrusting = bedrockFlags.contains(ActorFlags.TRUSTING);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.TRUSTING), VersionedTypes.V26_3.entityDataTypes().booleanType, isTrusting));
                }

                if (entity.javaType().is(EntityTypes26_3.SHEEP)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.WOOL), VersionedTypes.V26_3.entityDataTypes().byteType, sheepWool(entity)));
                }

                if (entity.javaType().is(EntityTypes26_3.SNIFFER)) {
                    int sniffingState = 0;
                    if (bedrockFlags.contains(ActorFlags.IDLING)) {
                        sniffingState = 0;
                    } else if (bedrockFlags.contains(ActorFlags.FEELING_HAPPY)) {
                        sniffingState = 1;
                    } else if (bedrockFlags.contains(ActorFlags.SCENTING)) {
                        sniffingState = 2;
                    } else if (bedrockFlags.contains(ActorFlags.SNIFFING)) {
                        sniffingState = 3;
                    } else if (bedrockFlags.contains(ActorFlags.SEARCHING)) {
                        sniffingState = 4;
                    } else if (bedrockFlags.contains(ActorFlags.DIGGING)) {
                        sniffingState = 5;
                    } else if (bedrockFlags.contains(ActorFlags.RISING)) {
                        sniffingState = 6;
                    } else {
                        sniffingState = 0;
                    }

                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.STATE), VersionedTypes.V26_3.entityDataTypes().snifferState, sniffingState));
                }

                if (entity.javaType().is(EntityTypes26_3.STRIDER)) {
                    final boolean shaking = bedrockFlags.contains(ActorFlags.SHAKING);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.SUFFOCATING), VersionedTypes.V26_3.entityDataTypes().booleanType, shaking));
                }

                if (entity.javaType().is(EntityTypes26_3.TURTLE)) { //TODO: Test
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.HAS_EGG), VersionedTypes.V26_3.entityDataTypes().booleanType, bedrockFlags.contains(ActorFlags.IS_PREGNANT)));
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.LAYING_EGG), VersionedTypes.V26_3.entityDataTypes().booleanType, bedrockFlags.contains(ActorFlags.LAYING_EGG)));
                }

                if (entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_CHESTED_HORSE)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.CHEST), VersionedTypes.V26_3.entityDataTypes().booleanType, bedrockFlags.contains(ActorFlags.CHESTED)));
                }

                if (entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_HORSE)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FLAGS), VersionedTypes.V26_3.entityDataTypes().byteType, horseFlags(bedrockFlags)));
                }

                if (isSaddleable(entity.javaType())) {
                    updateSaddle(user, entity, bedrockFlags.contains(ActorFlags.SADDLED));
                }

                if (entity.javaType().isOrHasParent(EntityTypes26_3.TAMABLE_ANIMAL)) {
                    byte tamableBitMask = 0;
                    if (bedrockFlags.contains(ActorFlags.SITTING)) {
                        tamableBitMask |= 0x01;
                    }
                    if (bedrockFlags.contains(ActorFlags.TAMED)) {
                        tamableBitMask |= 0x04;
                    }

                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FLAGS), VersionedTypes.V26_3.entityDataTypes().byteType, tamableBitMask));
                }

                if (entity.javaType().is(EntityTypes26_3.CAT)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.IS_LYING), VersionedTypes.V26_3.entityDataTypes().booleanType, bedrockFlags.contains(ActorFlags.RESTING)));
                }

                if (entity.javaType().is(EntityTypes26_3.BLAZE)) {
                    final byte onFire = (byte) (bedrockFlags.contains(ActorFlags.CHARGED) ? 0x01 : 0);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FLAGS), VersionedTypes.V26_3.entityDataTypes().byteType, onFire));
                }

                if (entity.javaType().is(EntityTypes26_3.BOGGED)) {
                    final boolean isSheared = bedrockFlags.contains(ActorFlags.SHEARED);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.SHEARED), VersionedTypes.V26_3.entityDataTypes().booleanType, isSheared));
                }

                if (entity.javaType().is(EntityTypes26_3.CREEPER)) {
                    final boolean charged = bedrockFlags.contains(ActorFlags.CHARGED);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.IS_POWERED), VersionedTypes.V26_3.entityDataTypes().booleanType, charged));

                    // Native creepers swell while IGNITED is set and shrink once it clears, between 0 and 30 ticks.
                    // Java's SWELL_DIR drives the same client-side swell. IS_IGNITED would latch the direction at +1.
                    final boolean ignited = bedrockFlags.contains(ActorFlags.IGNITED);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.SWELL_DIR), VersionedTypes.V26_3.entityDataTypes().varIntType, ignited ? 1 : -1));
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.IS_IGNITED), VersionedTypes.V26_3.entityDataTypes().booleanType, false));
                }

                if (entity.javaType().is(EntityTypes26_3.SPIDER)) {
                    final boolean climbing = bedrockFlags.contains(ActorFlags.WALLCLIMBING);
                    final byte mask = (byte) (climbing ? 1 : 0);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FLAGS), VersionedTypes.V26_3.entityDataTypes().byteType, mask));
                }

                if (entity.javaType().is(EntityTypes26_3.ZOGLIN)) {
                    final boolean isBaby = bedrockFlags.contains(ActorFlags.BABY);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.BABY), VersionedTypes.V26_3.entityDataTypes().booleanType, isBaby));
                }

                if (entity.javaType().is(EntityTypes26_3.ZOMBIE)) {
                    final boolean isBaby = bedrockFlags.contains(ActorFlags.BABY);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.BABY), VersionedTypes.V26_3.entityDataTypes().booleanType, isBaby));
                }

                if (entity.javaType().is(EntityTypes26_3.PIGLIN)) {
                    final boolean isBaby = bedrockFlags.contains(ActorFlags.BABY);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.BABY), VersionedTypes.V26_3.entityDataTypes().booleanType, isBaby));

                    final boolean isDancing = bedrockFlags.contains(ActorFlags.DANCING);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.IS_DANCING), VersionedTypes.V26_3.entityDataTypes().booleanType, isDancing));
                }

                if (entity.javaType().is(EntityTypes26_3.PILLAGER) || entity.javaType().is(EntityTypes26_3.PIGLIN)) {
                    // The native pillager controller reads is_charging (CHARGING) for the crossbow charge pose.
                    final boolean charging = bedrockFlags.contains(ActorFlags.CHARGING);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.IS_CHARGING_CROSSBOW), VersionedTypes.V26_3.entityDataTypes().booleanType, charging));
                }

                if (entity.javaType().isOrHasParent(EntityTypes26_3.SPELLCASTER_ILLAGER)) {
                    javaEntityData.add(spellCasting(entity));
                }

                if (entity.javaType().is(EntityTypes26_3.POLAR_BEAR)) {
                    // Java animates the polar bear's stand, which query.standing_scale reads, from its STANDING data.
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.STANDING), VersionedTypes.V26_3.entityDataTypes().booleanType, bedrockFlags.contains(ActorFlags.STANDING)));
                }

                if (entity.javaType().is(EntityTypes26_3.WOLF)) {
                    // The native wolf animations read is_interested (INTERESTED) for the begging head tilt.
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.INTERESTED), VersionedTypes.V26_3.entityDataTypes().booleanType, bedrockFlags.contains(ActorFlags.INTERESTED)));
                }

                if (entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_RAIDER)) { //TODO: Test
                    final boolean isCelebrating = bedrockFlags.contains(ActorFlags.CELEBRATING);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.IS_CELEBRATING), VersionedTypes.V26_3.entityDataTypes().booleanType, isCelebrating));
                }

            }
            case VARIANT -> {
                final int variant = readNumber(entityData).intValue();

                switch (entity.javaType()) {
                    case CUSHION -> {
                        final int color = cushionColor(variant);
                        if (color >= 0) {
                            javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.COLOR), VersionedTypes.V26_3.entityDataTypes().dyeColorType, color));
                        } else {
                            ViaBedrock.getPlatform().getLogger().warning("Unknown cushion variant " + variant + " for entity " + entity.type());
                        }
                    }
                    case WOLF -> {
                        final int javaVariant = switch (variant) {
                            case 0 -> 4; // PALE
                            case 1 -> 7; // ASHEN
                            case 2 -> 6; // BLACK
                            case 3 -> 2; // CHESTNUT
                            case 4 -> 1; // RUSTY
                            case 5 -> 8; // SNOWY
                            case 6 -> 0; // SPOTTED
                            case 7 -> 3; // STRIPED
                            case 8 -> 5; // WOODS
                            default -> {
                                ViaBedrock.getPlatform().getLogger().warning("Unknown wolf variant " + variant + ", defaulting to PALE.");
                                yield 4;
                            }
                        };
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.VARIANT), VersionedTypes.V26_3.entityDataTypes().wolfVariantType, javaVariant));
                    }
                    case HORSE -> {
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.TYPE_VARIANT), VersionedTypes.V26_3.entityDataTypes().varIntType, variant));
                    }
                    case LLAMA, TRADER_LLAMA -> {
                        // Both editions use the same four coat indices. Invalid metadata uses the default coat.
                        final int coat = variant >= 0 && variant < 4 ? variant : 0;
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.VARIANT),
                                VersionedTypes.V26_3.entityDataTypes().varIntType, coat));
                    }
                    case FROG -> {
                        final int javaVariant = switch (variant) {
                            case 0 -> 1; // TEMPERATE
                            case 1 -> 2; // COLD
                            case 2 -> 0; // WARM
                            default -> {
                                ViaBedrock.getPlatform().getLogger().warning("Unknown frog variant " + variant + ", defaulting to TEMPERATE.");
                                yield 1;
                            }
                        };
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.VARIANT), VersionedTypes.V26_3.entityDataTypes().frogVariantType, javaVariant));
                    }
                    case TROPICAL_FISH -> {
                        addTropicalFishVariant(entity, javaEntityData);
                    }
                    case PUFFERFISH -> {
                    } // For some reason bedrock sends the puffed state here as well as in the PUFFED_STATE Actor ID so we ignore this one
                    case SHULKER -> {
                        final byte color = (byte) (variant >= 0 && variant < 16 ? 15 - variant : 16);
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.COLOR), VersionedTypes.V26_3.entityDataTypes().byteType, color));
                    }
                    case AXOLOTL -> {
                        final int javaVariant = switch (variant) {
                            case 0 -> 0; // LUCY
                            case 1 -> 3; // CYAN
                            case 2 -> 2; // GOLD
                            case 3 -> 1; // WILD
                            case 4 -> 4; // BLUE
                            default -> {
                                ViaBedrock.getPlatform().getLogger().warning("Unknown axolotl variant " + variant + ", defaulting to LUCY.");
                                yield 2;
                            }
                        };
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.VARIANT), VersionedTypes.V26_3.entityDataTypes().varIntType, javaVariant));
                    }
                    case CAT -> {
                        if (variant >= 0 && variant < BEDROCK_CAT_VARIANTS.size()) {
                            final String identifier = BEDROCK_CAT_VARIANTS.get(variant);
                            final int javaVariant = registryIndex(BedrockProtocol.MAPPINGS.getJavaRegistries().getCompoundTag(RegistryKeys.CAT_VARIANT), identifier);
                            if (javaVariant >= 0) {
                                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.VARIANT), VersionedTypes.V26_3.entityDataTypes().catVariantType, javaVariant));
                            }
                        } else {
                            ViaBedrock.getPlatform().getLogger().warning("Unknown cat variant " + variant + " for entity " + entity.type());
                        }
                    }
                    case MOOSHROOM -> {
                        final int javaVariant = switch (variant) {
                            case 0 -> 0; // RED
                            case 1 -> 1; // BROWN
                            default -> {
                                ViaBedrock.getPlatform().getLogger().warning("Unknown mooshroom variant " + variant + ", defaulting to RED.");
                                yield 0;
                            }
                        };
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.TYPE), VersionedTypes.V26_3.entityDataTypes().varIntType, javaVariant));
                    }
                    case SLIME, MAGMA_CUBE, SULFUR_CUBE -> {
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.SIZE), VersionedTypes.V26_3.entityDataTypes().varIntType, variant));
                    }
                    case RABBIT -> { // TODO: Test when I can
                        final int javaVariant = variant;
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.TYPE), VersionedTypes.V26_3.entityDataTypes().varIntType, javaVariant));
                    }
                    case FOX -> {
                        // controller.render.fox.v2 indexes [red, arctic] by query.variant; Java's fox types are red 0 and snow 1.
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.TYPE), VersionedTypes.V26_3.entityDataTypes().varIntType, variant == 1 ? 1 : 0));
                    }
                    case PARROT -> { // TODO: Test when I can
                        final int javaVariant = variant;
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.VARIANT), VersionedTypes.V26_3.entityDataTypes().varIntType, javaVariant));
                    }
                    case FALLING_BLOCK -> {
                        // The block state travels in the spawn data; Java has no metadata for it.
                    }
                    default -> {
                        // Pack entities read the value as query.variant, which The Hive's studio lights update every tick.
                        if (variant != 0 && !(entity instanceof CustomEntity)) { // For some reason bedrock seems to send variant 0 for many entities that don't have variants
                            ViaBedrock.getPlatform().getLogger().warning("Received non-zero VARIANT " + variant + " for unsupported entity " + entity.type());
                        }
                    }
                }

            }
            case COLOR_INDEX -> {
                final int javaColorIndex = readNumber(entityData).intValue();

                switch (entity.javaType()) {
                    case TROPICAL_FISH -> addTropicalFishVariant(entity, javaEntityData);
                    case WOLF, CAT -> {
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.COLLAR_COLOR), VersionedTypes.V26_3.entityDataTypes().varIntType, javaColorIndex));
                    }
                    case SHEEP -> {
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.WOOL), VersionedTypes.V26_3.entityDataTypes().byteType, sheepWool(entity)));
                    }
                    default -> {
                        if (javaColorIndex != 0) { // For some reason bedrock seems to send color index 0 for many entities that don't have colors
                            ViaBedrock.getPlatform().getLogger().warning("Received non-zero COLOR_INDEX " + javaColorIndex + " for unsupported entity " + entity.type());
                        }
                    }
                }
            }
            case MARK_VARIANT, COLOR_2_INDEX -> {
                if (entity.javaType().is(EntityTypes26_3.TROPICAL_FISH)) {
                    addTropicalFishVariant(entity, javaEntityData);
                }
            }
            case HURT, HURT_DIR -> {
                if (entity.javaType().isOrHasParent(EntityTypes26_3.VEHICLE)) {
                    final String field = id == ActorDataIds.HURT ? EntityDataFields.HURT : EntityDataFields.HURTDIR;
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(field),
                            VersionedTypes.V26_3.entityDataTypes().varIntType, readNumber(entityData).intValue()));
                }
            }
            case STRUCTURAL_INTEGRITY -> {
                if (entity.javaType().isOrHasParent(EntityTypes26_3.VEHICLE)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.DAMAGE),
                            VersionedTypes.V26_3.entityDataTypes().floatType, vehicleDamage(readNumber(entityData).intValue())));
                }
            }
            case ROW_TIME_LEFT, ROW_TIME_RIGHT -> {
                if (entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_BOAT)) {
                    final String field = id == ActorDataIds.ROW_TIME_LEFT ? EntityDataFields.PADDLE_LEFT : EntityDataFields.PADDLE_RIGHT;
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(field),
                            VersionedTypes.V26_3.entityDataTypes().booleanType, boatPaddleTurning(entity, id)));
                }
            }
            case DISPLAY_TILE_RUNTIME_ID, CUSTOM_DISPLAY -> {
                if (entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_MINECART)) {
                    final int blockState = minecartDisplayBlockState(entity, user.get(BlockStateRewriter.class)::javaId);
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.CUSTOM_DISPLAY_BLOCK),
                            VersionedTypes.V26_3.entityDataTypes().optionalBlockStateType, blockState));
                } else if (id == ActorDataIds.DISPLAY_TILE_RUNTIME_ID && entity.javaType().is(EntityTypes26_3.FIREWORK_ROCKET)) {
                    final Item rocket = fireworkDisplayItem(entityData, user.get(ItemRewriter.class)::javaItemStack);
                    if (rocket != null) {
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FIREWORKS_ITEM),
                                VersionedTypes.V26_3.entityDataTypes().itemType, rocket));
                    }
                }
            }
            case DISPLAY_OFFSET -> {
                if (entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_MINECART)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.DISPLAY_OFFSET),
                            VersionedTypes.V26_3.entityDataTypes().varIntType, readNumber(entityData).intValue()));
                }
            }
            case OWNER -> {
                final long ownerId = readNumber(entityData).longValue();
                if (entity.javaType().isOrHasParent(EntityTypes26_3.TAMABLE_ANIMAL)) {
                    javaEntityData.add(entityTracker.references().update(entity, EntityReferenceTracker.Kind.OWNER, ownerId));
                } else if (EntityReferenceTracker.isProjectile(entity.javaType())) {
                    entityTracker.references().updateProjectileOwner(user, entity, ownerId);
                } else if (ownerId != -1L) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received OWNER for non-TAMEABLE_ANIMAL entity " + entity.type());
                }
            }
            case LEASH_HOLDER -> entityTracker.references().updateLeashHolder(user, entity, readNumber(entityData).longValue());
            case FUSE_TIME -> {
                final int fuseTime = readNumber(entityData).intValue();
                if (entity.javaType().is(EntityTypes26_3.TNT)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.FUSE), VersionedTypes.V26_3.entityDataTypes().varIntType, fuseTime));
                } else {
                    //ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received FUSE_TIME for non-TNT entity " + entity.type());
                }
            }
            case AIR_SUPPLY -> { // Air supply is stored as a short in Bedrock, but an int in Java (Bedrock also has a max air supply value we ignore for now)
                final int airSupply = readNumber(entityData).intValue();
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.AIR_SUPPLY), VersionedTypes.V26_3.entityDataTypes().varIntType, airSupply));
            }
            case POSE_INDEX -> {
                if (!entity.javaType().is(EntityTypes26_3.ARMOR_STAND)) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received POSE_INDEX for non-ARMOR_STAND entity " + entity.type());
                    break;
                }

                updateArmorStandFlags(entity, javaEntityData);

                final int poseIndex = readNumber(entityData).intValue();

                final EulerAngle headPose;
                final EulerAngle bodyPose;
                final EulerAngle leftArmPose;
                final EulerAngle rightArmPose;
                final EulerAngle leftLegPose;
                final EulerAngle rightLegPose;

                //Poses from https://github.com/lpsmods/armor-stand-poses/blob/1.21/datapack/datapack/data/poses/function/armor_stand/defaults.mcfunction
                switch (poseIndex) {
                    case 0 -> { // DEFAULT
                        headPose = new EulerAngle(0f, 0f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, 0f);
                        leftArmPose = new EulerAngle(-10f, 0f, -10f);
                        rightArmPose = new EulerAngle(-15f, 0f, 10f);
                        leftLegPose = new EulerAngle(-1f, 0f, -1f);
                        rightLegPose = new EulerAngle(1f, 0f, 1f);
                    }
                    case 1 -> { // NONE
                        headPose = new EulerAngle(0f, 0f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, 0f);
                        leftArmPose = new EulerAngle(0f, 0f, 0f);
                        rightArmPose = new EulerAngle(0f, 0f, 0f);
                        leftLegPose = new EulerAngle(0f, 0f, 0f);
                        rightLegPose = new EulerAngle(0f, 0f, 0f);
                    }
                    case 2 -> { // SOLEMN
                        headPose = new EulerAngle(15f, 0f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, 2f);
                        leftArmPose = new EulerAngle(-30f, 15f, 15f);
                        rightArmPose = new EulerAngle(-60f, -20f, -10f);
                        leftLegPose = new EulerAngle(-1f, 0f, -1f);
                        rightLegPose = new EulerAngle(1f, 0f, 1f);
                    }
                    case 3 -> { // ATHENA
                        headPose = new EulerAngle(-5f, 0f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, 2f);
                        leftArmPose = new EulerAngle(10f, 0f, -5f);
                        rightArmPose = new EulerAngle(-60f, 20f, -10f);
                        leftLegPose = new EulerAngle(-3f, -3f, -3f);
                        rightLegPose = new EulerAngle(3f, 3f, 3f);
                    }
                    case 4 -> { // BRANDISH
                        headPose = new EulerAngle(-15f, 0f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, -2f);
                        leftArmPose = new EulerAngle(20f, 0f, -10f);
                        rightArmPose = new EulerAngle(-110f, 50f, 0f);
                        leftLegPose = new EulerAngle(5f, -3f, -3f);
                        rightLegPose = new EulerAngle(-5f, 3f, 3f);
                    }
                    case 5 -> { // HONOR
                        headPose = new EulerAngle(-15f, 0f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, 0f);
                        leftArmPose = new EulerAngle(-110f, 35f, 0f);
                        rightArmPose = new EulerAngle(-110f, -35f, 0f);
                        leftLegPose = new EulerAngle(5f, -3f, -3f);
                        rightLegPose = new EulerAngle(-5f, 3f, 3f);
                    }
                    case 6 -> { // ENTERTAIN
                        headPose = new EulerAngle(-15f, 0f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, 0f);
                        leftArmPose = new EulerAngle(-110f, -35f, 0f);
                        rightArmPose = new EulerAngle(-110f, 35f, 0f);
                        leftLegPose = new EulerAngle(5f, -3f, -3f);
                        rightLegPose = new EulerAngle(-5f, 3f, 3f);
                    }
                    case 7 -> { // SALUTE
                        headPose = new EulerAngle(0f, 0f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, 0f);
                        leftArmPose = new EulerAngle(10f, 0f, -5f);
                        rightArmPose = new EulerAngle(-70f, -40f, 0f);
                        leftLegPose = new EulerAngle(-1f, 0f, -1f);
                        rightLegPose = new EulerAngle(1f, 0f, 1f);
                    }
                    case 8 -> { // RIPOSTE
                        headPose = new EulerAngle(16f, 20f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, 0f);
                        leftArmPose = new EulerAngle(4f, 8f, 237f);
                        rightArmPose = new EulerAngle(246f, 0f, 89f);
                        leftLegPose = new EulerAngle(-14f, -18f, -16f);
                        rightLegPose = new EulerAngle(8f, 20f, 4f);
                    }
                    case 9 -> { // ZOMBIE
                        headPose = new EulerAngle(-10f, 0f, -5f);
                        bodyPose = new EulerAngle(0f, 0f, 0f);
                        leftArmPose = new EulerAngle(-105f, 0f, 0f);
                        rightArmPose = new EulerAngle(-100f, 0f, 0f);
                        leftLegPose = new EulerAngle(7f, 0f, 0f);
                        rightLegPose = new EulerAngle(-46f, 0f, 0f);
                    }
                    case 10 -> { // CAN_CAN_A
                        headPose = new EulerAngle(-5f, 18f, 0f);
                        bodyPose = new EulerAngle(0f, 22f, 0f);
                        leftArmPose = new EulerAngle(8f, 0f, -114f);
                        rightArmPose = new EulerAngle(0f, 84f, 111f);
                        leftLegPose = new EulerAngle(-111f, 55f, 0f);
                        rightLegPose = new EulerAngle(0f, 23f, -13f);
                    }
                    case 11 -> { // CAN_CAN_B
                        headPose = new EulerAngle(-10f, -20f, 0f);
                        bodyPose = new EulerAngle(0f, -18f, 0f);
                        leftArmPose = new EulerAngle(0f, 0f, -112f);
                        rightArmPose = new EulerAngle(8f, 90f, 111f);
                        leftLegPose = new EulerAngle(0f, 0f, 13f);
                        rightLegPose = new EulerAngle(-119f, -42f, 0f);
                    }
                    case 12 -> { // HERO
                        headPose = new EulerAngle(-4f, 67f, 0f);
                        bodyPose = new EulerAngle(0f, 8f, 0f);
                        leftArmPose = new EulerAngle(16f, 32f, -8f);
                        rightArmPose = new EulerAngle(-99f, 63f, 0f);
                        leftLegPose = new EulerAngle(0f, -75f, -8f);
                        rightLegPose = new EulerAngle(4f, 63f, 8f);
                    }
                    default -> {
                        // Fallback to none
                        headPose = new EulerAngle(0f, 0f, 0f);
                        bodyPose = new EulerAngle(0f, 0f, 0f);
                        leftArmPose = new EulerAngle(0f, 0f, 0f);
                        rightArmPose = new EulerAngle(0f, 0f, 0f);
                        leftLegPose = new EulerAngle(0f, 0f, 0f);
                        rightLegPose = new EulerAngle(0f, 0f, 0f);
                        ViaBedrock.getPlatform().getLogger().warning("Unknown armor stand pose index " + poseIndex + ", defaulting to NONE.");
                    }
                }

                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.HEAD_POSE), VersionedTypes.V26_3.entityDataTypes().rotationsType, headPose));
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.BODY_POSE), VersionedTypes.V26_3.entityDataTypes().rotationsType, bodyPose));
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.LEFT_ARM_POSE), VersionedTypes.V26_3.entityDataTypes().rotationsType, leftArmPose));
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.RIGHT_ARM_POSE), VersionedTypes.V26_3.entityDataTypes().rotationsType, rightArmPose));
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.LEFT_LEG_POSE), VersionedTypes.V26_3.entityDataTypes().rotationsType, leftLegPose));
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.RIGHT_LEG_POSE), VersionedTypes.V26_3.entityDataTypes().rotationsType, rightLegPose));
            }
            case PUFFED_STATE -> {
                final int javaPuffedState = readNumber(entityData).intValue();
                if (entity.javaType().is(EntityTypes26_3.PUFFERFISH)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.PUFF_STATE), VersionedTypes.V26_3.entityDataTypes().varIntType, javaPuffedState));
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received PUFFED_STATE for non-PUFFERFISH entity " + entity.type());
                }
            }
            case FREEZING_EFFECT_STRENGTH -> {
                final float freezingStrength = readNumber(entityData).floatValue();

                // Java freezing strength is from 0-140 whereas Bedrock is from 0.0-1.0
                final int javaStrength = Math.round(freezingStrength * 140f);
                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.TICKS_FROZEN), VersionedTypes.V26_3.entityDataTypes().varIntType, javaStrength));
            }
            case GOAT_HORN_COUNT -> {
                if (entity.javaType().is(EntityTypes26_3.GOAT)) {
                    // In bedrock the goat always loses its right horn first, whereas in java its random
                    final int hornCount = readNumber(entityData).intValue();
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.HAS_LEFT_HORN), VersionedTypes.V26_3.entityDataTypes().booleanType, hornCount != 0));
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.HAS_RIGHT_HORN), VersionedTypes.V26_3.entityDataTypes().booleanType, hornCount == 2));
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received GOAT_HORN_COUNT for non-GOAT entity " + entity.type());
                }
            }
            case EATING_COUNTER -> {
                final int eatingCounter = readNumber(entityData).intValue();
                if (entity.javaType().is(EntityTypes26_3.PANDA)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.EAT_COUNTER), VersionedTypes.V26_3.entityDataTypes().varIntType, eatingCounter));
                } else if (eatingCounter != 0) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received EATING_COUNTER for non-PANDA entity " + entity.type() + " with non-zero value " + eatingCounter);
                }
            }
            case ATTACH_FACE -> {
                if (entity.javaType().is(EntityTypes26_3.SHULKER)) {
                    final int javaAttachFace = readNumber(entityData).intValue();
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.ATTACH_FACE), VersionedTypes.V26_3.entityDataTypes().directionType, javaAttachFace));
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received ATTACH_FACE for non-SHULKER entity " + entity.type());
                }
            }
            case PEEK_ID -> {
                if (entity.javaType().is(EntityTypes26_3.SHULKER)) {
                    final byte peek = readNumber(entityData).byteValue();
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.PEEK), VersionedTypes.V26_3.entityDataTypes().byteType, peek));
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received PEEK_ID for non-SHULKER entity " + entity.type());
                }
            }
            case ATTACHED, ATTACH_POS -> { // Not needed in java
                if (!entity.javaType().is(EntityTypes26_3.SHULKER)) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received ATTACH for non-SHULKER entity " + entity.type());
                }
            }
            case DATA_RADIUS -> {
                if (entity.javaType().isOrHasParent(EntityTypes26_3.AREA_EFFECT_CLOUD)) {
                    final float radius = readNumber(entityData).floatValue();
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.RADIUS), VersionedTypes.V26_3.entityDataTypes().floatType, radius));
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received DATA_RADIUS for non-AREA_EFFECT_CLOUD entity " + entity.type());
                }
            }
            case DATA_WAITING -> {
                if (entity.javaType().is(EntityTypes26_3.AREA_EFFECT_CLOUD)) {
                    final boolean isWaiting = readNumber(entityData).intValue() != 0;
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.WAITING), VersionedTypes.V26_3.entityDataTypes().booleanType, isWaiting));
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received DATA_WAITING for non-AREA_EFFECT_CLOUD entity " + entity.type());
                }
            }
            case DATA_PARTICLE, EFFECT_COLOR -> {
                if (entity.javaType().is(EntityTypes26_3.AREA_EFFECT_CLOUD)) {
                    final Particle particle = cloudParticle(entity);
                    if (particle != null) {
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.PARTICLE),
                                VersionedTypes.V26_3.entityDataTypes().particleType, particle));
                    }
                } else if (id == ActorDataIds.DATA_PARTICLE) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received DATA_PARTICLE for non-AREA_EFFECT_CLOUD entity " + entity.type());
                }
            }
            case AUX_VALUE_DATA -> updatePotionItem(user, entity, javaEntityData);
            case VALUE -> {
                if (entity.javaType().is(EntityTypes26_3.EXPERIENCE_ORB)) {
                    final int exp = readNumber(entityData).intValue();
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.VALUE), VersionedTypes.V26_3.entityDataTypes().varIntType, exp));
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received VALUE for non-EXPERIENCE_ORB entity " + entity.type());
                }
            }
            case INV -> {
                if (entity.javaType().is(EntityTypes26_3.WITHER)) {
                    final int invulnerabilityTicks = readNumber(entityData).intValue();
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.INV), VersionedTypes.V26_3.entityDataTypes().varIntType, invulnerabilityTicks));
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received INV for non-WITHER entity " + entity.type());
                }
            }
            case TARGET_A, TARGET_B, TARGET_C -> {
                if (entity.javaType().is(EntityTypes26_3.WITHER)) {
                    final EntityReferenceTracker.Kind kind = switch (id) {
                        case TARGET_A -> EntityReferenceTracker.Kind.WITHER_TARGET_A;
                        case TARGET_B -> EntityReferenceTracker.Kind.WITHER_TARGET_B;
                        case TARGET_C -> EntityReferenceTracker.Kind.WITHER_TARGET_C;
                        default -> throw new IllegalArgumentException("Not a wither head: " + id);
                    };
                    javaEntityData.add(entityTracker.references().update(entity, kind, readNumber(entityData).longValue()));
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received " + id + " for non-WITHER entity " + entity.type());
                }
            }
            case TARGET -> {
                final long targetId = readNumber(entityData).longValue();
                if (entity.javaType().isOrHasParent(EntityTypes26_3.GUARDIAN)) {
                    javaEntityData.add(entityTracker.references().update(entity, EntityReferenceTracker.Kind.GUARDIAN_TARGET, targetId));
                } else if (entity.javaType().is(EntityTypes26_3.FISHING_BOBBER)) {
                    javaEntityData.add(entityTracker.references().update(entity, EntityReferenceTracker.Kind.FISHING_TARGET, targetId));
                } else if (showsTargetPose(entity)) {
                    updateMobFlags(entity, javaEntityData);
                } else if (targetId != 0) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received TARGET for unsupported entity " + entity.type() + " with non-zero value " + targetId);
                }
            }
            case BLOCK_TARGET -> {
                if (entity.javaType().is(EntityTypes26_3.END_CRYSTAL)) {
                    if (entityData.getValue() instanceof BlockPosition blockPosition) {
                        // Bedrock uses the zero position to clear a crystal beam target.
                        final BlockPosition target = blockPosition.x() == 0 && blockPosition.y() == 0 && blockPosition.z() == 0
                                ? null : blockPosition;
                        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.BEAM_TARGET), VersionedTypes.V26_3.entityDataTypes().optionalBlockPositionType, target));
                    }
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received BLOCK_TARGET for non-END_CRYSTAL entity " + entity.type());
                }
            }
            case RESERVED_038 -> { // SCALE
                final float scale = readNumber(entityData).floatValue();
                updateSharedFlags(entity, javaEntityData);
                updateScale(entity, scale, javaEntityData);
                updateInteractionDimensions(entity, true, true, javaEntityData);
            }
            case RESERVED_053, RESERVED_054 -> { // Native collision-box base width and height
                updateInteractionDimensions(entity, id == ActorDataIds.RESERVED_053, id == ActorDataIds.RESERVED_054, javaEntityData);
                if (entity.javaType().is(EntityTypes26_3.ARMOR_STAND) && entity.type().equals("minecraft:armor_stand")
                        && entity.entityData().containsKey(ActorDataIds.RESERVED_053) && entity.entityData().containsKey(ActorDataIds.RESERVED_054)) {
                    updateArmorStandFlags(entity, javaEntityData);
                }
            }
            case COMMAND_NAME -> {
                if (entity.javaType().is(EntityTypes26_3.COMMAND_BLOCK_MINECART)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.COMMAND_NAME),
                            VersionedTypes.V26_3.entityDataTypes().stringType, entityData.value()));
                }
            }
            case LAST_COMMAND_OUTPUT -> {
                if (entity.javaType().is(EntityTypes26_3.COMMAND_BLOCK_MINECART)) {
                    javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.LAST_OUTPUT),
                            VersionedTypes.V26_3.entityDataTypes().componentType, commandOutput(user, entityData.value())));
                }
            }
            case DATA_SPELL_CASTING_COLOR -> {
                if (!entity.javaType().isOrHasParent(EntityTypes26_3.SPELLCASTER_ILLAGER)) {
                    return false;
                }
                javaEntityData.add(spellCasting(entity));
            }
            case HITBOX -> {
                // Retained metadata drives separate picking targets after the full sparse update.
            }
            case AGENT, BALLOON_ANCHOR -> {
            } // Education edition only, ignore
            default -> {
                return false;
            }
        }

        return true;
    }

    /** Java's minecart editor shows LAST_OUTPUT as its previous output. An empty Bedrock output stays empty. */
    static Tag commandOutput(final UserConnection user, final String output) {
        return output.isEmpty() ? TextUtil.stringToNbt("") : TextUtil.stringToNbt(output, user);
    }

    public static void rewriteProperties(final UserConnection user, final Entity entity, final EntityProperties syncedProperties, final List<EntityData> javaEntityData) {
        final EntityPropertyTracker epTracker = user.get(EntityPropertyTracker.class);
        final EntityProperties properties = epTracker.applyOverrides(entity.uniqueId(), syncedProperties);
        final CompoundTag registries = BedrockProtocol.MAPPINGS.getJavaRegistries();
        final EntityPropertyList expectedProperties = epTracker.getEntityProperties(entity.type());
        if (expectedProperties == null) {
            //ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to find expected properties for entity " + entity.type());
            return;
        }
        entity.retainEntityProperties(expectedProperties.resolveValues(properties));

        for (EntityPropertyList.IntValue propertyValue : expectedProperties.resolveInts(properties.intProperties())) {
            final int i = propertyValue.value();
            final EntityProperty property = propertyValue.property();

            if (property instanceof EntityProperty.BooleanProperty booleanProperty) {
                final boolean value = i != 0;

                switch (booleanProperty.identifier()) {
                    case "minecraft:can_move" -> {
                        if (entity.javaType().is(EntityTypes26_3.HAPPY_GHAST)) {
                            javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.STAYS_STILL), VersionedTypes.V26_3.entityDataTypes().booleanType, !value));
                        } else {
                            ViaBedrock.getPlatform().getLogger().warning("Received can_move property for non-HAPPY_GHAST entity " + entity.type());
                        }
                    }
                    case "minecraft:has_nectar" -> {
                        if (entity.javaType().is(EntityTypes26_3.BEE)) {
                            entity.setHasNectar(value);
                            final byte bitmask = beeFlags(entity.entityFlags(), value);
                            final int flagsIndex = entity.getJavaEntityDataIndex(EntityDataFields.FLAGS);
                            javaEntityData.removeIf(data -> data.id() == flagsIndex);
                            javaEntityData.add(new EntityData(flagsIndex, VersionedTypes.V26_3.entityDataTypes().byteType, bitmask));
                        } else {
                            ViaBedrock.getPlatform().getLogger().warning("Received has_nectar property for non-BEE entity " + entity.type());
                        }
                    }
                    default -> {
                    }
                }
            } else if (property instanceof EntityProperty.IntProperty integerProperty) {
                ViaBedrock.getPlatform().getLogger().fine("Ignoring int property " + integerProperty.identifier() + " for entity " + entity.type());
            } else if (property instanceof EntityProperty.EnumProperty enumProperty) {
                if (i < 0 || i >= enumProperty.possibleValues().size()) {
                    ViaBedrock.getPlatform().getLogger().warning("Received invalid value " + i + " for enum property " + enumProperty.identifier() + " on entity " + entity.type());
                    continue;
                }
                final String value = enumProperty.possibleValues().get(i);

                switch (enumProperty.identifier()) {
                    case "minecraft:climate_variant" -> {
                        final String namespacedVariant = Key.namespaced(value);

                        final String registryName = switch (entity.javaType()) {
                            case CHICKEN -> RegistryKeys.CHICKEN_VARIANT;
                            case COW -> RegistryKeys.COW_VARIANT;
                            case PIG -> RegistryKeys.PIG_VARIANT;
                            default -> {
                                ViaBedrock.getPlatform().getLogger().warning("Received climate_variant for unsupported entity " + entity.type());
                                yield null;
                            }
                        };
                        final EntityDataType variantType = switch (entity.javaType()) {
                            case CHICKEN -> VersionedTypes.V26_3.entityDataTypes().chickenVariantType;
                            case COW -> VersionedTypes.V26_3.entityDataTypes().cowVariantType;
                            case PIG -> VersionedTypes.V26_3.entityDataTypes().pigVariantType;
                            default -> null;
                        };

                        if (registryName != null && variantType != null) {
                            final CompoundTag variantRegistry = registries.getCompoundTag(registryName);
                            final int javaVariant = registryIndex(variantRegistry, namespacedVariant);

                            if (javaVariant != -1) {
                                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.VARIANT), variantType, javaVariant));
                            } else {
                                ViaBedrock.getPlatform().getLogger().warning("Failed to find variant " + namespacedVariant + " in registry " + registryName + " for entity " + entity.type());
                            }
                        }
                    }
                    case "minecraft:sound_variant" -> {
                        final String namespacedVariant = Key.namespaced(javaSoundVariant(value));

                        final String registryName = switch (entity.javaType()) {
                            case CHICKEN -> RegistryKeys.CHICKEN_SOUND_VARIANT;
                            case COW -> RegistryKeys.COW_SOUND_VARIANT;
                            case PIG -> RegistryKeys.PIG_SOUND_VARIANT;
                            case WOLF -> RegistryKeys.WOLF_SOUND_VARIANT;
                            case CAT -> RegistryKeys.CAT_SOUND_VARIANT;
                            default -> {
                                ViaBedrock.getPlatform().getLogger().warning("Received sound_variant for unsupported entity " + entity.type());
                                yield null;
                            }
                        };
                        final EntityDataType variantType = switch (entity.javaType()) {
                            case CHICKEN -> VersionedTypes.V26_3.entityDataTypes().chickenSoundVariant;
                            case COW -> VersionedTypes.V26_3.entityDataTypes().cowSoundVariant;
                            case PIG -> VersionedTypes.V26_3.entityDataTypes().pigSoundVariant;
                            case WOLF -> VersionedTypes.V26_3.entityDataTypes().wolfSoundVariantType;
                            case CAT -> VersionedTypes.V26_3.entityDataTypes().catSoundVariant;
                            default -> null;
                        };

                        if (registryName != null && variantType != null) {
                            final CompoundTag variantRegistry = registries.getCompoundTag(registryName);
                            final int javaVariant = registryIndex(variantRegistry, namespacedVariant);

                            if (javaVariant != -1) {
                                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.SOUND_VARIANT), variantType, javaVariant));
                            } else {
                                ViaBedrock.getPlatform().getLogger().warning("Failed to find sound variant " + namespacedVariant + " in registry " + registryName + " for entity " + entity.type());
                            }
                        }
                    }
                    case "minecraft:armadillo_state" -> {
                        if (entity instanceof ArmadilloEntity armadillo) {
                            armadillo.translateState(value, javaEntityData);
                        }
                    }
                    case "minecraft:chest_interaction" -> {
                        if (entity.javaType().is(EntityTypes26_3.COPPER_GOLEM)) {
                            final int state = switch (value) {
                                case "none" -> 0; // IDLE
                                case "take" -> 1; // GETTING_ITEM
                                case "take_fail" -> 2; // GETTING_NO_ITEM
                                case "put" -> 3; // DROPPING_ITEM
                                case "put_fail" -> 4; // DROPPING_NO_ITEM
                                default -> -1;
                            };

                            if (state != -1) {
                                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.COPPER_GOLEM_STATE), VersionedTypes.V26_3.entityDataTypes().copperGolemState, state));
                            } else {
                                ViaBedrock.getPlatform().getLogger().warning("Received unknown chest_interaction state " + value + " for COPPER_GOLEM entity " + entity.type());
                            }
                        } else {
                            ViaBedrock.getPlatform().getLogger().warning("Received chest_interaction for non-COPPER_GOLEM entity " + entity.type());
                        }
                    }
                    case "minecraft:oxidation_level" -> {
                        if (entity.javaType().is(EntityTypes26_3.COPPER_GOLEM)) {
                            final int state = switch (value) {
                                case "unoxidized" -> 0; // UNAFFECTED
                                case "exposed" -> 1; // EXPOSED
                                case "weathered" -> 2; // WEATHERED
                                case "oxidized" -> 3; // OXIDIZED
                                default -> -1;
                            };

                            if (state != -1) {
                                javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.WEATHER_STATE), VersionedTypes.V26_3.entityDataTypes().weatheringCopperState, state));
                            } else {
                                ViaBedrock.getPlatform().getLogger().warning("Received unknown oxidation_level state " + value + " for COPPER_GOLEM entity " + entity.type());
                            }
                        } else {
                            ViaBedrock.getPlatform().getLogger().warning("Received oxidation_level for non-COPPER_GOLEM entity " + entity.type());
                        }
                    }
                    default -> ViaBedrock.getPlatform().getLogger().fine("Ignoring enum property " + enumProperty.identifier() + " for entity " + entity.type());
                }
            }
        }

        for (EntityPropertyList.FloatValue propertyValue : expectedProperties.resolveFloats(properties.floatProperties())) {
            ViaBedrock.getPlatform().getLogger().fine("Ignoring float property " + propertyValue.property().identifier() + " for entity " + entity.type());
        }
    }

    private static void rewriteVillagerData(final Entity entity, final List<EntityData> javaEntityData) {
        // Java 26.3 uses the built-in villager type and profession IDs.
        final int climate = switch (villagerValue(entity, ActorDataIds.MARK_VARIANT)) {
            case 1 -> 0; // desert
            case 2 -> 1; // jungle
            case 3 -> 3; // savanna
            case 4 -> 4; // snow
            case 5 -> 5; // swamp
            case 6 -> 6; // taiga
            default -> 2; // plains
        };
        final int profession = switch (villagerValue(entity, ActorDataIds.VARIANT)) {
            case 1 -> 5; // farmer
            case 2 -> 6; // fisherman
            case 3 -> 12; // shepherd
            case 4 -> 7; // fletcher
            case 5 -> 9; // librarian
            case 6 -> 3; // cartographer
            case 7 -> 4; // cleric
            case 8 -> 1; // armorer
            case 9 -> 14; // weaponsmith
            case 10 -> 13; // toolsmith
            case 11 -> 2; // butcher
            case 12 -> 8; // leatherworker
            case 13 -> 10; // mason
            case 14 -> 11; // nitwit
            default -> 0; // none
        };
        final int level = Math.clamp(villagerValue(entity, ActorDataIds.TRADE_TIER), 0, 4) + 1;
        final int index = entity.getJavaEntityDataIndex(EntityDataFields.VILLAGER_DATA);
        // A single update can carry more than one component of the Java value.
        javaEntityData.removeIf(data -> data.id() == index);
        javaEntityData.add(new EntityData(index, VersionedTypes.V26_3.entityDataTypes().villagerDataType,
                new VillagerData(climate, profession, level)));
    }

    private static int villagerValue(final Entity entity, final ActorDataIds id) {
        final EntityData data = entity.entityData().get(id);
        return data == null ? 0 : readNumber(data).intValue();
    }

    private static int registryIndex(final CompoundTag registry, final String name) {
        if (registry == null) {
            return -1;
        }

        int index = 0;
        for (String key : registry.keySet()) {
            if (key.equals(name)) {
                return index;
            }
            index++;
        }
        return -1;
    }

    private static void updateArmorStandFlags(final Entity entity, final List<EntityData> javaEntityData) {
        byte flags = (byte) (entity.entityData().containsKey(ActorDataIds.POSE_INDEX) ? 0x04 : 0); // Has arms
        // Java marker dimensions represent an explicitly empty native armor-stand box.
        // Actor scale alone cannot establish marker semantics.
        if (entity.type().equals("minecraft:armor_stand")
                && isZeroBaseDimension(entity, ActorDataIds.RESERVED_053) && isZeroBaseDimension(entity, ActorDataIds.RESERVED_054)) {
            flags |= 0x10;
        }
        final int index = entity.getJavaEntityDataIndex(EntityDataFields.CLIENT_FLAGS);
        javaEntityData.removeIf(data -> data.id() == index);
        javaEntityData.add(new EntityData(index, VersionedTypes.V26_3.entityDataTypes().byteType, flags));
    }

    private static boolean isZeroBaseDimension(final Entity entity, final ActorDataIds id) {
        final EntityData data = entity.entityData().get(id);
        return data != null && data.value() instanceof Number number && number.doubleValue() == 0D;
    }

    private static void updateInteractionDimensions(final Entity entity, final boolean width, final boolean height, final List<EntityData> javaEntityData) {
        if (!entity.javaType().is(EntityTypes26_3.INTERACTION)) {
            return;
        }
        final var dimensions = entity.boundingBoxDimensions();
        if (width) {
            dimensions.width().ifPresent(value -> updateInteractionDimension(entity, EntityDataFields.WIDTH, value, javaEntityData));
        }
        if (height) {
            dimensions.height().ifPresent(value -> updateInteractionDimension(entity, EntityDataFields.HEIGHT, value, javaEntityData));
        }
    }

    private static void updateInteractionDimension(final Entity entity, final String field, final float value, final List<EntityData> javaEntityData) {
        final int index = entity.getJavaEntityDataIndex(field);
        javaEntityData.removeIf(data -> data.id() == index);
        javaEntityData.add(new EntityData(index, VersionedTypes.V26_3.entityDataTypes().floatType, value));
    }

    private static void updateNameVisibility(final Entity entity, final List<EntityData> javaEntityData) {
        final EntityData name = entity.entityData().get(ActorDataIds.NAME);
        final EntityData alwaysShow = entity.entityData().get(ActorDataIds.NAMETAG_ALWAYS_SHOW);
        // Players have a profile/team name even without custom NAME metadata.
        // Other Java actors fall back to their translated type label when NAME is empty.
        final boolean hasName = entity.javaType().is(EntityTypes26_3.PLAYER)
                || name != null && !((String) name.value()).isEmpty();
        final boolean visible = hasName && alwaysShow != null && readNumber(alwaysShow).intValue() != 0;
        final int index = entity.getJavaEntityDataIndex(EntityDataFields.CUSTOM_NAME_VISIBLE);
        javaEntityData.removeIf(data -> data.id() == index);
        javaEntityData.add(new EntityData(index, VersionedTypes.V26_3.entityDataTypes().booleanType, visible));
    }

    private static void updateMobFlags(final Entity entity, final List<EntityData> javaEntityData) {
        byte mobBitMask = 0;
        if (entity.entityFlags().contains(ActorFlags.NOAI)) {
            mobBitMask |= 0x01;
        }
        if (showsTargetPose(entity) && entity.nativeTargetId() != 0) {
            mobBitMask |= 0x04; // Aggressive
        }
        final int index = entity.getJavaEntityDataIndex(EntityDataFields.MOB_FLAGS);
        javaEntityData.removeIf(data -> data.id() == index);
        javaEntityData.add(new EntityData(index, VersionedTypes.V26_3.entityDataTypes().byteType, mobBitMask));
    }

    /**
     * Native skeletons and zombies use controller.animation.humanoid.bow_and_arrow, which raises the arms
     * toward the target while query.has_target is set. Java draws the same pose for an aggressive mob.
     * Native drowned do not use that controller.
     */
    static boolean showsTargetPose(final Entity entity) {
        return entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_SKELETON)
                || entity.javaType().isOrHasParent(EntityTypes26_3.ZOMBIE) && !entity.javaType().is(EntityTypes26_3.DROWNED);
    }

    private static void updateSharedFlags(final Entity entity, final List<EntityData> javaEntityData) {
        final int index = entity.getJavaEntityDataIndex(EntityDataFields.SHARED_FLAGS);
        javaEntityData.removeIf(data -> data.id() == index);
        javaEntityData.add(new EntityData(index, VersionedTypes.V26_3.entityDataTypes().byteType, sharedFlags(entity)));
    }

    static byte sharedFlags(final Entity entity) {
        final Set<ActorFlags> bedrockFlags = entity.entityFlags();
        byte javaBitMask = 0; // https://minecraft.wiki/w/Java_Edition_protocol/Entity_metadata#Entity
        if (bedrockFlags.contains(ActorFlags.ONFIRE)) {
            javaBitMask |= (1 << 0);
        }
        if (bedrockFlags.contains(ActorFlags.SNEAKING)) {
            javaBitMask |= (1 << 1);
        }
        if (bedrockFlags.contains(ActorFlags.RIDING)) {
            javaBitMask |= (1 << 2);
        }
        if (bedrockFlags.contains(ActorFlags.SPRINTING)) {
            javaBitMask |= (1 << 3);
        }
        if (bedrockFlags.contains(ActorFlags.SWIMMING)) {
            javaBitMask |= (1 << 4);
        }
        // Native zero scale collapses the actor body; Java living scale clamps above zero.
        if (bedrockFlags.contains(ActorFlags.INVISIBLE) || entity.scale() == 0F) {
            javaBitMask |= (1 << 5);
        }
        if (bedrockFlags.contains(ActorFlags.GLIDING)) {
            javaBitMask |= (byte) (1 << 7);
        }

        return javaBitMask;
    }

    static boolean shouldTranslateName(final Entity entity) {
        // Bedrock uses NAME for an item's label, a projectile's source item, and
        // experience orbs. Java treats these as visible custom entity names.
        return !entity.javaType().is(EntityTypes26_3.ITEM)
                && !entity.javaType().isOrHasParent(EntityTypes26_3.PROJECTILE)
                && !entity.javaType().isOrHasParent(EntityTypes26_3.ABSTRACT_FIREBALL)
                && !entity.javaType().is(EntityTypes26_3.EYE_OF_ENDER)
                && !entity.javaType().is(EntityTypes26_3.EXPERIENCE_ORB);
    }

    static int cushionColor(final int bedrockVariant) {
        // Bedrock's cushion render controller orders dyes black to white. Java's
        // DyeColor metadata uses white to black, so the indexes are reversed.
        return bedrockVariant >= 0 && bedrockVariant < 16 ? 15 - bedrockVariant : -1;
    }

    /**
     * The native fox animations read is_sitting, is_stalking, is_interested and is_sleeping. Java draws the same poses
     * from its sitting, crouching, interested and sleeping bits.
     */
    static byte foxFlags(final Set<ActorFlags> flags) {
        byte mask = 0;
        if (flags.contains(ActorFlags.SITTING)) {
            mask |= 0x01;
        }
        if (flags.contains(ActorFlags.STALKING)) {
            mask |= 0x04;
        }
        if (flags.contains(ActorFlags.INTERESTED)) {
            mask |= 0x08;
        }
        if (flags.contains(ActorFlags.SLEEPING)) {
            mask |= 0x20;
        }
        return mask;
    }

    /** The native panda animations read SNEEZING, ROLLING, SITTING and LAYING_DOWN. Java uses one bit for each pose. */
    static byte pandaFlags(final Set<ActorFlags> flags) {
        byte mask = 0;
        if (flags.contains(ActorFlags.SNEEZING)) {
            mask |= 0x02;
        }
        if (flags.contains(ActorFlags.ROLLING)) {
            mask |= 0x04;
        }
        if (flags.contains(ActorFlags.SITTING)) {
            mask |= 0x08;
        }
        if (flags.contains(ActorFlags.LAYING_DOWN)) {
            mask |= 0x10;
        }
        return mask;
    }

    private static EntityData spellCasting(final Entity entity) {
        final EntityData color = entity.entityData().get(ActorDataIds.DATA_SPELL_CASTING_COLOR);
        final byte spell = entity.entityFlags().contains(ActorFlags.CASTING) ? javaSpell(color == null ? 0 : readNumber(color).intValue()) : 0;
        return new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.SPELL_CASTING), VersionedTypes.V26_3.entityDataTypes().byteType, spell);
    }

    /**
     * Java draws a casting spellcaster from its spell id, while Bedrock sends CASTING with the spell's particle color. The
     * vanilla evoker colors #B3B3CC, #664D59 and #B38033 are Java's vex, fang and wololo colors, so the nearest Java spell
     * color selects the id.
     */
    static byte javaSpell(final int argb) {
        final int[][] colors = {{0xB3, 0xB3, 0xCC}, {0x66, 0x4D, 0x59}, {0xB3, 0x80, 0x33}, {0x4D, 0x4D, 0xCC}, {0x1A, 0x1A, 0x33}};
        final int red = argb >> 16 & 0xFF;
        final int green = argb >> 8 & 0xFF;
        final int blue = argb & 0xFF;
        int best = 0;
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < colors.length; i++) {
            final int dr = red - colors[i][0];
            final int dg = green - colors[i][1];
            final int db = blue - colors[i][2];
            final int distance = dr * dr + dg * dg + db * db;
            if (distance < bestDistance) {
                best = i;
                bestDistance = distance;
            }
        }
        return (byte) (best + 1);
    }

    /** An empty hand or an item without a block state carries nothing, which Java encodes as 0. */
    public static int carriedBlockState(final BedrockItem item, final IntUnaryOperator bedrockToJavaBlockState) {
        if (item == null || item.isEmpty() || !item.hasBlockState()) {
            return 0;
        }
        return Math.max(0, bedrockToJavaBlockState.applyAsInt(item.blockRuntimeId()));
    }

    static byte beeFlags(final Set<ActorFlags> flags, final boolean hasNectar) {
        byte javaFlags = 0;
        if (flags.contains(ActorFlags.ANGRY)) {
            javaFlags |= 0x02;
        }
        if (hasNectar) {
            javaFlags |= 0x08;
        }
        return javaFlags;
    }

    static byte livingUseFlags(final Set<ActorFlags> flags, final boolean offhandShield) {
        if (!flags.contains(ActorFlags.USINGITEM) && !flags.contains(ActorFlags.BLOCKING)) {
            return 0;
        }
        return (byte) (1 | (flags.contains(ActorFlags.BLOCKING) && offhandShield ? 2 : 0));
    }

    public static EntityData livingUseMetadata(final Entity entity) {
        final boolean offhandShield = entity instanceof ClientPlayerEntity clientPlayer && clientPlayer.isShieldBlocking()
                ? clientPlayer.shieldBlockingHand() == InteractionHand.OFF_HAND
                : entity.isOffhandShield();
        return new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.LIVING_ENTITY_FLAGS),
                VersionedTypes.V26_3.entityDataTypes().byteType, livingUseFlags(entity.entityFlags(), offhandShield));
    }

    static byte sheepWool(final Entity entity) {
        final EntityData colorData = entity.entityData().get(ActorDataIds.COLOR_INDEX);
        final int color = colorData != null ? readNumber(colorData).intValue() & 0x0F : 0;
        return (byte) (color | (entity.entityFlags().contains(ActorFlags.SHEARED) ? 0x10 : 0));
    }

    private static void addTropicalFishVariant(final Entity entity, final List<EntityData> javaEntityData) {
        final int variant = tropicalFishVariant(entity);
        if (variant >= 0) {
            javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.TYPE_VARIANT),
                    VersionedTypes.V26_3.entityDataTypes().varIntType, variant));
        }
    }

    static int tropicalFishVariant(final Entity entity) {
        final int base = tropicalFishComponent(entity, ActorDataIds.VARIANT, 1);
        final int pattern = tropicalFishComponent(entity, ActorDataIds.MARK_VARIANT, 5);
        final int baseColor = tropicalFishComponent(entity, ActorDataIds.COLOR_INDEX, 15);
        final int patternColor = tropicalFishComponent(entity, ActorDataIds.COLOR_2_INDEX, 15);
        if (base < 0 || pattern < 0 || baseColor < 0 || patternColor < 0) {
            return -1;
        }
        return base | pattern << 8 | baseColor << 16 | patternColor << 24;
    }

    private static int tropicalFishComponent(final Entity entity, final ActorDataIds id, final int maximum) {
        final EntityData data = entity.entityData().get(id);
        if (data == null) {
            return 0;
        }
        final int value = readNumber(data).intValue();
        return value >= 0 && value <= maximum ? value : -1;
    }

    /**
     * Native vehicles scale their hurt wobble by 40 minus STRUCTURAL_INTEGRITY, where Java scales it by DAMAGE.
     */
    static float vehicleDamage(final int structuralIntegrity) {
        return Math.max(0, VEHICLE_FULL_STRUCTURAL_INTEGRITY - structuralIntegrity);
    }

    static boolean boatPaddleTurning(final Entity entity, final ActorDataIds id) {
        final EntityData data = entity.entityData().get(id);
        return data != null && readNumber(data).floatValue() > 0f;
    }

    static int minecartDisplayBlockState(final Entity entity, final IntUnaryOperator bedrockToJavaBlockState) {
        final EntityData customDisplay = entity.entityData().get(ActorDataIds.CUSTOM_DISPLAY);
        final EntityData displayTile = entity.entityData().get(ActorDataIds.DISPLAY_TILE_RUNTIME_ID);
        if (customDisplay == null || displayTile == null || readNumber(customDisplay).intValue() == 0) {
            return 0;
        }
        return Math.max(0, bedrockToJavaBlockState.applyAsInt(readNumber(displayTile).intValue()));
    }

    private static void updateScale(final Entity entity, final float scale, final List<EntityData> javaEntityData) {
        if (!entity.javaType().isOrHasParent(EntityTypes26_3.LIVING_ENTITY) || scale == 0f) {
            return;
        }

        if (entity.javaType().is(EntityTypes26_3.SALMON)) {
            final int type = salmonType(scale);
            javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.TYPE), VersionedTypes.V26_3.entityDataTypes().varIntType, type));
        }

        final LivingEntity livingEntity = (LivingEntity) entity;
        livingEntity.updateAttributes(new EntityAttribute("minecraft:scale", javaScale(entity, scale), (float) 1 / 16, 16));
    }

    static float javaScale(final Entity entity, final float bedrockScale) {
        // Java salmon sizes and baby models are already represented by their entity data.
        if (entity.javaType().is(EntityTypes26_3.SALMON) && (bedrockScale == 0.5f || bedrockScale == 1f || bedrockScale == 1.5f)) {
            return 1f;
        }
        if (hasBedrockBabyRenderCompensation(entity) && entity.entityFlags().contains(ActorFlags.BABY)) {
            return bedrockScale * 2f;
        }
        return bedrockScale;
    }

    private static boolean hasBedrockBabyRenderCompensation(final Entity entity) {
        // These vanilla Bedrock baby models render at twice their entity scale.
        return switch (entity.javaType()) {
            case AXOLOTL, BEE, CHICKEN, COW, FOX, GOAT, MOOSHROOM, OCELOT, PIG, SHEEP, WOLF -> true;
            default -> false;
        };
    }

    static int salmonType(final float scale) {
        if (scale == 0.5f) {
            return 0; // SMALL
        }
        if (scale == 1.5f) {
            return 2; // LARGE
        }
        return 1; // MEDIUM, including custom scales
    }

    /**
     * Bedrock names the base sound variant "default" and the angry wolf "mad". Java's sound variant registries name
     * them "classic" and "angry"; the other names match.
     */
    static String javaSoundVariant(final String bedrockVariant) {
        return switch (bedrockVariant) {
            case "default" -> "classic";
            case "mad" -> "angry";
            default -> bedrockVariant;
        };
    }

    /** Java's AbstractHorse flags: tame 0x02, eating 0x10 and standing 0x20. */
    static byte horseFlags(final Set<ActorFlags> bedrockFlags) {
        byte flags = 0;
        if (bedrockFlags.contains(ActorFlags.TAMED)) {
            flags |= 0x02;
        }
        if (bedrockFlags.contains(ActorFlags.EATING)) {
            flags |= 0x10;
        }
        if (bedrockFlags.contains(ActorFlags.STANDING)) {
            flags |= 0x20;
        }
        return flags;
    }

    /** Java mounts that keep their saddle in the SADDLE equipment slot. Llamas wear carpets instead. */
    static boolean isSaddleable(final EntityTypes26_3 type) {
        return type.isOrHasParent(EntityTypes26_3.ABSTRACT_HORSE) && !type.isOrHasParent(EntityTypes26_3.LLAMA)
                || type.is(EntityTypes26_3.PIG) || type.is(EntityTypes26_3.STRIDER)
                || type.is(EntityTypes26_3.NAUTILUS) || type.is(EntityTypes26_3.ZOMBIE_NAUTILUS);
    }

    /**
     * Bedrock reports a saddle with the SADDLED actor flag. Java reads it from the SADDLE equipment slot, which gates
     * mounted control, the jump bar and the saddle model.
     */
    private static void updateSaddle(final UserConnection user, final Entity entity, final boolean saddled) {
        if (entity.javaSaddled() != null && entity.javaSaddled() == saddled) {
            return;
        }
        entity.setJavaSaddled(saddled);
        final PacketWrapper equipment = PacketWrapper.create(ClientboundPackets26_3.SET_EQUIPMENT, user);
        equipment.write(Types.VAR_INT, entity.javaId()); // entity id
        equipment.write(Types.BYTE, (byte) EquipmentSlot.SADDLE.ordinal()); // slot
        equipment.write(VersionedTypes.V26_3.item, saddled
                ? new StructuredItem(BedrockProtocol.MAPPINGS.getJavaItems().get("minecraft:saddle"), 1) : StructuredItem.empty()); // item
        equipment.scheduleSend(BedrockProtocol.class);
    }

    private static Number readNumber(final EntityData data) {
        if (data.dataType() == null || data.getValue() == null) {
            throw new IllegalArgumentException("EntityData " + data.id() + " has null data type or value");
        }
        return switch ((EntityDataTypesBedrock) data.dataType()) {
            case BYTE -> (byte) data.getValue();
            case SHORT -> (short) data.getValue();
            case INT -> (int) data.getValue();
            case FLOAT -> (float) data.getValue();
            case LONG -> (long) data.getValue();
            default -> throw new IllegalArgumentException("Unsupported number type: " + data.dataType());
        };
    }

    static Item fireworkDisplayItem(final EntityData data, final Function<CompoundTag, Item> convert) {
        if (data.dataType() != EntityDataTypesBedrock.TAG || !(data.value() instanceof CompoundTag tag)) {
            return null;
        }
        // Rocket metadata contains item user data, rather than a saved item stack.
        // Convert the complete tag through the ordinary item path, including empty
        // metadata updates that clear the previous explosions and flight value.
        final CompoundTag stack = new CompoundTag();
        stack.putString("Name", "minecraft:firework_rocket");
        stack.putByte("Count", (byte) 1);
        stack.put("tag", tag.copy());
        return convert.apply(stack);
    }

    private static void updatePotionItem(final UserConnection user, final Entity entity, final List<EntityData> javaEntityData) {
        if (!entity.javaType().is(EntityTypes26_3.SPLASH_POTION) && !entity.javaType().is(EntityTypes26_3.LINGERING_POTION)) {
            return;
        }
        final ItemRewriter items = user.get(ItemRewriter.class);
        if (items == null) {
            return;
        }
        javaEntityData.add(new EntityData(entity.getJavaEntityDataIndex(EntityDataFields.ITEM_STACK),
                VersionedTypes.V26_3.entityDataTypes().itemType, potionDisplayItem(entity, items::javaItemStack)));
    }

    static Item potionDisplayItem(final Entity entity, final Function<CompoundTag, Item> convert) {
        final String identifier = entity.entityFlags().contains(ActorFlags.LINGERING)
                || "minecraft:lingering_potion".equals(entity.type()) ? "minecraft:lingering_potion" : "minecraft:splash_potion";
        final EntityData auxiliary = entity.entityData().get(ActorDataIds.AUX_VALUE_DATA);
        final short damage = auxiliary == null ? 0 : readNumber(auxiliary).shortValue();
        final CompoundTag stack = new CompoundTag();
        stack.putString("Name", identifier);
        stack.putShort("Damage", damage);
        stack.putByte("Count", (byte) 1);
        return convert.apply(stack);
    }

    private static boolean needsLevelEventData(final ParticleType type) {
        return switch (type) {
            case Terrain, BrushDust, IconCrack, Food, FallingDust -> true;
            default -> false;
        };
    }

    static Particle cloudParticle(final Entity entity) {
        final EntityData nativeParticle = entity.entityData().get(ActorDataIds.DATA_PARTICLE);
        if (nativeParticle == null) {
            return null;
        }
        final ParticleType type = ParticleType.getByValue(readNumber(nativeParticle).intValue());
        final var mapping = BedrockProtocol.MAPPINGS.getBedrockToJavaLevelEventParticles().get(type);
        if (mapping == null || needsLevelEventData(type)) {
            // A cloud carries no block, item or dust color for these types. Java cannot decode their particles
            // without one, and Geyser servers send Terrain clouds, so keep the current Java particle instead.
            return null;
        }
        final Particle particle = mapping.particle().copy();
        if (type == ParticleType.MobSpell || type == ParticleType.MobSpellAmbient || type == ParticleType.MobSpellInstantaneous) {
            final EntityData nativeColor = entity.entityData().get(ActorDataIds.EFFECT_COLOR);
            final int color = nativeColor == null ? 0 : readNumber(nativeColor).intValue();
            particle.add(Types.INT, 0xFF000000 | color & 0xFFFFFF);
        }
        return particle;
    }

    private EntityMetadataRewriter() {
    }

}
