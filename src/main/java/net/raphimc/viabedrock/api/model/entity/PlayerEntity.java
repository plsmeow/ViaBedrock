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
package net.raphimc.viabedrock.api.model.entity;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.data.enums.java.PlayerTeamMethod;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.TeamCollisionRule;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.TeamVisibility;
import net.raphimc.viabedrock.protocol.data.generated.java.Attributes;
import net.raphimc.viabedrock.protocol.data.generated.java.EntityDataFields;
import net.raphimc.viabedrock.protocol.model.EntityAttribute;
import net.raphimc.viabedrock.protocol.model.PlayerAbilities;
import net.raphimc.viabedrock.protocol.storage.PlayerListStorage;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

public class PlayerEntity extends LivingEntity {

    protected PlayerAbilities abilities;

    private boolean crawling;

    public PlayerEntity(final UserConnection user, final long runtimeId, final int javaId, final UUID javaUuid, final PlayerAbilities abilities) {
        super(user, abilities.entityUniqueId(), runtimeId, "minecraft:player", javaId, javaUuid, EntityTypes26_3.PLAYER);

        this.abilities = abilities;
    }

    public final void createTeam() {
        final PacketWrapper setPlayerTeam = PacketWrapper.create(ClientboundPackets26_3.SET_PLAYER_TEAM, this.user);
        setPlayerTeam.write(Types.STRING, "vb_" + this.javaId); // team name
        setPlayerTeam.write(Types.BYTE, (byte) PlayerTeamMethod.ADD.ordinal()); // mode
        setPlayerTeam.write(Types.TAG, TextUtil.stringToNbt("vb_" + this.javaId)); // display name
        setPlayerTeam.write(Types.TAG, TextUtil.stringToNbt("")); // prefix
        setPlayerTeam.write(Types.TAG, TextUtil.stringToNbt("")); // suffix
        setPlayerTeam.write(Types.VAR_INT, TeamVisibility.ALWAYS.ordinal()); // name tag visibility
        setPlayerTeam.write(Types.VAR_INT, TeamCollisionRule.NEVER.ordinal()); // collision rule
        setPlayerTeam.write(Types.BOOL_OPTIONAL_VAR_INT, null); // color
        setPlayerTeam.write(Types.BYTE, (byte) 3); // flags
        setPlayerTeam.write(Types.STRING_ARRAY, new String[]{this.user.get(PlayerListStorage.class).getJavaProfileName(this.javaUuid)}); // players
        setPlayerTeam.send(BedrockProtocol.class);
    }

    public final void updateName(final String name) {
        if (!name.isEmpty() && !name.equals(this.name)) {
            this.setName(name);
            this.sendEntityData(List.of(this.javaNameData()));
            this.updateNameTag();
            this.sendNativeActorSnapshot();
        }
    }

    private void updateNameTag() {
        final EntityData metadata = this.entityData.get(ActorDataIds.NAME);
        final String displayName = metadata == null ? this.name : metadata.value();
        final String profileName = this.user.get(PlayerListStorage.class).getJavaProfileName(this.javaUuid);
        final int profileOffset = displayName.indexOf(profileName);
        final String prefix = profileOffset >= 0 ? displayName.substring(0, profileOffset) : "";
        final String suffix = profileOffset >= 0 ? displayName.substring(profileOffset + profileName.length()) : "";
        final PacketWrapper setPlayerTeam = PacketWrapper.create(ClientboundPackets26_3.SET_PLAYER_TEAM, this.user);
        setPlayerTeam.write(Types.STRING, "vb_" + this.javaId); // team name
        setPlayerTeam.write(Types.BYTE, (byte) PlayerTeamMethod.CHANGE.ordinal()); // mode
        setPlayerTeam.write(Types.TAG, TextUtil.stringToNbt("vb_" + this.javaId)); // display name
        setPlayerTeam.write(Types.TAG, TextUtil.stringToNbt(prefix, this.user)); // prefix
        setPlayerTeam.write(Types.TAG, TextUtil.stringToNbt(suffix, this.user)); // suffix
        setPlayerTeam.write(Types.VAR_INT, (displayName.isEmpty() ? TeamVisibility.NEVER : TeamVisibility.ALWAYS).ordinal()); // name tag visibility
        setPlayerTeam.write(Types.VAR_INT, TeamCollisionRule.NEVER.ordinal()); // collision rule
        setPlayerTeam.write(Types.BOOL_OPTIONAL_VAR_INT, null); // color
        setPlayerTeam.write(Types.BYTE, (byte) 3); // flags
        setPlayerTeam.send(BedrockProtocol.class);
    }

    public final EntityData javaNameData() {
        final EntityData metadata = this.entityData.get(ActorDataIds.NAME);
        final String name = metadata != null ? metadata.value() : this.name.isEmpty()
                ? this.user.get(PlayerListStorage.class).getJavaProfileName(this.javaUuid) : this.name;
        return new EntityData(this.getJavaEntityDataIndex(EntityDataFields.CUSTOM_NAME),
                VersionedTypes.V26_3.entityDataTypes.optionalComponentType, name.isEmpty() ? null : TextUtil.stringToNbt(name, this.user));
    }

    public final void sendInitialEntityData() {
        this.sendEntityData(List.of(
                new EntityData(this.getJavaEntityDataIndex(EntityDataFields.PLAYER_MODE_CUSTOMISATION), VersionedTypes.V26_3.entityDataTypes.byteType, (byte) 0xFF),
                this.javaNameData()
        ));
    }

    @Override
    public void remove() {
        super.remove();

        final PacketWrapper setPlayerTeam = PacketWrapper.create(ClientboundPackets26_3.SET_PLAYER_TEAM, this.user);
        setPlayerTeam.write(Types.STRING, "vb_" + this.javaId); // team name
        setPlayerTeam.write(Types.BYTE, (byte) PlayerTeamMethod.REMOVE.ordinal()); // mode
        setPlayerTeam.send(BedrockProtocol.class);

        if (!(this instanceof ClientPlayerEntity) && !this.user.get(PlayerListStorage.class).containsPlayer(this.javaUuid)) {
            final PacketWrapper removeProfile = PacketWrapper.create(ClientboundPackets26_3.PLAYER_INFO_REMOVE, this.user);
            removeProfile.write(Types.UUID_ARRAY, new UUID[]{this.javaUuid});
            removeProfile.send(BedrockProtocol.class);
        }
    }

    @Override
    public float eyeOffset() {
        return 1.62001F;
    }

    public PlayerAbilities abilities() {
        return this.abilities;
    }

    public void setAbilities(final PlayerAbilities abilities) {
        this.abilities = abilities;
    }

    @Override
    protected boolean translateEntityData(final ActorDataIds id, final EntityData entityData, final List<EntityData> javaEntityData) {
        final boolean translated = super.translateEntityData(id, entityData, javaEntityData);
        if (id == ActorDataIds.NAME) {
            this.updateNameTag();
        }
        return translated;
    }

    @Override
    protected void finishEntityDataUpdate(final List<EntityData> javaEntityData) {
        final var flags = this.entityFlags();
        final boolean crawling = flags.contains(ActorFlags.CRAWLING);
        final boolean nativeFlagsKnown = this.entityData.containsKey(ActorDataIds.RESERVED_0)
                || this.entityData.containsKey(ActorDataIds.RESERVED_092);
        if (!(this instanceof ClientPlayerEntity) && nativeFlagsKnown || crawling || this.crawling) {
            // Remote avatars do not derive their pose from Java's shared flags.
            // Java uses pose 3 for the short crawling body. Its swimming flag still
            // comes only from native SWIMMING, which controls different physics.
            final int pose = crawling || flags.contains(ActorFlags.SWIMMING) ? 3
                    : flags.contains(ActorFlags.GLIDING) ? 1
                    : flags.contains(ActorFlags.SLEEPING) ? 2
                    : flags.contains(ActorFlags.SNEAKING) ? 5 : 0;
            final int index = this.getJavaEntityDataIndex(EntityDataFields.POSE);
            javaEntityData.removeIf(data -> data.id() == index);
            javaEntityData.add(new EntityData(index, VersionedTypes.V26_3.entityDataTypes().poseType, pose));
        }
        this.crawling = crawling;
    }

    @Override
    protected boolean translateAttribute(final EntityAttribute attribute, final PacketWrapper javaAttributes, final AtomicInteger attributeCount, final List<EntityData> javaEntityData) {
        return switch (attribute.name()) {
            case "minecraft:absorption" -> {
                javaEntityData.add(new EntityData(this.getJavaEntityDataIndex(EntityDataFields.PLAYER_ABSORPTION), VersionedTypes.V26_3.entityDataTypes.floatType, attribute.computeClampedValue()));
                javaAttributes.write(Types.VAR_INT, BedrockProtocol.MAPPINGS.getJavaEntityAttributes().get(Attributes.MAX_ABSORPTION)); // attribute id
                javaAttributes.write(Types.DOUBLE, (double) attribute.computeMaxValue()); // base value
                javaAttributes.write(Types.VAR_INT, 0); // modifier count
                attributeCount.incrementAndGet();
                yield true;
            }
            case "minecraft:luck" -> {
                javaAttributes.write(Types.VAR_INT, BedrockProtocol.MAPPINGS.getJavaEntityAttributes().get(Attributes.LUCK)); // attribute id
                javaAttributes.write(Types.DOUBLE, (double) attribute.computeClampedValue()); // base value
                javaAttributes.write(Types.VAR_INT, 0); // modifier count
                attributeCount.incrementAndGet();
                yield true;
            }
            case "minecraft:player.hunger", "minecraft:player.saturation", "minecraft:player.experience", "minecraft:player.level", "minecraft:player.exhaustion" -> true; // Ignore for non client player entities
            default -> super.translateAttribute(attribute, javaAttributes, attributeCount, javaEntityData);
        };
    }

}
