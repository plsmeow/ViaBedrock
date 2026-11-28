/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.rewriter;

import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.entities.EntityTypes26_3;
import com.viaversion.viaversion.api.minecraft.entitydata.EntityData;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorFlags;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Translates Bedrock metadata for one Java mob type with a minimal Java field layout. */
abstract class MobMetadataFixture {

    private final EntityTypes26_3 type;
    private final List<String> fields;
    private final Map<Field, Object> previousMappings = new HashMap<>();

    MobMetadataFixture(final EntityTypes26_3 type, final List<String> fields) {
        this.type = type;
        this.fields = fields;
    }

    @BeforeAll
    static void initializeTypes() throws Exception {
        Class.forName("com.viaversion.viaversion.api.minecraft.data.StructuredDataKey");
    }

    @BeforeEach
    void installMappings() throws Exception {
        this.replaceMapping("bedrockEntityDataTypes", Map.of());
        this.replaceMapping("javaEntityDataFields", Map.of(this.type, this.fields));
    }

    @AfterEach
    void restoreMappings() throws Exception {
        for (final var entry : this.previousMappings.entrySet()) {
            entry.getKey().set(BedrockProtocol.MAPPINGS, entry.getValue());
        }
    }

    Entity actor(final String nativeType) {
        return this.actor(nativeType, this.type);
    }

    Entity actor(final String nativeType, final EntityTypes26_3 javaType) {
        final UserConnection user = (UserConnection) Proxy.newProxyInstance(UserConnection.class.getClassLoader(),
                new Class<?>[]{UserConnection.class}, (proxy, method, args) -> {
                    if (method.getName().equals("get")) {
                        return null;
                    }
                    throw new AssertionError("Unexpected connection operation: " + method.getName());
                });
        return new Entity(user, 1, 2, nativeType, 3, null, javaType);
    }

    List<EntityData> update(final Entity actor, final EntityData... data) {
        final List<EntityData> result = new ArrayList<>();
        actor.updateEntityData(data, result);
        return result;
    }

    Object value(final List<EntityData> data, final String field) {
        return data.stream().filter(entry -> entry.id() == this.fields.indexOf(field)).reduce((first, second) -> second)
                .orElseThrow(() -> new AssertionError("Missing " + field)).value();
    }

    static EntityData flags(final ActorFlags... flags) {
        long mask = 1L << ActorFlags.HAS_GRAVITY.getValue();
        for (final ActorFlags flag : flags) {
            mask |= 1L << flag.getValue();
        }
        return new EntityData(ActorDataIds.RESERVED_0.getValue(), EntityDataTypesBedrock.LONG, mask);
    }

    private void replaceMapping(final String name, final Object value) throws Exception {
        final Field field = BedrockProtocol.MAPPINGS.getClass().getDeclaredField(name);
        field.setAccessible(true);
        this.previousMappings.put(field, field.get(BedrockProtocol.MAPPINGS));
        field.set(BedrockProtocol.MAPPINGS, value);
    }

}
