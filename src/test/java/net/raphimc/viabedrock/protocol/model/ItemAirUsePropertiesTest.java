package net.raphimc.viabedrock.protocol.model;

import com.viaversion.nbt.tag.CompoundTag;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ItemVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ItemAirUsePropertiesTest {

    @Test
    void dataDrivenReplacementDoesNotInheritTheLegacyPearlPredicate() {
        final var legacy = new ItemEntry("minecraft:ender_pearl", 1, false, ItemVersion.Legacy, null);
        final var component = new ItemEntry("minecraft:ender_pearl", 1, true, ItemVersion.DataDriven, null);
        assertTrue(ItemAirUseProperties.fromRegistration(legacy).retainsAirUse());
        assertFalse(ItemAirUseProperties.fromRegistration(component).retainsAirUse());
    }

    @Test
    void installedAirComponentsSurviveOmittedUpdatesAndIgnoreProjectileRenderingAlone() {
        final CompoundTag projectile = new CompoundTag();
        projectile.put("minecraft:projectile", new CompoundTag());
        assertFalse(ItemAirUseProperties.NONE.withComponentData(projectile, true).retainsAirUse());
        final CompoundTag components = new CompoundTag();
        components.put("minecraft:throwable", new CompoundTag());
        final var throwable = ItemAirUseProperties.NONE.withComponentData(components, true);
        assertTrue(throwable.withComponentData(new CompoundTag(), true).retainsAirUse());
        assertFalse(ItemAirUseProperties.NONE.withComponentData(components, false).retainsAirUse());
        final CompoundTag trigger = new CompoundTag();
        trigger.put("minecraft:legacy_trigger_on_use", new CompoundTag());
        assertTrue(ItemAirUseProperties.NONE.withComponentData(trigger, true).retainsAirUse());
    }

    @Test
    void shooterReleaseSurvivesOmittedUpdatesWithoutRetainingAirRepeats() {
        final CompoundTag shooter = new CompoundTag();
        shooter.put("minecraft:shooter", new CompoundTag());
        final var properties = ItemAirUseProperties.NONE.withComponentData(shooter, true);
        assertTrue(properties.releaseOnStop());
        assertTrue(properties.withComponentData(new CompoundTag(), true).releaseOnStop());
        assertFalse(properties.retainsAirUse());
        assertFalse(ItemAirUseProperties.NONE.withComponentData(shooter, false).releaseOnStop());
        final CompoundTag projectile = new CompoundTag();
        projectile.put("minecraft:projectile", new CompoundTag());
        assertFalse(ItemAirUseProperties.NONE.withComponentData(projectile, true).releaseOnStop());
        assertFalse(ItemAirUseProperties.legacyConstructor("minecraft:ender_pearl").releaseOnStop());
    }

}
