package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.minecraft.BlockPosition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandBlockSessionTest {

    @Test
    void commandWindowIdentityAndCloseStateLimitEdits() {
        final BlockPosition position = new BlockPosition(4, 75, 8);
        final CommandBlockSession session = new CommandBlockSession((byte) 7, position);
        assertTrue(session.matches((byte) 7));
        assertFalse(session.matches((byte) 8));
        assertTrue(session.canEdit(position));
        assertFalse(session.canEdit(new BlockPosition(5, 75, 8)));
        session.beginClose();
        assertFalse(session.canEdit(position));
        assertTrue(session.matches((byte) 7));
    }

}
