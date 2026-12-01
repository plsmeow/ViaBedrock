/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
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
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.FloatTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.Holder;
import com.viaversion.viaversion.api.minecraft.Particle;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.util.Key;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.model.CustomMusic;
import net.raphimc.viabedrock.api.model.SoundPlaybackMessage;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.resourcepack.definition.SoundDefinitions;
import net.raphimc.viabedrock.api.resourcepack.definition.TextDefinitions;
import net.raphimc.viabedrock.api.util.MathUtil;
import net.raphimc.viabedrock.protocol.model.SpawnParticleEffect;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.model.NativeParticlePlaybackMessage;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.BedrockMappingData;
import net.raphimc.viabedrock.protocol.data.enums.Dimension;
import net.raphimc.viabedrock.protocol.data.enums.Direction;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.LevelEvent;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.NoteBlockInstrument;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ParticleType;
import net.raphimc.viabedrock.protocol.data.enums.java.GameEventType;
import net.raphimc.viabedrock.protocol.data.enums.java.PositionSourceType;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.SoundSource;
import net.raphimc.viabedrock.protocol.data.generated.java.RegistryKeys;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.PlaySound;
import net.raphimc.viabedrock.protocol.model.SoundUpdate;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.BlockInteractionSoundTracker;
import net.raphimc.viabedrock.protocol.storage.BlockInteractionSoundTracker.BreakSoundSource;
import net.raphimc.viabedrock.protocol.storage.BreakingTracker;
import net.raphimc.viabedrock.protocol.storage.ChunkTracker;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.EntityTracker;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntUnaryOperator;
import java.util.logging.Level;

public final class WorldEffectPackets {

    private static final float SWIM_VOLUME_RANGE = 16777215F;

    // Only log warnings about missing mappings if explicitly enabled for debugging
    // The Bedrock Dedicated Server sends a lot of unknown sound events which are expected to be ignored in most cases (Resource packs could add custom sounds for certain events)
    private static final boolean LEVEL_SOUND_DEBUG_LOG = false;
    // Java's mace sends this power with its smash attack level event; Bedrock's event carries no count.
    private static final int SMASH_ATTACK_PARTICLE_POWER = 750;

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.UPDATE_SOUND_DATA, null, wrapper -> {
            final SoundUpdate update = wrapper.read(SoundUpdate.TYPE);
            if (!nativeSound(wrapper, new SoundPlaybackMessage.Update(update.handle(), update.event()))) {
                // Java's sound packet has no per-instance playback controls.
                wrapper.cancel();
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.PLAY_SOUND, ClientboundPackets26_3.SOUND, wrapper -> {
            final PlaySound sound = wrapper.read(PlaySound.TYPE);
            final BedrockMappingData.JavaSound javaSound = BedrockProtocol.MAPPINGS.getBedrockToJavaSounds().get(sound.name());
            if (nativeSound(wrapper, new SoundPlaybackMessage.Play(sound,
                    javaSound == null ? "" : javaSound.identifier(), javaSound == null ? 0 : javaSound.category().ordinal()))) {
                return;
            }
            if (javaSound == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown bedrock sound: " + sound.name());
                wrapper.cancel();
                return;
            }

            writePlaySound(wrapper, sound, javaSound.id(), javaSound.category().ordinal(), ThreadLocalRandom.current().nextLong());
        });
        protocol.registerClientbound(ClientboundBedrockPackets.STOP_SOUND, ClientboundPackets26_3.STOP_SOUND, wrapper -> {
            final String name = wrapper.read(BedrockTypes.STRING); // sound name
            final boolean stopAll = wrapper.read(Types.BOOLEAN); // stop all
            final boolean stopMusic = wrapper.read(Types.BOOLEAN);
            if (nativeSound(wrapper, new SoundPlaybackMessage.Stop(name, stopAll, stopMusic))) {
                return;
            }

            if (stopAll) {
                wrapper.write(Types.BYTE, (byte) 0); // flags
            } else {
                final BedrockMappingData.JavaSound javaSound = BedrockProtocol.MAPPINGS.getBedrockToJavaSounds().get(name);
                if (javaSound == null) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown bedrock sound: " + name);
                    wrapper.cancel();
                    return;
                }

                wrapper.write(Types.BYTE, (byte) 2); // flags
                wrapper.write(Types.STRING, javaSound.identifier()); // sound identifier
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.SPAWN_PARTICLE_EFFECT, ClientboundPackets26_3.LEVEL_PARTICLES, wrapper -> {
            final SpawnParticleEffect effect = wrapper.read(SpawnParticleEffect.TYPE);
            final Dimension dimension = Dimension.getByValue(effect.dimension());
            if (dimension != wrapper.user().get(ChunkTracker.class).getDimension()) {
                wrapper.cancel();
                return;
            }
            final Entity actor = effect.actorUniqueId() == SpawnParticleEffect.WORLD ? null
                    : wrapper.user().get(EntityTracker.class).getEntityByUid(effect.actorUniqueId());
            final Position3f position = effect.resolvePosition(actor == null ? null : actor.position().subtract(0F, actor.eyeOffset(), 0F));
            if (position == null) {
                wrapper.cancel();
                return;
            }
            final String effectIdentifier = effect.identifier();

            final BedrockMappingData.JavaParticle javaParticle = BedrockProtocol.MAPPINGS.getBedrockToJavaParticles().get(effectIdentifier);
            final boolean nativePlayback = NativeParticlePlaybackMessage.supports(wrapper.user());
            if (javaParticle == null && !nativePlayback) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown bedrock particle: " + effectIdentifier);
                wrapper.cancel();
                return;
            }
            if (javaParticle != null) {
                PacketFactory.writeJavaLevelParticles(wrapper, position, switch (effectIdentifier) {
                    case "minecraft:eyeblossom_close", "minecraft:eyeblossom_open" -> {
                        final Particle particle = javaParticle.particle().copy();
                        particle.set(0, Types.DOUBLE, (double) position.x() + ThreadLocalRandom.current().nextFloat() - 0.5F); // target x
                        particle.set(1, Types.DOUBLE, (double) position.y() + ThreadLocalRandom.current().nextFloat() + 1.5F); // target y
                        particle.set(2, Types.DOUBLE, (double) position.z() + ThreadLocalRandom.current().nextFloat() - 0.5F); // target z
                        yield javaParticle.withParticle(particle);
                    }
                    default -> javaParticle;
                });
            }
            if (nativePlayback) {
                final byte[] fallback;
                final var buffer = Unpooled.buffer();
                try {
                    if (javaParticle == null) {
                        fallback = new byte[0];
                    } else {
                        wrapper.writeToBuffer(buffer);
                        Types.VAR_INT.readPrimitive(buffer); // The consumer decodes the packet body with Java's codec.
                        fallback = new byte[buffer.readableBytes()];
                        buffer.readBytes(fallback);
                    }
                } finally {
                    buffer.release();
                }
                final var binding = actor == null ? null : new NativeParticlePlaybackMessage.Actor(actor.javaId(), actor.javaUuid());
                wrapper.clearPacket();
                wrapper.setPacketType(ClientboundPackets26_3.CUSTOM_PAYLOAD);
                wrapper.write(Types.STRING, NativeParticlePlaybackMessage.CHANNEL);
                wrapper.write(NativeParticlePlaybackMessage.TYPE, new NativeParticlePlaybackMessage(effect, position, binding, fallback));
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.LEVEL_SOUND_EVENT, ClientboundPackets26_3.SOUND, wrapper -> {

            final String soundEvent = wrapper.read(BedrockTypes.STRING);
            if (soundEvent == null || soundEvent.isEmpty()) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown SoundEvent");
                wrapper.cancel();
                return;
            }
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            final int data = wrapper.read(BedrockTypes.VAR_INT); // data
            final String entityIdentifier = wrapper.read(BedrockTypes.STRING); // entity identifier
            final boolean isBabyMob = wrapper.read(Types.BOOLEAN); // is baby mob
            final boolean isGlobal = wrapper.read(Types.BOOLEAN); // is global sound
            final long actorUniqueId = wrapper.read(BedrockTypes.LONG_LE); // entity unique id
            wrapper.read(BedrockTypes.OPTIONAL_POSITION_3F); // fire at position

            final BlockInteractionSoundTracker soundTracker = wrapper.user().get(BlockInteractionSoundTracker.class);
            final ClientPlayerEntity localPlayer = wrapper.user().get(EntityTracker.class).getClientPlayer();
            if (!isGlobal && (soundTracker.consumeLocallyPlayed(soundEvent, position)
                    || localPlayer != null && soundTracker.isLocallyPlayedMiningSound(soundEvent, position,
                    actorUniqueId, localPlayer.uniqueId()))) {
                wrapper.cancel();
                return;
            }

            final boolean globalSound = isGlobal || Float.isNaN(position.x()) || Float.isNaN(position.y()) || Float.isNaN(position.z());
            if (soundEvent.startsWith("record.") && !globalSound) {
                final String song = soundEvent.substring("record.".length());
                final int songId = jukeboxSongId(wrapper.user().get(GameSessionStorage.class).getJavaRegistries().getCompoundTag(RegistryKeys.JUKEBOX_SONG), song);
                if ("null".equals(song) || songId >= 0) {
                    wrapper.setPacketType(ClientboundPackets26_3.LEVEL_EVENT);
                    writeJukeboxEvent(wrapper, new BlockPosition(MathUtil.floor(position.x()), MathUtil.floor(position.y()), MathUtil.floor(position.z())),
                            "null".equals(song) ? net.raphimc.viabedrock.protocol.data.enums.java.LevelEvent.SOUND_STOP_JUKEBOX_SONG.getValue()
                                    : net.raphimc.viabedrock.protocol.data.enums.java.LevelEvent.SOUND_PLAY_JUKEBOX_SONG.getValue(), songId);
                    return;
                }
            }
            final SoundDefinitions.ConfiguredSound configuredSound;
            switch (soundEvent) {
                case "record.null" -> {
                    wrapper.setPacketType(ClientboundPackets26_3.STOP_SOUND);
                    wrapper.write(Types.BYTE, (byte) 1); // flags
                    wrapper.write(Types.VAR_INT, SoundSource.RECORDS.ordinal()); // category id
                    return;
                }
                case "note" -> {
                    final NoteBlockInstrument noteBlockInstrument = NoteBlockInstrument.getByValue(data >> 8, NoteBlockInstrument.Harp);
                    final String noteBlockSound = BedrockProtocol.MAPPINGS.getBedrockNoteBlockInstrumentSounds().get(noteBlockInstrument);
                    final int key = data & 0xFF;
                    final float pitch = (float) Math.pow(2D, (double) (key - 12) / 12);
                    configuredSound = new SoundDefinitions.ConfiguredSound(noteBlockSound, 1F, 1F, pitch, pitch);
                }
                default -> {
                    // Swim data is a volume, not a block.
                    configuredSound = tryFindSound(wrapper.user(), soundEvent, "swim".equals(soundEvent) ? -1 : data, entityIdentifier, isBabyMob);
                    if (configuredSound == null) {
                        if (LEVEL_SOUND_DEBUG_LOG) {
                            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing level sound event mapping for " + soundEvent + " with entity identifier '" + entityIdentifier + "' and data " + data);
                        }
                        wrapper.cancel();
                        return;
                    }
                }
            }
            final BedrockMappingData.JavaSound javaSound = BedrockProtocol.MAPPINGS.getJavaSoundForLevelSoundEvent(soundEvent, configuredSound.sound());
            if (javaSound == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown bedrock sound: " + configuredSound.sound());
                wrapper.cancel();
                return;
            }
            if (!globalSound && "break".equals(soundEvent)
                    && soundTracker.isDuplicateBreakSound(position, data, BreakSoundSource.LEVEL_SOUND_EVENT)) {
                wrapper.cancel();
                return;
            }

            wrapper.write(Types.SOUND_EVENT, Holder.of(javaSound.id())); // sound id
            wrapper.write(Types.VAR_INT, javaSound.category().ordinal()); // category
            wrapper.write(Types.INT, (int) (position.x() * 8F)); // x
            wrapper.write(Types.INT, (int) (position.y() * 8F)); // y
            wrapper.write(Types.INT, (int) (position.z() * 8F)); // z
            final float volume;
            if (globalSound) {
                volume = Integer.MAX_VALUE;
            } else if ("swim".equals(soundEvent)) {
                // The native sound handler (REA: 0x1453ebb21) plays swim at data / 16777215 instead of the definition's volume.
                volume = data / SWIM_VOLUME_RANGE;
            } else {
                volume = MathUtil.randomFloatInclusive(configuredSound.minVolume(), configuredSound.maxVolume());
            }
            wrapper.write(Types.FLOAT, volume); // volume
            wrapper.write(Types.FLOAT, MathUtil.randomFloatInclusive(configuredSound.minPitch(), configuredSound.maxPitch())); // pitch
            wrapper.write(Types.LONG, ThreadLocalRandom.current().nextLong()); // seed
        });
        protocol.registerClientbound(ClientboundBedrockPackets.LEVEL_EVENT, ClientboundPackets26_3.LEVEL_EVENT, wrapper -> {
            final int rawLevelEvent = wrapper.read(BedrockTypes.VAR_INT); // event id
            final Position3f position = wrapper.read(BedrockTypes.POSITION_3F); // position
            int data = wrapper.read(BedrockTypes.VAR_INT); // data

            if ((rawLevelEvent & LevelEvent.ParticleLegacyEvent.getValue()) != 0 || rawLevelEvent == LevelEvent.ParticleGenericSpawn.getValue()) {
                wrapper.setPacketType(ClientboundPackets26_3.LEVEL_PARTICLES);
                final int rawParticleType = rawLevelEvent == LevelEvent.ParticleGenericSpawn.getValue() ? data : rawLevelEvent & ~LevelEvent.ParticleLegacyEvent.getValue();
                final ParticleType particleType = ParticleType.getByValue(rawParticleType);
                if (particleType == null) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown particle type: " + rawParticleType);
                    wrapper.cancel();
                    return;
                }
                if (rawLevelEvent == LevelEvent.ParticleGenericSpawn.getValue()) {
                    data = 0;
                }
                final BedrockMappingData.JavaParticle javaParticle = BedrockProtocol.MAPPINGS.getBedrockToJavaLevelEventParticles().get(particleType);
                if (javaParticle != null) {
                    PacketFactory.writeJavaLevelParticles(wrapper, position, switch (particleType) {
                        case IconCrack, Food -> {
                            final BedrockItem bedrockItem = new BedrockItem(data >> 16, (short) (data & 0xFFFF), (byte) 1);
                            final Particle particle = new Particle(javaParticle.particle().id());
                            particle.add(VersionedTypes.V26_3.item, wrapper.user().get(ItemRewriter.class).javaItem(bedrockItem)); // item
                            yield javaParticle.withParticle(particle);
                        }
                        case Terrain, BrushDust -> {
                            final int javaBlockState = wrapper.user().get(BlockStateRewriter.class).javaId(data);
                            if (javaBlockState != -1) {
                                final Particle particle = new Particle(javaParticle.particle().id());
                                particle.add(Types.VAR_INT, javaBlockState); // block state
                                yield javaParticle.withParticle(particle);
                            } else {
                                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing block state: " + data);
                                wrapper.cancel();
                                yield javaParticle;
                            }
                        }
                        case FallingDust -> {
                            final Particle particle = new Particle(javaParticle.particle().id());
                            particle.add(Types.INT, (0xFF << 24) | data); // from color
                            particle.add(Types.INT, (0xFF << 24) | data); // to color
                            particle.add(Types.FLOAT, 1F); // scale
                            yield javaParticle.withParticle(particle);
                        }
                        case MobSpell, MobSpellAmbient, MobSpellInstantaneous -> {
                            final Particle particle = new Particle(javaParticle.particle().id());
                            particle.add(Types.INT, (0xFF << 24) | data); // color
                            yield javaParticle.withParticle(particle);
                        }
                        case EyeblossomOpen, EyeblossomClose -> {
                            final Particle particle = javaParticle.particle().copy();
                            particle.set(0, Types.DOUBLE, (double) position.x() + ThreadLocalRandom.current().nextFloat() - 0.5F); // target x
                            particle.set(1, Types.DOUBLE, (double) position.y() + ThreadLocalRandom.current().nextFloat() + 1.5F); // target y
                            particle.set(2, Types.DOUBLE, (double) position.z() + ThreadLocalRandom.current().nextFloat() - 0.5F); // target z
                            yield javaParticle.withParticle(particle);
                        }
                        default -> javaParticle;
                    });
                } else {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing level event particle mapping for " + particleType);
                    wrapper.cancel();
                }
                return;
            }

            final LevelEvent levelEvent = LevelEvent.getByValue(rawLevelEvent);
            if (levelEvent == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown LevelEvent: " + rawLevelEvent);
                wrapper.cancel();
                return;
            }
            if (levelEvent == LevelEvent.SoundOpenDoor
                    && wrapper.user().get(BlockInteractionSoundTracker.class).consumeLocallyPlayedDoorEvent(position)) {
                wrapper.cancel();
                return;
            }
            switch (levelEvent) {
                case ParticleSoundGuardianGhost -> {
                    PacketFactory.sendJavaGameEvent(wrapper.user(), GameEventType.GUARDIAN_ELDER_EFFECT, 1F);
                    wrapper.cancel();
                }
                case StartRaining -> {
                    PacketFactory.sendJavaGameEvent(wrapper.user(), GameEventType.START_RAINING, 0F);
                    PacketFactory.sendJavaGameEvent(wrapper.user(), GameEventType.RAIN_LEVEL_CHANGE, data / 65535F);
                    wrapper.cancel();
                }
                case StopRaining -> {
                    PacketFactory.sendJavaGameEvent(wrapper.user(), GameEventType.STOP_RAINING, 0F);
                    PacketFactory.sendJavaGameEvent(wrapper.user(), GameEventType.RAIN_LEVEL_CHANGE, 0F);
                    wrapper.cancel();
                }
                case StartThunderstorm -> {
                    PacketFactory.sendJavaGameEvent(wrapper.user(), GameEventType.START_RAINING, 0F);
                    PacketFactory.sendJavaGameEvent(wrapper.user(), GameEventType.THUNDER_LEVEL_CHANGE, data / 65535F);
                    wrapper.cancel();
                }
                case StopThunderstorm -> {
                    PacketFactory.sendJavaGameEvent(wrapper.user(), GameEventType.THUNDER_LEVEL_CHANGE, 0F);
                    wrapper.cancel();
                }
                case GlobalPause -> {
                    if (data != 0) {
                        ViaBedrock.getPlatform().getLogger().log(Level.SEVERE, "Server paused the game. This is not supported by ViaBedrock.");
                    }
                    wrapper.cancel();
                }
                case SimTimeStep -> {
                    ViaBedrock.getPlatform().getLogger().log(Level.SEVERE, "Server tick stepped the game. This is not supported by ViaBedrock.");
                    wrapper.cancel();
                }
                case SimTimeScale -> {
                    ViaBedrock.getPlatform().getLogger().log(Level.SEVERE, "Server sped up the game. This is not supported by ViaBedrock.");
                    wrapper.cancel();
                }
                case StartBlockCracking, UpdateBlockCracking -> {
                    wrapper.cancel();
                    wrapper.user().get(BreakingTracker.class).updateCrackingInfo(new Position3f(
                        MathUtil.floor(position.x()), MathUtil.floor(position.y()), MathUtil.floor(position.z())
                    ), data, levelEvent == LevelEvent.UpdateBlockCracking);
                }
                case StopBlockCracking -> {
                    wrapper.cancel();
                    wrapper.user().get(BreakingTracker.class).stopCracking(new Position3f(MathUtil.floor(position.x()), MathUtil.floor(position.y()), MathUtil.floor(position.z())));
                }
                case ParticlesCropEaten -> {
                    // The native client spawns block_destruct terrain particles of the eaten block: 18 at the block center.
                    wrapper.cancel();
                    final BlockPosition blockPosition = new BlockPosition(MathUtil.floor(position.x()), MathUtil.floor(position.y()), MathUtil.floor(position.z()));
                    sendTerrainParticles(wrapper.user(), data, new Position3f(blockPosition.x() + 0.5F, blockPosition.y() + 0.5F, blockPosition.z() + 0.5F), 18);
                }
                case JumpPrevented -> {
                    // One terrain particle of the supporting block at the event position. Its jump.prevent sound has no vanilla definition.
                    wrapper.cancel();
                    final int block = wrapper.user().get(ChunkTracker.class).getBlockState(jumpPreventedBlock(position));
                    sendTerrainParticles(wrapper.user(), block, position, 1);
                }
                case ParticleSmashAttackGroundDust -> {
                    final BlockPosition ground = new BlockPosition(MathUtil.floor(position.x()), MathUtil.floor(position.y()) - 1, MathUtil.floor(position.z()));
                    final ChunkTracker chunkTracker = wrapper.user().get(ChunkTracker.class);
                    if (chunkTracker.getBlockState(ground) == chunkTracker.bedrockAirId()) {
                        wrapper.cancel();
                        return;
                    }
                    wrapper.write(Types.INT, net.raphimc.viabedrock.protocol.data.enums.java.LevelEvent.PARTICLES_SMASH_ATTACK.getValue()); // event id
                    wrapper.write(Types.BLOCK_POSITION1_14, ground); // position
                    wrapper.write(Types.INT, SMASH_ATTACK_PARTICLE_POWER); // data
                    wrapper.write(Types.BOOLEAN, false); // global
                }
                case SoundPlayRecording, ParticleDeathSmoke, ParticlesPointCloud, AllPlayersSleeping -> wrapper.cancel(); // The native client ignores these events.
                default -> {
                    BedrockMappingData.LevelEventMapping levelEventMapping = BedrockProtocol.MAPPINGS.getBedrockToJavaLevelEvents().get(levelEvent);
                    if (levelEventMapping instanceof BedrockMappingData.JavaSoundLevelEvent javaSoundLevelEvent) {
                        if (data == 0) {
                            levelEventMapping = javaSoundLevelEvent.levelEvent();
                        } else {
                            levelEventMapping = javaSoundLevelEvent.sound();
                        }
                    }
                    if (levelEventMapping instanceof BedrockMappingData.JavaLevelEvent javaLevelEvent) {
                        final boolean duplicateBreakSound = levelEvent == LevelEvent.ParticlesDestroyBlock
                                && wrapper.user().get(BlockInteractionSoundTracker.class)
                                .isDuplicateBreakSound(position, data, BreakSoundSource.LEVEL_EVENT);
                        wrapper.write(Types.INT, duplicateBreakSound
                                ? net.raphimc.viabedrock.protocol.data.enums.java.LevelEvent.PARTICLES_DESTROY_BLOCK_NO_SOUND.getValue()
                                : javaLevelEvent.levelEvent().getValue()); // event id
                        wrapper.write(Types.BLOCK_POSITION1_14, new BlockPosition(MathUtil.floor(position.x()), MathUtil.floor(position.y()), MathUtil.floor(position.z()))); // position
                        wrapper.write(Types.INT, switch (levelEvent) {
                            case ParticlesShoot, ParticlesShootWhiteSmoke -> switch (data % 9) {
                                case 3, 0 -> Direction.WEST.ordinal();
                                case 4 -> Direction.UP.ordinal();
                                case 5, 8 -> Direction.EAST.ordinal();
                                case 7, 6 -> Direction.SOUTH.ordinal();
                                default /* 1, 2 */ -> Direction.NORTH.ordinal();
                            };
                            case ParticlesDestroyBlock, ParticlesDestroyBlockNoSound -> {
                                final int javaBlockState = wrapper.user().get(BlockStateRewriter.class).javaId(data);
                                if (javaBlockState != -1) {
                                    yield javaBlockState;
                                } else {
                                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing block state: " + data);
                                    wrapper.cancel();
                                    yield 0;
                                }
                            }
                            default -> javaLevelEvent.data() != null ? javaLevelEvent.data() : data;
                        }); // data
                        wrapper.write(Types.BOOLEAN, false); // global
                    } else if (levelEventMapping instanceof BedrockMappingData.JavaSound javaSound) {
                        wrapper.setPacketType(ClientboundPackets26_3.SOUND);
                        wrapper.write(Types.SOUND_EVENT, Holder.of(javaSound.id())); // sound id
                        wrapper.write(Types.VAR_INT, javaSound.category().ordinal()); // category
                        wrapper.write(Types.INT, (int) (position.x() * 8F)); // x
                        wrapper.write(Types.INT, (int) (position.y() * 8F)); // y
                        wrapper.write(Types.INT, (int) (position.z() * 8F)); // z
                        wrapper.write(Types.FLOAT, 1F); // volume
                        wrapper.write(Types.FLOAT, switch (levelEvent) {
                            case SoundClick, SoundClickFail, SoundOpenDoor, SoundFizz, SoundInfinityArrowPickup, SoundAmethystResonate -> {
                                yield data > 0 && data <= 256_000 ? (data / 1000F) : 1F;
                            }
                            default -> 1F;
                        }); // pitch
                        wrapper.write(Types.LONG, ThreadLocalRandom.current().nextLong()); // seed
                    } else if (levelEventMapping instanceof BedrockMappingData.JavaParticle javaParticle) {
                        wrapper.setPacketType(ClientboundPackets26_3.LEVEL_PARTICLES);
                        final Position3f particlePosition = switch (levelEvent) {
                            case ParticlesCrackBlockDown -> new Position3f(MathUtil.floor(position.x()) + 0.5F, MathUtil.floor(position.y()), MathUtil.floor(position.z()) + 0.5F);
                            case ParticlesCrackBlockUp -> new Position3f(MathUtil.floor(position.x()) + 0.5F, MathUtil.floor(position.y()) + 1F, MathUtil.floor(position.z()) + 0.5F);
                            case ParticlesCrackBlockNorth -> new Position3f(MathUtil.floor(position.x()) + 0.5F, MathUtil.floor(position.y()) + 0.5F, MathUtil.floor(position.z()));
                            case ParticlesCrackBlockSouth -> new Position3f(MathUtil.floor(position.x()) + 0.5F, MathUtil.floor(position.y()) + 0.5F, MathUtil.floor(position.z()) + 1F);
                            case ParticlesCrackBlockWest -> new Position3f(MathUtil.floor(position.x()), MathUtil.floor(position.y()) + 0.5F, MathUtil.floor(position.z()) + 0.5F);
                            case ParticlesCrackBlockEast -> new Position3f(MathUtil.floor(position.x()) + 1F, MathUtil.floor(position.y()) + 0.5F, MathUtil.floor(position.z()) + 0.5F);
                            default -> position;
                        };
                        final BedrockMappingData.JavaParticle particle = switch (levelEvent) {
                            case ParticlesCrit -> javaParticle.withCount(data);
                            case ParticlesCrackBlock, ParticlesCrackBlockDown, ParticlesCrackBlockUp, ParticlesCrackBlockNorth,
                                 ParticlesCrackBlockSouth, ParticlesCrackBlockWest, ParticlesCrackBlockEast -> {
                                final int javaBlockState = crackedBlockState(wrapper.user().get(BlockStateRewriter.class)::javaId, data);
                                if (javaBlockState != -1) {
                                    final Particle p = new Particle(javaParticle.particle().id());
                                    p.add(Types.VAR_INT, javaBlockState); // block state
                                    yield javaParticle.withParticle(p);
                                } else {
                                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing block state: " + data);
                                    wrapper.cancel();
                                    yield javaParticle;
                                }
                            }
                            default -> javaParticle;
                        };
                        PacketFactory.writeJavaLevelParticles(wrapper, particlePosition, particle);
                    } else if (levelEventMapping == null) {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing level event mapping for " + levelEvent);
                        wrapper.cancel();
                    } else {
                        throw new IllegalStateException("Unknown level event mapping type: " + levelEventMapping.getClass().getName());
                    }
                }
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.LEVEL_EVENT_GENERIC, ClientboundPackets26_3.LEVEL_PARTICLES, wrapper -> {
            final int rawLevelEvent = wrapper.read(BedrockTypes.VAR_INT); // event id
            final CompoundTag data = (CompoundTag) wrapper.read(BedrockTypes.COMPOUND_TAG_VALUE); // data

            final LevelEvent levelEvent = LevelEvent.getByValue(rawLevelEvent);
            if (levelEvent == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown LevelEvent: " + rawLevelEvent);
                wrapper.cancel();
                return;
            }
            switch (levelEvent) {
                case ParticlesTeleportTrail -> {
                    wrapper.cancel();
                    final Position3f startPosition = new Position3f(data.getFloat("Startx"), data.getFloat("Starty"), data.getFloat("Startz"));
                    final Position3f endPosition = new Position3f(data.getFloat("Endx"), data.getFloat("Endy"), data.getFloat("Endz"));
                    final float dirScale = data.getFloat("DirScale");
                    final float variationX = data.getFloat("Variationx");
                    final float variationY = data.getFloat("Variationy");
                    final int count = data.getInt("Count");
                    for (int i = 0; i < count; i++) {
                        final float progress = i / (count - 1F);
                        final Position3f position = new Position3f(
                            MathUtil.lerp(progress, startPosition.x(), endPosition.x()) + (ThreadLocalRandom.current().nextFloat() - 0.5F) * variationX * 2F,
                            MathUtil.lerp(progress, startPosition.y(), endPosition.y()) + (ThreadLocalRandom.current().nextFloat() - 0.5F) * variationY * 2F - 1F,
                            MathUtil.lerp(progress, startPosition.z(), endPosition.z()) + (ThreadLocalRandom.current().nextFloat() - 0.5F) * variationX * 2F
                        );
                        final BedrockMappingData.JavaParticle javaParticle = new BedrockMappingData.JavaParticle(
                            new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:portal")),
                            (ThreadLocalRandom.current().nextFloat() - 0.5F) * dirScale,
                            (ThreadLocalRandom.current().nextFloat() - 0.5F) * dirScale,
                            (ThreadLocalRandom.current().nextFloat() - 0.5F) * dirScale,
                            1F,
                            0
                        );
                        PacketFactory.sendJavaLevelParticles(wrapper.user(), position, javaParticle);
                    }
                }
                case ParticlesBlockExplosion -> {
                    wrapper.cancel();
                    // final Position3f originPosition = new Position3f(data.getFloat("originX"), data.getFloat("originY"), data.getFloat("originZ"));
                    // final float radius = data.getFloat("radius");
                    final int blockCount = data.getInt("size");
                    for (int i = 0; i < blockCount; i++) {
                        final Position3f position = new Position3f(data.getFloat("pos" + i + "x"), data.getFloat("pos" + i + "y"), data.getFloat("pos" + i + "z"));
                        final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:smoke"));
                        PacketFactory.sendJavaLevelParticles(wrapper.user(), position, new BedrockMappingData.JavaParticle(particle, 0F, 0F, 0F, 0F, 0));
                    }
                }
                case ParticlesVibrationSignal -> {
                    if (data.get("origin") instanceof CompoundTag origin && data.get("target") instanceof CompoundTag target && data.get("timeToLive") instanceof FloatTag timeToLive) {
                        final Position3f originPosition = new Position3f(origin.getFloat("x"), origin.getFloat("y"), origin.getFloat("z"));
                        final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:vibration"));
                        switch (target.getString("type", "")) {
                            case "vec3" -> {
                                final Position3f targetPosition = new Position3f(target.getFloat("x"), target.getFloat("y"), target.getFloat("z"));
                                particle.add(Types.VAR_INT, PositionSourceType.BLOCK.ordinal()); // destination type
                                particle.add(Types.BLOCK_POSITION1_14, new BlockPosition((int) targetPosition.x(), (int) targetPosition.y(), (int) targetPosition.z())); // destination block pos
                            }
                            case "actor" -> {
                                final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByUid(target.getLong("uniqueID"));
                                if (entity == null) {
                                    wrapper.cancel();
                                    return;
                                }
                                particle.add(Types.VAR_INT, PositionSourceType.ENTITY.ordinal()); // destination type
                                particle.add(Types.VAR_INT, entity.javaId()); // destination entity
                                particle.add(Types.FLOAT, 0F); // y offset
                            }
                            default -> {
                                wrapper.cancel();
                                return;
                            }
                        }
                        particle.add(Types.VAR_INT, (int) (timeToLive.asFloat() * 20F)); // arrival in ticks
                        PacketFactory.writeJavaLevelParticles(wrapper, originPosition, new BedrockMappingData.JavaParticle(particle, 0F, 0F, 0F, 0F, 0));
                    } else {
                        wrapper.cancel();
                    }
                }
                case ParticlesSculkShriek -> {
                    wrapper.cancel();
                    final Position3f position = new Position3f(data.getInt("originX") + 0.5F, data.getInt("originY") + 0.5F, data.getInt("originZ") + 0.5F);
                    for (int i = 0; i < 15; i++) {
                        final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:shriek"));
                        particle.add(Types.VAR_INT, i * 5); // delay
                        PacketFactory.sendJavaLevelParticles(wrapper.user(), position, new BedrockMappingData.JavaParticle(particle, 0F, 0F, 0F, 0F, 0));
                    }
                }
                case SculkCatalystBloom -> {
                    final Position3f position = new Position3f(data.getFloat("originX"), data.getFloat("originY"), data.getFloat("originZ"));
                    final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:sculk_soul"));
                    PacketFactory.writeJavaLevelParticles(wrapper, new Position3f(position.x() + 0.5F, position.y() + 1.15F, position.z() + 0.5F), new BedrockMappingData.JavaParticle(particle, 0F, 0F, 0F, 0F, 0));
                    final PacketWrapper sound = PacketWrapper.create(ClientboundPackets26_3.SOUND, wrapper.user());
                    sound.write(Types.SOUND_EVENT, Holder.of((int) BedrockProtocol.MAPPINGS.getJavaSounds().get("minecraft:block.sculk_catalyst.bloom"))); // sound id
                    sound.write(Types.VAR_INT, SoundSource.BLOCKS.ordinal()); // category
                    sound.write(Types.INT, (int) (position.x() * 8F)); // x
                    sound.write(Types.INT, (int) (position.y() * 8F)); // y
                    sound.write(Types.INT, (int) (position.z() * 8F)); // z
                    sound.write(Types.FLOAT, 2F); // volume
                    sound.write(Types.FLOAT, 0.6F + ThreadLocalRandom.current().nextFloat() * 0.4F); // pitch
                    sound.write(Types.LONG, ThreadLocalRandom.current().nextLong()); // seed
                    sound.send(BedrockProtocol.class);
                }
                case SculkCharge -> {
                    wrapper.setPacketType(ClientboundPackets26_3.LEVEL_EVENT);
                    wrapper.write(Types.INT, net.raphimc.viabedrock.protocol.data.enums.java.LevelEvent.PARTICLES_SCULK_CHARGE.getValue()); // event id
                    wrapper.write(Types.BLOCK_POSITION1_14, new BlockPosition(data.getInt("x"), data.getInt("y"), data.getInt("z"))); // position
                    wrapper.write(Types.INT, (data.getShort("charge") << 6) | (data.getShort("facing") & 0x3F)); // data
                    wrapper.write(Types.BOOLEAN, false); // global
                }
                case SculkChargePop -> {
                    final Position3f position = new Position3f(data.getInt("x") + 0.5F, data.getInt("y") + 0.5F, data.getInt("z") + 0.5F);
                    final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:sculk_charge_pop"));
                    PacketFactory.writeJavaLevelParticles(wrapper, position, new BedrockMappingData.JavaParticle(particle, 0F, 0F, 0F, 0.04F, 20));
                }
                case SonicExplosion -> {
                    final Position3f position = new Position3f(data.getFloat("x"), data.getFloat("y"), data.getFloat("z"));
                    final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:sonic_boom"));
                    PacketFactory.writeJavaLevelParticles(wrapper, position, new BedrockMappingData.JavaParticle(particle, 0F, 0F, 0F, 0F, 0));
                }
                case ParticlesPointCloud -> {
                    wrapper.cancel();
                    final ParticleType particleType = ParticleType.getByValue(data.getInt("particalType"));
                    final BedrockMappingData.JavaParticle javaParticle = particleType == null ? null : BedrockProtocol.MAPPINGS.getBedrockToJavaLevelEventParticles().get(particleType);
                    if (javaParticle == null) {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing point cloud particle mapping for " + data.getInt("particalType"));
                        return;
                    }
                    for (final PointCloudParticle point : pointCloudParticles(data)) {
                        // A zero count makes Java use the offsets as the particle's initial velocity.
                        PacketFactory.sendJavaLevelParticles(wrapper.user(), point.position(), new BedrockMappingData.JavaParticle(
                                javaParticle.particle(), point.direction().x(), point.direction().y(), point.direction().z(), 1F, 0));
                    }
                }
                case DustPlume -> {
                    final Position3f position = new Position3f(data.getFloat("x"), data.getFloat("y"), data.getFloat("z"));
                    final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:dust_plume"));
                    PacketFactory.writeJavaLevelParticles(wrapper, position, new BedrockMappingData.JavaParticle(particle, 0F, 0F, 0F, 0F, 7));
                }
                case QueueCustomMusic, PlayCustomMusic, StopCustomMusic, SetMusicVolume -> {
                    final CustomMusic.Command command = CustomMusic.Command.read(levelEvent, data);
                    String fallback = "";
                    if (command != null && command.track() != null) {
                        final BedrockMappingData.JavaSound javaSound = BedrockProtocol.MAPPINGS.getBedrockToJavaSounds().get(command.track().name());
                        if (javaSound != null) {
                            fallback = javaSound.identifier();
                        }
                    }
                    // Java has no queued, fading or looping music control. Only the native playback channel can play it.
                    if (command == null || !nativeSound(wrapper, new SoundPlaybackMessage.Music(command, fallback))) {
                        wrapper.cancel();
                    }
                }
                case SleepingPlayers -> {
                    // The native client only stores these counts for the in-bed screen's #wake_up_label_panel label
                    // and posts no message, so a death or a player joining shows nothing outside a bed.
                    final ClientPlayerEntity clientPlayer = wrapper.user().get(EntityTracker.class).getClientPlayer();
                    if (clientPlayer == null || !clientPlayer.entityFlags().contains(ActorFlags.SLEEPING)) {
                        wrapper.cancel();
                    } else {
                        wrapper.setPacketType(ClientboundPackets26_3.SYSTEM_CHAT);
                        final TextDefinitions textDefinitions = wrapper.user().get(ResourcePackStorage.class).getTexts();
                        final int sleepingPlayerCount = data.getInt("sleepingPlayerCount");
                        final int playerCount = data.getInt("overworldPlayerCount");
                        final String key = sleepingPlayersKey(sleepingPlayerCount, playerCount, data.getInt("ableToSleep") != 0);
                        final String message = key.equals("multiplayer.playersSleeping")
                                ? textDefinitions.translate(key, sleepingPlayerCount, playerCount) : textDefinitions.get(key);
                        wrapper.write(Types.TAG, TextUtil.stringToNbt(message)); // message
                        wrapper.write(Types.BOOLEAN, true); // overlay
                    }
                }
                case ParticleCreakingHeartTrail -> {
                    wrapper.cancel();
                    final Position3f creakingPosition = new Position3f(data.getFloat("CreakingX"), data.getFloat("CreakingY"), data.getFloat("CreakingZ"));
                    final Position3f heartPosition = new Position3f(data.getFloat("HeartX"), data.getFloat("HeartY"), data.getFloat("HeartZ"));
                    final int heartAmount = data.getInt("HeartAmount");
                    final int creakingAmount = data.getInt("CreakingAmount");

                    for (int i = 0; i < heartAmount; i++) {
                        final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:trail"));
                        particle.add(Types.DOUBLE, (double) heartPosition.x() + ThreadLocalRandom.current().nextFloat()); // target x
                        particle.add(Types.DOUBLE, (double) heartPosition.y() + ThreadLocalRandom.current().nextFloat()); // target y
                        particle.add(Types.DOUBLE, (double) heartPosition.z() + ThreadLocalRandom.current().nextFloat()); // target z
                        particle.add(Types.INT, 6250335); // color
                        particle.add(Types.VAR_INT, ThreadLocalRandom.current().nextInt(40) + 10); // duration
                        PacketFactory.sendJavaLevelParticles(wrapper.user(), creakingPosition, new BedrockMappingData.JavaParticle(particle, 0.5F, 1F, 0.5F, 0F, 1));
                    }
                    for (int i = 0; i < creakingAmount; i++) {
                        final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:trail"));
                        particle.add(Types.DOUBLE, (double) creakingPosition.x() + ThreadLocalRandom.current().nextFloat() * 2F); // target x
                        particle.add(Types.DOUBLE, (double) creakingPosition.y() + ThreadLocalRandom.current().nextFloat() * 2F); // target y
                        particle.add(Types.DOUBLE, (double) creakingPosition.z() + ThreadLocalRandom.current().nextFloat() * 2F); // target z
                        particle.add(Types.INT, 16545810); // color
                        particle.add(Types.VAR_INT, ThreadLocalRandom.current().nextInt(40) + 10); // duration
                        PacketFactory.sendJavaLevelParticles(wrapper.user(), heartPosition, new BedrockMappingData.JavaParticle(particle, 0.5F, 0.5F, 0.5F, 0F, 1));
                    }
                }
                default -> {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unhandled generic level event: " + levelEvent + " (" + data + ")");
                    wrapper.cancel();
                }
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.BLOCK_EVENT, ClientboundPackets26_3.BLOCK_EVENT, wrapper -> {
            final ChunkTracker chunkTracker = wrapper.user().get(ChunkTracker.class);
            final BlockStateRewriter blockStateRewriter = wrapper.user().get(BlockStateRewriter.class);
            final BlockPosition position = wrapper.passthroughAndMap(BedrockTypes.BLOCK_POSITION, Types.BLOCK_POSITION1_14); // position
            final int type = wrapper.read(BedrockTypes.VAR_INT); // event type
            final int data = wrapper.read(BedrockTypes.VAR_INT); // event data

            final int blockState = chunkTracker.getBlockState(position);
            final String tag = blockStateRewriter.tag(blockState);
            if (tag == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unhandled block event for " + blockState + ": " + type + " " + data);
                wrapper.cancel();
                return;
            }
            switch (tag) {
                case CustomBlockTags.CHEST, CustomBlockTags.TRAPPED_CHEST, CustomBlockTags.ENDER_CHEST, CustomBlockTags.SHULKER_BOX -> {
                    if (type == 1) { // open / close
                        wrapper.write(Types.UNSIGNED_BYTE, (short) type); // event type
                        wrapper.write(Types.UNSIGNED_BYTE, (short) MathUtil.clamp(data, 0, 255)); // event data
                    } else {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unhandled chest block event: " + type + " " + data);
                        wrapper.cancel();
                        return;
                    }
                }
                case CustomBlockTags.NOTE_BLOCK -> {
                    final NoteBlockInstrument noteBlockInstrument = NoteBlockInstrument.getByValue(type);
                    if (noteBlockInstrument != null) {
                        wrapper.write(Types.UNSIGNED_BYTE, (short) type); // event type
                        wrapper.write(Types.UNSIGNED_BYTE, (short) MathUtil.clamp(data, 0, 255)); // event data
                    } else {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unhandled note block block event: " + type + " " + data);
                        wrapper.cancel();
                        return;
                    }
                }
                case CustomBlockTags.MOB_SPAWNER -> {
                    if (type == 1) { // set spawn delay
                        wrapper.write(Types.UNSIGNED_BYTE, (short) type); // event type
                        wrapper.write(Types.UNSIGNED_BYTE, (short) MathUtil.clamp(data, 0, 255)); // event data
                    } else {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unhandled mob spawner block event: " + type + " " + data);
                        wrapper.cancel();
                        return;
                    }
                }
                case CustomBlockTags.END_GATEWAY -> {
                    if (type == 1) { // set cooldown
                        wrapper.write(Types.UNSIGNED_BYTE, (short) type); // event type
                        wrapper.write(Types.UNSIGNED_BYTE, (short) MathUtil.clamp(data, 0, 255)); // event data
                    } else {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unhandled end gateway block event: " + type + " " + data);
                        wrapper.cancel();
                        return;
                    }
                }
                default -> {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unhandled block event for " + blockState + ": " + type + " " + data);
                    wrapper.cancel();
                    return;
                }
            }
            wrapper.write(Types.VAR_INT, BedrockProtocol.MAPPINGS.getJavaBlocks().get(BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(blockStateRewriter.javaId(blockState)).namespacedIdentifier())); // block
        });
    }

    static int jukeboxSongId(final CompoundTag registry, final String song) {
        if (registry == null) {
            return -1;
        }
        final String key = Key.namespaced(song);
        int id = 0;
        for (String registeredSong : registry.keySet()) {
            if (registeredSong.equals(key)) {
                return id;
            }
            id++;
        }
        return -1;
    }

    static void writeJukeboxEvent(final PacketWrapper wrapper, final BlockPosition position, final int event, final int songId) {
        wrapper.write(Types.INT, event);
        wrapper.write(Types.BLOCK_POSITION1_14, position);
        wrapper.write(Types.INT, songId);
        wrapper.write(Types.BOOLEAN, false);
    }

    static void stopJukeboxSong(final UserConnection user, final BlockPosition position) {
        final PacketWrapper wrapper = PacketWrapper.create(ClientboundPackets26_3.LEVEL_EVENT, user);
        writeJukeboxEvent(wrapper, position, net.raphimc.viabedrock.protocol.data.enums.java.LevelEvent.SOUND_STOP_JUKEBOX_SONG.getValue(), 0);
        wrapper.scheduleSend(BedrockProtocol.class);
    }

    private static SoundDefinitions.ConfiguredSound tryFindSound(final UserConnection user, final String soundEvent, final int data, final String entityIdentifier, final boolean isBabyMob) {
        final Map<String, SoundDefinitions.ConfiguredSound> soundEvents = BedrockProtocol.MAPPINGS.getBedrockLevelSoundEvents().get(soundEvent);
        if (soundEvents == null) {
            return null;
        }
        SoundDefinitions.ConfiguredSound configuredSound = null;
        if (!entityIdentifier.isEmpty()) { // entity specific sound
            final String entityId = Key.namespaced(entityIdentifier);
            configuredSound = soundEvents.get(entityId);
            if (configuredSound == null && "minecraft:chicken".equals(entityId) && soundEvent.endsWith(".baby")) {
                final String adultEvent = soundEvent.substring(0, soundEvent.length() - ".baby".length());
                final Map<String, SoundDefinitions.ConfiguredSound> adultSounds = BedrockProtocol.MAPPINGS.getBedrockLevelSoundEvents().get(adultEvent);
                if (adultSounds != null && (configuredSound = adultSounds.get(entityId)) != null) {
                    return babyMobSound(adultEvent, entityId, configuredSound);
                }
            }
            if (isBabyMob && configuredSound != null) {
                configuredSound = babyMobSound(soundEvent, entityId, configuredSound);
            }
        }
        if (configuredSound == null && data != -1) { // block specific sound
            final BlockState blockState = user.get(BlockStateRewriter.class).blockState(data);
            if (blockState != null) {
                final String blockSound = BedrockProtocol.MAPPINGS.getBedrockBlockSounds().get(blockState.namespacedIdentifier());
                if (blockSound != null) {
                    configuredSound = soundEvents.get(blockSound);
                } else {
                    if (LEVEL_SOUND_DEBUG_LOG) {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing " + soundEvent + " sound for " + blockState.namespacedIdentifier());
                    }
                    configuredSound = soundEvents.get("stone");
                }
            } else {
                if (LEVEL_SOUND_DEBUG_LOG) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing block state (" + soundEvent + " level sound event): " + data);
                }
                configuredSound = soundEvents.get("stone");
            }
        }
        if (configuredSound == null) {
            configuredSound = soundEvents.get(null); // generic sound
        }
        return configuredSound;
    }

    private static boolean nativeSound(final PacketWrapper wrapper, final SoundPlaybackMessage message) {
        if (!wrapper.user().get(ChannelStorage.class).hasChannel(SoundPlaybackMessage.CHANNEL)) {
            return false;
        }
        wrapper.setPacketType(ClientboundPackets26_3.CUSTOM_PAYLOAD);
        wrapper.write(Types.STRING, SoundPlaybackMessage.CHANNEL);
        wrapper.write(SoundPlaybackMessage.TYPE, message);
        return true;
    }

    static void writePlaySound(final PacketWrapper wrapper, final PlaySound sound, final int soundId, final int category, final long seed) {
        wrapper.write(Types.SOUND_EVENT, Holder.of(soundId));
        wrapper.write(Types.VAR_INT, category);
        // Both protocols encode these fields in eighths of a block. Preserve the integers exactly.
        wrapper.write(Types.INT, sound.positionEighths().x());
        wrapper.write(Types.INT, sound.positionEighths().y());
        wrapper.write(Types.INT, sound.positionEighths().z());
        wrapper.write(Types.FLOAT, sound.volume());
        wrapper.write(Types.FLOAT, sound.pitch());
        wrapper.write(Types.LONG, seed);
    }

    private static SoundDefinitions.ConfiguredSound babyMobSound(final String soundEvent, final String entityIdentifier, final SoundDefinitions.ConfiguredSound sound) {
        if ("minecraft:chicken".equals(entityIdentifier)) {
            final String babyChickenSound = switch (soundEvent) {
                case "ambient" -> "mob.baby_chicken.ambient";
                case "death" -> "mob.baby_chicken.death";
                case "hurt" -> "mob.baby_chicken.hurt";
                case "step" -> "mob.baby_chicken.step";
                default -> null;
            };
            if (babyChickenSound != null) {
                return new SoundDefinitions.ConfiguredSound(babyChickenSound, sound.minVolume(), sound.maxVolume(), sound.minPitch(), sound.maxPitch());
            }
        }
        return new SoundDefinitions.ConfiguredSound(sound.sound(), sound.minVolume(), sound.maxVolume(), sound.minPitch() + 0.5F, sound.maxPitch() + 0.5F);
    }

    private WorldEffectPackets() {
    }

    /**
     * Servers send a punched block's runtime id with the punched face in the top byte, for example
     * {@code runtimeId | (face << 24)}. Hashed block ids use all 32 bits, so the full value is tried first.
     */
    static int crackedBlockState(final IntUnaryOperator javaId, final int data) {
        final int javaBlockState = javaId.applyAsInt(data);
        return javaBlockState != -1 ? javaBlockState : javaId.applyAsInt(data & 0xFFFFFF);
    }

    /**
     * The native client floors the event position and steps one block down when the position lies exactly on a block
     * boundary, so a player standing on a block uses that block.
     */
    static BlockPosition jumpPreventedBlock(final Position3f position) {
        final int y = MathUtil.floor(position.y());
        return new BlockPosition(MathUtil.floor(position.x()), y >= position.y() ? y - 1 : y, MathUtil.floor(position.z()));
    }

    /**
     * Reads the generic point cloud event like the native client: {@code p<i>x/y/z} positions and {@code d<i>x/y/z}
     * directions for {@code size} points. Missing values are zero.
     */
    static List<PointCloudParticle> pointCloudParticles(final CompoundTag data) {
        final int size = Math.max(0, data.getInt("size"));
        final List<PointCloudParticle> points = new ArrayList<>(Math.min(size, 1024));
        for (int i = 0; i < size; i++) {
            points.add(new PointCloudParticle(
                    new Position3f(data.getFloat("p" + i + "x"), data.getFloat("p" + i + "y"), data.getFloat("p" + i + "z")),
                    new Position3f(data.getFloat("d" + i + "x"), data.getFloat("d" + i + "y"), data.getFloat("d" + i + "z"))));
        }
        return points;
    }

    /**
     * Java block particles stand in for the native block_destruct terrain effect, which textures its particles from the
     * block. Air spawns nothing, like the native helper.
     */
    private static void sendTerrainParticles(final UserConnection user, final int bedrockBlockState, final Position3f position, final int count) {
        if (bedrockBlockState == user.get(ChunkTracker.class).bedrockAirId()) {
            return;
        }
        final int javaBlockState = user.get(BlockStateRewriter.class).javaId(bedrockBlockState);
        if (javaBlockState == -1) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing block state: " + bedrockBlockState);
            return;
        }
        final Particle particle = new Particle(BedrockProtocol.MAPPINGS.getJavaParticles().get("minecraft:block"));
        particle.add(Types.VAR_INT, javaBlockState); // block state
        // The native emitter spreads particles within a 0.5 block radius; Java samples Gaussian offsets instead.
        PacketFactory.sendJavaLevelParticles(user, position, new BedrockMappingData.JavaParticle(particle, 0.25F, 0.25F, 0.25F, 0F, count));
    }

    /** The in-bed label's text key, in the native order: a lone player or a full bed count skips the night first. */
    static String sleepingPlayersKey(final int sleepingPlayerCount, final int playerCount, final boolean ableToSleep) {
        if (playerCount < 2) {
            return "multiplayer.playersSkippingNight";
        }
        if (!ableToSleep) {
            return "multiplayer.playersSleepingNotPossible";
        }
        return sleepingPlayerCount >= playerCount ? "multiplayer.playersSkippingNight" : "multiplayer.playersSleeping";
    }

    record PointCloudParticle(Position3f position, Position3f direction) {
    }

}
