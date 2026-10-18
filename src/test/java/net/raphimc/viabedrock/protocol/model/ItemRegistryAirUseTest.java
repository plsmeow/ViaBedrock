package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ItemRegistryAirUseTest {

    @Test
    void nativeConstructorReplacementChangesAirContinuationWithoutFollowingTheName() {
        final var legacy = new ItemRegistry(new ItemEntry[] {
            new ItemEntry("minecraft:ender_pearl", 30010, false, ItemVersion.Legacy, null)});
        final var replaced = new ItemRegistry(new ItemEntry[] {
            new ItemEntry("minecraft:ender_pearl", 30010, true, ItemVersion.DataDriven, null)});
        assertTrue(legacy.airUseProperties(new BedrockItem(30010)).retainsAirUse());
        assertFalse(replaced.airUseProperties(new BedrockItem(30010)).retainsAirUse());
    }

    @Test
    void builtinThrowableComponentSurvivesEmptyDeclarationsButNotClassReplacement() {
        final var builtin = new ItemRegistry(new ItemEntry[0]);
        assertTrue(builtin.airUseProperties(builtin.definition("minecraft:snowball")).retainsAirUse());
        final var replaced = new ItemRegistry(new ItemEntry[] {
            new ItemEntry("minecraft:snowball", 30012, true, ItemVersion.DataDriven, null)});
        assertFalse(replaced.airUseProperties(new BedrockItem(30012)).retainsAirUse());
    }

    @Test
    void numericLookupUsesItsOwnDefinitionWhenNativeItemsShareAnId() {
        final CompoundTag components = new CompoundTag();
        components.put("minecraft:throwable", new CompoundTag());
        final CompoundTag data = new CompoundTag();
        data.put("components", components);
        final var registry = new ItemRegistry(new ItemEntry[] {
            new ItemEntry("test:custom_first", 30011, true, ItemVersion.DataDriven, data),
            new ItemEntry("test:custom_second", 30011, true, ItemVersion.DataDriven, null)});
        assertTrue(registry.airUseProperties(registry.definition("test:custom_first")).retainsAirUse());
        assertEquals("test:custom_second", registry.identifier(30011));
        assertFalse(registry.airUseProperties(new BedrockItem(30011)).retainsAirUse());
    }

}
