package net.raphimc.viabedrock.api.util;

import com.viaversion.viaversion.api.minecraft.data.StructuredData;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataContainer;
import com.viaversion.viaversion.api.minecraft.data.StructuredDataKey;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.minecraft.item.StructuredItem;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaItemsTest {

    @Test
    void separateTranslationsOfTheSameDamagedToolAreTheSame() {
        final Item first = tool(12);
        final Item second = tool(12);
        assertNotEquals(first, second, "StructuredItem compares components by reference");
        assertTrue(JavaItems.same(Map.of(0, first), Map.of(0, second)));
    }

    @Test
    void componentAmountAndSlotChangesAreDifferent() {
        assertFalse(JavaItems.same(tool(12), tool(13)));
        final Item more = tool(12);
        more.setAmount(2);
        assertFalse(JavaItems.same(tool(12), more));
        assertFalse(JavaItems.same(Map.of(0, tool(12)), Map.of(1, tool(12))));
    }

    private static Item tool(final int damage) {
        return new StructuredItem(42, 1, new StructuredDataContainer(new StructuredData<?>[]{
                StructuredData.of(StructuredDataKey.DAMAGE, damage, 0)}));
    }

}
