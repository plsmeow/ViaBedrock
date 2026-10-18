/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.raphimc.viabedrock.protocol.model;

import com.viaversion.viaversion.api.type.Type;
import io.netty.buffer.ByteBuf;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Protocol-2193 aim-assist commands, definitions, and actor-priority updates. */
public final class CameraAimAssistData {

    public static final int MAX_ENTRIES = 4096;
    public static final int MAX_TOTAL_ENTRIES = 65536;

    private CameraAimAssistData() {
    }

    private static <T> List<T> copy(final List<T> values) {
        if (values.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Too many aim-assist entries");
        }
        return List.copyOf(values);
    }

    private static List<String> names(final List<String> values) {
        final List<String> copy = copy(values);
        copy.forEach(CameraAimAssistData::name);
        return copy;
    }

    private static void name(final String value) {
        if (value == null || value.length() > 1024) {
            throw new IllegalArgumentException("Invalid aim-assist identifier");
        }
    }

    private static <T> void list(final ByteBuf b, final List<T> values, final BiConsumer<ByteBuf, T> writer) {
        BedrockTypes.UNSIGNED_VAR_INT.writePrimitive(b, values.size());
        values.forEach(value -> writer.accept(b, value));
    }

    private static <T> void optional(final ByteBuf b, final T value, final BiConsumer<ByteBuf, T> writer) {
        b.writeBoolean(value != null);
        if (value != null) {
            writer.accept(b, value);
        }
    }

    public record Command(String preset, float angleX, float angleY, float distance, int mode, int action, boolean debug) {
        public static final Type<Command> TYPE = new Type<>(Command.class) {
            @Override
            public Command read(final ByteBuf b) {
                return new Command(new Reader(b).string(), b.readFloatLE(), b.readFloatLE(), b.readFloatLE(),
                        b.readUnsignedByte(), b.readUnsignedByte(), b.readBoolean());
            }

            @Override
            public void write(final ByteBuf b, final Command value) {
                BedrockTypes.STRING.write(b, value.preset);
                b.writeFloatLE(value.angleX).writeFloatLE(value.angleY).writeFloatLE(value.distance);
                b.writeByte(value.mode).writeByte(value.action).writeBoolean(value.debug);
            }
        };

        public Command {
            name(preset);
            if (mode < 0 || mode > 255 || action < 0 || action > 255) {
                throw new IllegalArgumentException("Invalid aim-assist command enum");
            }
        }
    }

    public record Priority(String identifier, int value) {
        public Priority {
            name(identifier);
        }
    }

    public record ItemCategory(String item, String category) {
        public ItemCategory {
            name(item);
            name(category);
        }
    }

    public record Category(String name, List<Priority> entities, List<Priority> blocks, List<Priority> blockTags,
                           List<Priority> entityFamilies, Integer entityDefault, Integer blockDefault) {
        public Category {
            CameraAimAssistData.name(name);
            entities = copy(entities);
            blocks = copy(blocks);
            blockTags = copy(blockTags);
            entityFamilies = copy(entityFamilies);
        }
    }

    public record Preset(String name, List<String> blocks, List<String> entities, List<String> blockTags,
                         List<String> entityFamilies, List<String> liquidItems, List<ItemCategory> items,
                         String defaultCategory, String handCategory) {
        public Preset {
            CameraAimAssistData.name(name);
            blocks = names(blocks);
            entities = names(entities);
            blockTags = names(blockTags);
            entityFamilies = names(entityFamilies);
            liquidItems = names(liquidItems);
            items = copy(items);
            if (defaultCategory != null) {
                CameraAimAssistData.name(defaultCategory);
            }
            if (handCategory != null) {
                CameraAimAssistData.name(handCategory);
            }
        }
    }

    public record Definitions(List<Category> categories, List<Preset> presets, int operation) {
        public static final Type<Definitions> TYPE = new Type<>(Definitions.class) {
            @Override
            public Definitions read(final ByteBuf b) {
                final var reader = new Reader(b);
                return new Definitions(reader.list(reader::category), reader.list(reader::preset), b.readUnsignedByte());
            }

            @Override
            public void write(final ByteBuf b, final Definitions value) {
                list(b, value.categories, (out, category) -> {
                    BedrockTypes.STRING.write(out, category.name);
                    for (final var priorities : List.of(category.entities, category.blocks, category.blockTags, category.entityFamilies)) {
                        list(out, priorities, (v, priority) -> {
                            BedrockTypes.STRING.write(v, priority.identifier);
                            v.writeIntLE(priority.value);
                        });
                    }
                    optional(out, category.entityDefault, ByteBuf::writeIntLE);
                    optional(out, category.blockDefault, ByteBuf::writeIntLE);
                });
                list(b, value.presets, (out, preset) -> {
                    BedrockTypes.STRING.write(out, preset.name);
                    for (final var names : List.of(preset.blocks, preset.entities, preset.blockTags, preset.entityFamilies, preset.liquidItems)) {
                        list(out, names, BedrockTypes.STRING::write);
                    }
                    list(out, preset.items, (v, item) -> {
                        BedrockTypes.STRING.write(v, item.item);
                        BedrockTypes.STRING.write(v, item.category);
                    });
                    optional(out, preset.defaultCategory, BedrockTypes.STRING::write);
                    optional(out, preset.handCategory, BedrockTypes.STRING::write);
                });
                b.writeByte(value.operation);
            }
        };

        public Definitions {
            categories = copy(categories);
            presets = copy(presets);
            long entries = categories.size() + presets.size();
            for (final var category : categories) {
                entries += category.entities.size() + category.blocks.size() + category.blockTags.size() + category.entityFamilies.size();
            }
            for (final var preset : presets) {
                entries += preset.blocks.size() + preset.entities.size() + preset.blockTags.size() + preset.entityFamilies.size()
                        + preset.liquidItems.size() + preset.items.size();
            }
            if (entries > MAX_TOTAL_ENTRIES || operation < 0 || operation > 255) {
                throw new IllegalArgumentException("Aim-assist definition limits exceeded");
            }
        }
    }

    public record ActorPriority(int preset, int category, int actor, int priority) {
    }

    public record ActorPriorities(List<ActorPriority> entries) {
        public static final Type<ActorPriorities> TYPE = new Type<>(ActorPriorities.class) {
            @Override
            public ActorPriorities read(final ByteBuf b) {
                return new ActorPriorities(new Reader(b).list(() -> new ActorPriority(b.readIntLE(), b.readIntLE(), b.readIntLE(), b.readIntLE())));
            }

            @Override
            public void write(final ByteBuf b, final ActorPriorities value) {
                list(b, value.entries, (out, entry) -> out.writeIntLE(entry.preset).writeIntLE(entry.category).writeIntLE(entry.actor).writeIntLE(entry.priority));
            }
        };

        public ActorPriorities {
            entries = copy(entries);
        }
    }

    private static final class Reader {
        private final ByteBuf buffer;
        private int remaining = MAX_TOTAL_ENTRIES;

        private Reader(final ByteBuf buffer) {
            this.buffer = buffer;
        }

        private String string() {
            final int length = BedrockTypes.UNSIGNED_VAR_INT.readPrimitive(this.buffer);
            if (length < 0 || length > 4096 || length > this.buffer.readableBytes()) {
                throw new IllegalArgumentException("Invalid aim-assist string length");
            }
            final String value = this.buffer.readCharSequence(length, StandardCharsets.UTF_8).toString();
            name(value);
            return value;
        }

        private <T> List<T> list(final Supplier<T> reader) {
            final int count = BedrockTypes.UNSIGNED_VAR_INT.readPrimitive(this.buffer);
            if (count < 0 || count > MAX_ENTRIES || count > this.remaining) {
                throw new IllegalArgumentException("Too many aim-assist entries");
            }
            this.remaining -= count;
            final List<T> values = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                values.add(reader.get());
            }
            return values;
        }

        private List<Priority> priorities() {
            return this.list(() -> new Priority(this.string(), this.buffer.readIntLE()));
        }

        private Category category() {
            return new Category(this.string(), this.priorities(), this.priorities(), this.priorities(), this.priorities(),
                    this.buffer.readBoolean() ? this.buffer.readIntLE() : null, this.buffer.readBoolean() ? this.buffer.readIntLE() : null);
        }

        private Preset preset() {
            return new Preset(this.string(), this.list(this::string), this.list(this::string), this.list(this::string),
                    this.list(this::string), this.list(this::string), this.list(() -> new ItemCategory(this.string(), this.string())),
                    this.buffer.readBoolean() ? this.string() : null, this.buffer.readBoolean() ? this.string() : null);
        }

    }

}
