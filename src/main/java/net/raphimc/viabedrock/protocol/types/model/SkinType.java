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
package net.raphimc.viabedrock.protocol.types.model;

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.persona_ArmSize_Type;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.persona_PieceType;
import net.raphimc.viabedrock.protocol.model.SkinData;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class SkinType extends Type<SkinData> {

    public SkinType() {
        super(SkinData.class);
    }

    @Override
    public SkinData read(final ByteBuf buffer) {
        final String skinId = BedrockTypes.STRING.read(buffer);
        final String skinResourcePatch = BedrockTypes.STRING.read(buffer);
        final BufferedImage skinData = BedrockTypes.IMAGE.read(buffer);

        final int animationCount = readCount(buffer, 15);
        final List<SkinData.AnimationData> animations = new ArrayList<>(animationCount);
        for (int i = 0; i < animationCount; i++) {
            final BufferedImage image = BedrockTypes.IMAGE.read(buffer);
            final int type = BedrockTypes.UNSIGNED_VAR_INT.read(buffer);
            final float frames = buffer.readFloatLE();
            final int expression = BedrockTypes.UNSIGNED_VAR_INT.read(buffer);
            animations.add(new SkinData.AnimationData(image, type, frames, expression));
        }

        final BufferedImage capeData = BedrockTypes.IMAGE.read(buffer);
        final String geometryData = BedrockTypes.STRING.read(buffer);
        final String geometryDataEngineVersion = BedrockTypes.STRING.read(buffer);
        final String animationData = BedrockTypes.STRING.read(buffer);
        final String capeId = BedrockTypes.STRING.read(buffer);
        final String fullSkinId = BedrockTypes.STRING.read(buffer);

        final String armSize = persona_ArmSize_Type.getByValue(buffer.readUnsignedByte()).name();
        final String skinColor = color(buffer.readIntLE());

        final int piecesLength = readCount(buffer, 23);
        final List<SkinData.PersonaPieceData> personaPieces = new ArrayList<>(piecesLength);
        for (int i = 0; i < piecesLength; i++) {
            final String id = BedrockTypes.STRING.read(buffer);
            final String type = persona_PieceType.getByValue(buffer.readIntLE()).name();
            final String packId = BedrockTypes.UUID.read(buffer).toString();
            final boolean defaultPiece = buffer.readBoolean();
            final String productId = BedrockTypes.STRING.read(buffer);
            personaPieces.add(new SkinData.PersonaPieceData(id, type, packId, defaultPiece, productId));
        }

        final int tintsLength = readCount(buffer, 17);
        final List<SkinData.PersonaPieceTintData> tintColors = new ArrayList<>(tintsLength);
        for (int i = 0; i < tintsLength; i++) {
            final String type = persona_PieceType.getByName(BedrockTypes.STRING.read(buffer)).name();
            final List<String> colors = new ArrayList<>(4);
            for (int i2 = 0; i2 < 4; i2++) {
                colors.add(color(buffer.readIntLE()));
            }
            tintColors.add(new SkinData.PersonaPieceTintData(type, colors));
        }

        final boolean premium = buffer.readBoolean();
        final boolean persona = buffer.readBoolean();
        final boolean capeOnClassic = buffer.readBoolean();
        final boolean primaryUser = buffer.readBoolean();
        final boolean overridingPlayerAppearance = buffer.readBoolean();

        final String trustedSkinFlag = BedrockTypes.STRING.read(buffer);
        final String profileHash = BedrockTypes.STRING.read(buffer);

        return new SkinData(skinId, skinResourcePatch, skinData, animations, capeData, geometryData, geometryDataEngineVersion, animationData, premium, persona, capeOnClassic, primaryUser, capeId, fullSkinId, armSize, skinColor, personaPieces, tintColors, overridingPlayerAppearance, trustedSkinFlag, profileHash);
    }

    @Override
    public void write(final ByteBuf buffer, final SkinData value) {
        BedrockTypes.STRING.write(buffer, value.skinId());
        BedrockTypes.STRING.write(buffer, value.skinResourcePatch());
        BedrockTypes.IMAGE.write(buffer, value.skinData());

        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, value.animations().size());
        for (SkinData.AnimationData animation : value.animations()) {
            BedrockTypes.IMAGE.write(buffer, animation.image());
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, animation.type());
            buffer.writeFloatLE(animation.frames());
            BedrockTypes.UNSIGNED_VAR_INT.write(buffer, animation.expression());
        }

        BedrockTypes.IMAGE.write(buffer, value.capeData());
        BedrockTypes.STRING.write(buffer, value.geometryData());
        BedrockTypes.STRING.write(buffer, value.geometryDataEngineVersion());
        BedrockTypes.STRING.write(buffer, value.animationData());
        BedrockTypes.STRING.write(buffer, value.capeId());
        BedrockTypes.STRING.write(buffer, value.fullSkinId());
        buffer.writeByte(persona_ArmSize_Type.getByName(value.armSize()).getValue());
        buffer.writeIntLE(parseColor(value.skinColor()));

        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, value.personaPieces().size());
        for (SkinData.PersonaPieceData piece : value.personaPieces()) {
            BedrockTypes.STRING.write(buffer, piece.id());
            buffer.writeIntLE(persona_PieceType.getByName(piece.type()).getValue());
            BedrockTypes.UUID.write(buffer, UUID.fromString(piece.packId()));
            buffer.writeBoolean(piece.defaultPiece());
            BedrockTypes.STRING.write(buffer, piece.productId());
        }

        BedrockTypes.UNSIGNED_VAR_INT.write(buffer, value.tintColors().size());
        for (SkinData.PersonaPieceTintData tint : value.tintColors()) {
            BedrockTypes.STRING.write(buffer, tint.type());
            if (tint.colors().size() != 4) {
                throw new IllegalArgumentException("Persona piece tint requires four colors");
            }
            for (String color : tint.colors()) {
                buffer.writeIntLE(parseColor(color));
            }
        }

        buffer.writeBoolean(value.premium());
        buffer.writeBoolean(value.persona());
        buffer.writeBoolean(value.capeOnClassic());
        buffer.writeBoolean(value.primaryUser());
        buffer.writeBoolean(value.overridingPlayerAppearance());
        BedrockTypes.STRING.write(buffer, value.trustedSkinFlag());
        BedrockTypes.STRING.write(buffer, value.profileHash());
    }

    private static int readCount(final ByteBuf buffer, final int minimumEntryBytes) {
        final int count = BedrockTypes.UNSIGNED_VAR_INT.read(buffer);
        if (count < 0 || count > buffer.readableBytes() / minimumEntryBytes) {
            throw new IllegalArgumentException("Skin entry count exceeds remaining data");
        }
        return count;
    }

    private static String color(final int value) {
        return String.format(Locale.ROOT, "#%08x", value);
    }

    private static int parseColor(final String value) {
        if (value == null || !value.matches("#[0-9a-fA-F]{1,8}")) {
            throw new IllegalArgumentException("Invalid skin color: " + value);
        }
        return (int) Long.parseUnsignedLong(value.substring(1), 16);
    }

}
