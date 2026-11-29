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
package net.raphimc.viabedrock.protocol.rewriter;

import net.raphimc.viabedrock.api.model.CustomBlockOffset;
import net.raphimc.viabedrock.api.model.NativeBlockGeometry;
import net.raphimc.viabedrock.api.model.NativeBlockFriction;
import com.viaversion.nbt.tag.*;
import com.viaversion.viaversion.api.connection.StorableObject;
import com.viaversion.viaversion.libs.fastutil.ints.*;
import com.viaversion.viaversion.libs.fastutil.objects.Object2ObjectMap;
import com.viaversion.viaversion.libs.fastutil.objects.Object2ObjectOpenHashMap;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockStateSanitizer;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemDescriptor;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemDescriptors;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockItemStates;
import net.raphimc.viabedrock.api.chunk.blockstate.BuiltinBlockNames;
import net.raphimc.viabedrock.api.model.BedrockBlockState;
import net.raphimc.viabedrock.api.model.NativeBlockPrimaryGeometry;
import net.raphimc.viabedrock.api.model.BlockState;
import net.raphimc.viabedrock.api.chunk.blockstate.BlockRegistryNames;
import net.raphimc.viabedrock.api.chunk.blockstate.RuntimeBlockPalette;
import net.raphimc.viabedrock.api.chunk.blockstate.VanillaBlockStates;
import net.raphimc.viabedrock.api.model.CustomBlockVisual;
import net.raphimc.viabedrock.api.resourcepack.definition.CustomBlockDefinition;
import net.raphimc.viabedrock.api.util.BlockStateHasher;
import net.raphimc.viabedrock.api.util.HashedPaletteComparator;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.model.BlockProperties;
import net.raphimc.viabedrock.protocol.model.CustomBlockStates;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomBlockResourceRewriter;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomBlockModel;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomBlockVisualCache;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.CustomBlockTextures;
import net.raphimc.viabedrock.protocol.rewriter.resourcepack.NativeBlockCollision;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;

import java.util.*;
import java.util.logging.Level;
import java.util.stream.Collectors;

public class BlockStateRewriter implements StorableObject {

    private final Int2IntMap blockStateIdMappings = new Int2IntOpenHashMap(); // Bedrock -> Java
    private final Int2IntMap legacyBlockStateIdMappings = new Int2IntOpenHashMap(); // Bedrock -> Bedrock
    private final RuntimeBlockPalette palette;
    private final BlockItemDescriptors blockItemDescriptors;
    private final BlockItemStates blockItemStates;
    private final Set<BlockState> genericCustomStates = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<BlockState, NativeBlockGeometry> customBlockGeometry = new IdentityHashMap<>();
    private final Set<String> nativeVanillaBlocks;
    private final Map<BedrockBlockState, CompoundTag> customBlockComponents = new IdentityHashMap<>();
    private final Map<BedrockBlockState, Integer> customBlockItemOwners = new IdentityHashMap<>();
    private final Map<String, Integer> registeredBlockItemIds = new HashMap<>();
    private final Object2ObjectMap<String, IntSortedSet> validBlockStates = new Object2ObjectOpenHashMap<>(); // Bedrock -> Bedrock
    private final Int2ObjectMap<String> blockStateTags = new Int2ObjectOpenHashMap<>(); // Bedrock
    private final BlockStateSanitizer blockStateSanitizer;
    private final BlockRegistryNames registryNames;

    public BlockStateRewriter(final BlockProperties[] blockProperties, final boolean hashedRuntimeBlockIds, final ResourcePackStorage resourcePackStorage) {
        this.blockStateIdMappings.defaultReturnValue(-1);
        this.legacyBlockStateIdMappings.defaultReturnValue(-1);

        final List<BedrockBlockState> bedrockBlockStates = VanillaBlockStates.forServer(BedrockProtocol.MAPPINGS.getBedrockBlockStates(), blockProperties, BedrockProtocol.MAPPINGS.getBedrockDataDrivenBlocks());
        final Map<BlockState, Integer> javaBlockStates = BedrockProtocol.MAPPINGS.getJavaBlockStates();
        final Map<BlockState, BlockState> bedrockToJavaBlockStates = BedrockProtocol.MAPPINGS.getBedrockToJavaBlockStates();
        final Map<String, String> blockTags = BedrockProtocol.MAPPINGS.getBedrockCustomBlockTags();
        final Set<String> bedrockBlockIdentifiers = bedrockBlockStates.stream().map(BedrockBlockState::namespacedIdentifier).collect(Collectors.toSet());
        final Set<String> nativeBlockIdentifiers = BedrockProtocol.MAPPINGS.getBedrockBlockStates().stream()
                .map(BedrockBlockState::namespacedIdentifier).collect(Collectors.toSet());
        this.nativeVanillaBlocks = bedrockBlockIdentifiers.stream()
                .filter(identifier -> !BedrockProtocol.MAPPINGS.getBedrockDataDrivenBlocks().contains(identifier))
                .collect(Collectors.toUnmodifiableSet());
        final List<BedrockBlockState> customBlockStates = new ArrayList<>();
        final Map<BlockState, BlockItemDescriptor> customDescriptors = new IdentityHashMap<>();
        final Map<BlockState, Integer> customJavaStates = new HashMap<>();

        for (final BedrockBlockState state : bedrockBlockStates) {
            if (state.blockStateTag().get("block_id") instanceof IntTag id) {
                final int numericId = BlockItemDescriptor.numericItemId(id.asInt());
                final Integer previous = this.registeredBlockItemIds.putIfAbsent(state.namespacedIdentifier(), numericId);
                if (previous != null && previous != numericId) {
                    throw new IllegalStateException("Inconsistent registered block item identity: " + state.namespacedIdentifier());
                }
            }
        }

        final Map<String, BlockProperties> effectiveBlockProperties = new HashMap<>();
        for (BlockProperties blockProperty : blockProperties) {
            final String identifier = blockProperty.name().toLowerCase(Locale.ROOT);
            if (bedrockBlockIdentifiers.contains(identifier)) {
                continue; // Bedrock client does not allow overriding vanilla block states
            }

            if (!effectiveBlockProperties.containsKey(identifier)) {
                effectiveBlockProperties.put(identifier, blockProperty);
            }
        }

        for (Map.Entry<String, BlockProperties> blockProperty : effectiveBlockProperties.entrySet()) {
            if (blockProperty.getValue().legacyId() == null) { // Bedrock client ignores blocks without this tag
                continue;
            }
            if (!(blockProperty.getValue().properties().get("menu_category") instanceof CompoundTag)) { // Bedrock client crashes if this tag is missing
                throw new IllegalStateException("Missing menu_category tag for " + blockProperty.getKey());
            }

            this.registeredBlockItemIds.put(blockProperty.getKey(), BlockItemDescriptor.numericItemId(blockProperty.getValue().legacyId()));
            final boolean generic = !(blockProperty.getValue().properties().getCompoundTag("vanilla_block_data").get("block_archetype") instanceof CompoundTag);
            for (final CustomBlockStates.State state : CustomBlockStates.expandWithMetadata(blockProperty.getValue().properties())) {
                final CompoundTag blockStateTag = new CompoundTag();
                blockStateTag.putString("name", blockProperty.getKey());
                blockStateTag.put("states", state.properties());
                blockStateTag.putInt("network_id", BlockStateHasher.hash(blockStateTag));

                final BedrockBlockState blockState = BedrockBlockState.fromNbt(blockStateTag);
                customBlockStates.add(blockState);
                if (!nativeBlockIdentifiers.contains(blockProperty.getKey()) && NativeBlockCollision.usesBaseFactory(blockProperty.getValue().properties())) {
                    this.genericCustomStates.add(blockState);
                }
                this.customBlockItemOwners.put(blockState, BlockItemDescriptor.numericItemId(blockProperty.getValue().legacyId()));
                if (generic) {
                    customDescriptors.put(blockState, new BlockItemDescriptor(blockProperty.getValue().legacyId(), state.metadata()));
                }
            }
        }

        bedrockBlockStates.addAll(customBlockStates);
        this.blockItemDescriptors = new BlockItemDescriptors(bedrockBlockStates, customDescriptors);
        // Gameplay and visual consumers share one resolved snapshot, independent of Java pack loading.
        final Map<String, CustomBlockDefinition> compiledDefinitions = new HashMap<>();
        for (Map.Entry<String, BlockProperties> entry : effectiveBlockProperties.entrySet()) {
            try {
                compiledDefinitions.put(entry.getKey(), new CustomBlockDefinition(entry.getValue().properties()));
            } catch (final Exception e) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to compile custom block " + entry.getKey(), e);
            }
        }
        for (final BedrockBlockState state : customBlockStates) {
            final CustomBlockDefinition definition = compiledDefinitions.get(state.namespacedIdentifier());
            if (definition != null) {
                try {
                    final CompoundTag components = definition.resolve(state.blockStateTag().getCompoundTag("states"));
                    this.customBlockComponents.put(state, components);
                    if (this.genericCustomStates.contains(state)) {
                        this.customBlockGeometry.put(state, new NativeBlockGeometry(NativeBlockCollision.decode(components),
                                CustomBlockOffset.fromComponent(components.getCompoundTag("minecraft:random_offset"))));
                    }
                } catch (final Exception e) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to resolve custom block " + state.toBlockStateString(), e);
                }
            }
        }
        if (resourcePackStorage.isLoadedOnJavaClient()) {
            final CustomBlockVisualCache.Snapshot compiled = CustomBlockVisualCache.load(resourcePackStorage, blockProperties,
                    () -> this.compileCustomBlockVisuals(resourcePackStorage, customBlockStates));
            resourcePackStorage.setCustomBlockVisuals(compiled.visuals());
            resourcePackStorage.setCustomBlockStateMappings(compiled.mappings());
            for (final BedrockBlockState state : customBlockStates) {
                final Integer carrier = compiled.mappings().get(state.toBlockStateString());
                if (carrier != null) {
                    customJavaStates.put(state, carrier);
                }
            }
        }
        bedrockBlockStates.sort((a, b) -> HashedPaletteComparator.INSTANCE.compare(a.namespacedIdentifier(), b.namespacedIdentifier()));

        this.palette = new RuntimeBlockPalette(bedrockBlockStates, hashedRuntimeBlockIds);
        for (final RuntimeBlockPalette.Registration registration : this.palette.registrations()) {
            final BedrockBlockState bedrockBlockState = registration.state();
            final int bedrockId = registration.identifier();
            this.validBlockStates.computeIfAbsent(bedrockBlockState.namespacedIdentifier(), k -> new IntLinkedOpenHashSet()).add(bedrockId);

            if (blockTags.containsKey(bedrockBlockState.namespacedIdentifier())) {
                this.blockStateTags.put(bedrockId, blockTags.get(bedrockBlockState.namespacedIdentifier()));
            }

            final BlockState geyserJavaState = GeyserBuiltInBlocks.javaState(bedrockBlockState);
            if (bedrockToJavaBlockStates.containsKey(bedrockBlockState)) {
                final int javaId = javaBlockStates.get(bedrockToJavaBlockStates.get(bedrockBlockState));
                this.blockStateIdMappings.put(bedrockId, javaId);
            } else if (geyserJavaState != null && javaBlockStates.containsKey(geyserJavaState)) {
                this.blockStateIdMappings.put(bedrockId, javaBlockStates.get(geyserJavaState).intValue());
            } else if (customJavaStates.containsKey(bedrockBlockState)) {
                this.blockStateIdMappings.put(bedrockId, customJavaStates.get(bedrockBlockState).intValue());
            } else {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing bedrock -> java block state mapping: " + bedrockBlockState.toBlockStateString());
                final int javaId = javaBlockStates.get(bedrockToJavaBlockStates.get(BedrockBlockState.INFO_UPDATE));
                this.blockStateIdMappings.put(bedrockId, javaId);
            }
        }

        for (Int2ObjectMap.Entry<BedrockBlockState> entry : BedrockProtocol.MAPPINGS.getBedrockLegacyBlockStates().int2ObjectEntrySet()) {
            final int legacyId = entry.getIntKey() >> 6;
            final int legacyData = entry.getIntKey() & 63;
            if (legacyData > 15) {
                continue; // Dirty hack Mojang did in 1.12. Can be ignored safely as those values can't be used in chunk packets.
            }

            this.legacyBlockStateIdMappings.put(legacyId << 4 | legacyData & 15, this.palette.identifier(entry.getValue()));
        }

        this.blockStateSanitizer = new BlockStateSanitizer(bedrockBlockStates);
        this.registryNames = new BlockRegistryNames(this.validBlockStates.keySet());
        this.blockItemStates = new BlockItemStates(bedrockBlockStates, this.registryNames, this.blockItemDescriptors,
                BedrockProtocol.MAPPINGS.getBedrockLegacyBlocks(), BedrockProtocol.MAPPINGS.getBedrockLegacyBlockStates());
    }

    private CustomBlockVisualCache.Snapshot compileCustomBlockVisuals(final ResourcePackStorage storage, final List<BedrockBlockState> customBlockStates) {
        final List<Integer> carriers = CustomBlockResourceRewriter.availableStates();
        final Map<Integer, CustomBlockVisual> visuals = new LinkedHashMap<>();
        final Map<String, Integer> stateMappings = new LinkedHashMap<>();
        final Map<VisualKey, Integer> sharedVisuals = new HashMap<>();
        final CustomBlockModel.Compiler compiler = new CustomBlockModel.Compiler(storage, new CustomBlockTextures(storage));
        final List<BedrockBlockState> orderedCustomStates = customBlockStates.stream()
                .sorted(Comparator.comparing(BlockState::toBlockStateString)).toList();
        int exhaustedStates = 0;
        for (BedrockBlockState customState : orderedCustomStates) {
            try {
                final CompoundTag components = this.customBlockComponents.get(customState);
                if (components == null) {
                    continue;
                }
                // Continue checking shared visuals after capacity is reached.
                final int carrier = carriers.get(Math.min(visuals.size(), carriers.size() - 1));
                final CustomBlockVisual visual = compiler.compile(customState.toBlockStateString(), carrier, components);
                if (visual != null) {
                    final VisualKey key = new VisualKey(visual.textures(),
                            visual.modelJson().replace("viabedrock:block/custom/slot_" + carrier, "viabedrock:block/custom/slot"),
                            visual.renderMethod(), visual.collisionBoxes(), visual.selectionBoxes(), visual.occluding(), visual.lightEmission(), visual.lightDampening(), visual.randomOffset());
                    final Integer sharedCarrier = sharedVisuals.get(key);
                    if (sharedCarrier != null) {
                        stateMappings.put(customState.toBlockStateString(), sharedCarrier);
                    } else if (visuals.size() < carriers.size()) {
                        visuals.put(carrier, visual);
                        sharedVisuals.put(key, carrier);
                        stateMappings.put(customState.toBlockStateString(), carrier);
                    } else {
                        exhaustedStates++;
                    }
                }
            } catch (final Exception e) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to resolve custom block " + customState.toBlockStateString(), e);
            }
        }
        if (exhaustedStates != 0) {
            ViaBedrock.getPlatform().getLogger().warning("Custom block carrier capacity exhausted: " + exhaustedStates
                    + " states could not be assigned after filling " + carriers.size() + " carriers");
        }
        return new CustomBlockVisualCache.Snapshot(visuals, stateMappings);
    }

    /** Native coefficients are independent of visual compilation and Java carrier assignment. */
    public Float blockFriction(final int runtimeId) {
        final BlockState state = this.blockState(runtimeId);
        if (state == null) {
            return null;
        }
        if (this.nativeVanillaBlocks.contains(state.namespacedIdentifier())) {
            return NativeBlockFriction.vanilla(state.namespacedIdentifier());
        }
        final Float explicit = NativeBlockFriction.explicit(this.customBlockComponents.get(state));
        return explicit != null ? explicit : this.genericCustomStates.contains(state) ? 0.6F : null;
    }

    /** Return an isolated snapshot for this registered runtime-state owner. */
    public CompoundTag blockComponents(final int runtimeId) {
        final CompoundTag components = this.customBlockComponents.get(this.blockState(runtimeId));
        return components != null ? components.copy() : null;
    }

    /** Null preserves unresolved native classes; an empty geometry is a verified non-colliding state. */
    public NativeBlockGeometry blockGeometry(final int runtimeId) {
        final BlockState state = this.blockState(runtimeId);
        if (state != null) {
            final NativeBlockGeometry primary = NativeBlockPrimaryGeometry.forState(state);
            if (primary != null) {
                return primary;
            }
        }
        return this.customBlockGeometry.get(state);
    }

    public boolean isRestrictionGroup(final String identifier) {
        return this.registryNames.isRestrictionGroup(identifier);
    }

    public String registeredBlockIdentifier(final String identifier) {
        return this.registryNames.resolve(identifier);
    }

    /** Registered BlockLegacy ownership does not require an auxiliary converter for its archetype. */
    public Integer registeredBlockItemId(final String identifier) {
        final String registered = this.registryNames.resolve(identifier);
        return registered != null ? this.registeredBlockItemIds.get(registered) : null;
    }

    public Set<String> restrictionBlocks(final String[] identifiers) {
        return this.registryNames.restrictionBlocks(identifiers);
    }

    /** Java Block registry IDs of every state of a registered Bedrock block, including custom block carriers. */
    public IntSet javaBlockIds(final String bedrockBlockIdentifier) {
        final IntSortedSet states = this.validBlockStates.get(bedrockBlockIdentifier);
        if (states == null) {
            return IntSets.EMPTY_SET;
        }
        final IntSet blocks = new IntOpenHashSet();
        for (final int state : states) {
            final BlockState javaState = BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(this.javaId(state));
            final Integer javaBlock = javaState != null ? BedrockProtocol.MAPPINGS.getJavaBlocks().get(javaState.namespacedIdentifier()) : null;
            if (javaBlock != null) {
                blocks.add(javaBlock.intValue());
            }
        }
        return blocks;
    }

    public int bedrockId(final CompoundTag bedrockBlockStateTag) {
        final CompoundTag bedrockBlockStateTagClone = bedrockBlockStateTag.copy();
        try {
            BedrockProtocol.MAPPINGS.getBedrockBlockStateUpgrader().upgradeToLatest(bedrockBlockStateTagClone);
            this.blockStateSanitizer.sanitize(bedrockBlockStateTagClone);

            return this.bedrockId(BedrockBlockState.fromNbt(bedrockBlockStateTagClone));
        } catch (final Throwable e) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Error while rewriting block state tag: " + bedrockBlockStateTag, e);
            return this.bedrockId(BedrockBlockState.AIR);
        }
    }

    public int bedrockId(final BlockState bedrockBlockState) {
        return this.palette.identifier(bedrockBlockState);
    }

    public BlockState blockState(final int bedrockBlockStateId) {
        return this.palette.state(bedrockBlockStateId);
    }

    public BlockItemDescriptor blockItemRecipeDescriptor(final int runtimeId) {
        return this.blockItemDescriptors.resolve(this.palette.state(runtimeId));
    }

    /** Runtime ownership remains known even when an archetype's descriptor is unverified. */
    public Integer blockItemNumericId(final int runtimeId) {
        final BedrockBlockState state = this.palette.state(runtimeId);
        if (state == null) {
            return null;
        }
        return state.blockStateTag().get("block_id") instanceof IntTag id
                ? BlockItemDescriptor.numericItemId(id.asInt()) : this.customBlockItemOwners.get(state);
    }

    public BedrockBlockState blockItemState(final String identifier, final short metadata) {
        return this.blockItemStates.resolve(identifier, metadata);
    }

    /** Resolve the canonical block before selecting its compiled native name. Null metadata selects its default. */
    public String blockItemNameKey(final String identifier, final Short metadata) {
        final BedrockBlockState state = this.blockItemStates.resolve(identifier, metadata == null ? Short.MAX_VALUE : metadata);
        return state == null ? null : BuiltinBlockNames.get(state.namespacedIdentifier());
    }

    public BlockItemDescriptor blockItemRecipeDescriptor(final String identifier, final short metadata) {
        return this.blockItemDescriptors.resolve(this.blockItemStates.resolve(identifier, metadata));
    }

    public int registeredRuntimeId(final BedrockBlockState state) {
        return this.palette.registeredIdentifier(state);
    }

    public int bedrockId(final int legacyBlockStateId) {
        return this.legacyBlockStateIdMappings.get(legacyBlockStateId);
    }

    public int javaId(final int bedrockBlockStateId) {
        return this.blockStateIdMappings.get(bedrockBlockStateId);
    }

    /** Forward fluid-bearing states, preserving their mapped properties; -1 for nonfluid or unknown IDs. */
    public int fluidJavaId(final int bedrockBlockStateId) {
        final BlockState state = this.blockState(bedrockBlockStateId);
        if (state == null) {
            return -1;
        }
        return switch (state.namespacedIdentifier()) {
            case "minecraft:water", "minecraft:flowing_water", "minecraft:lava", "minecraft:flowing_lava", "minecraft:bubble_column" -> this.javaId(bedrockBlockStateId);
            default -> -1;
        };
    }

    public void disableCustomBlocks(final ResourcePackStorage storage) {
        final Set<Integer> carriers = storage.getCustomBlockVisuals().keySet();
        final int fallback = BedrockProtocol.MAPPINGS.getJavaBlockStates().get(
                BedrockProtocol.MAPPINGS.getBedrockToJavaBlockStates().get(BedrockBlockState.INFO_UPDATE));
        this.blockStateIdMappings.replaceAll((bedrockId, javaId) -> carriers.contains(javaId) ? fallback : javaId);
        storage.setCustomBlockVisuals(Map.of());
        storage.setCustomBlockStateMappings(Map.of());
    }

    public int waterlog(final int javaBlockStateId) {
        if (BedrockProtocol.MAPPINGS.getJavaPreWaterloggedBlockStates().contains(javaBlockStateId)) {
            return javaBlockStateId;
        }

        final BlockState waterlogged = BedrockProtocol.MAPPINGS.getJavaBlockStates().inverse().get(javaBlockStateId).withProperty("waterlogged", "true");
        return BedrockProtocol.MAPPINGS.getJavaBlockStates().getOrDefault(waterlogged, -1);
    }

    public IntSortedSet validBlockStates(final String bedrockBlockIdentifier) {
        return this.validBlockStates.get(bedrockBlockIdentifier);
    }

    public String tag(final int bedrockBlockStateId) {
        return this.blockStateTags.get(bedrockBlockStateId);
    }

    private record VisualKey(Map<String, String> textures, String model, String renderMethod, List<CustomBlockVisual.Box> collision,
                             List<CustomBlockVisual.Box> selection, boolean occluding, int emission, int dampening, CustomBlockOffset randomOffset) {
    }

}
