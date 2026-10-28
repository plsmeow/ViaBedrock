package net.raphimc.viabedrock.protocol.storage;

import com.viaversion.viaversion.api.connection.UserConnection;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.raphimc.viabedrock.api.model.ItemUsePrediction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

final class PlayerInputStorageTest {

    @Test
    void itemPredictionIsConsumedOnceAndCannotLeakBetweenSequences() {
        final PlayerInputStorage input = new PlayerInputStorage(mock(UserConnection.class));
        final ByteBuf payload = Unpooled.buffer();
        try {
            ItemUsePrediction.TYPE.write(payload, new ItemUsePrediction(7, false));
            input.recordItemUsePrediction(ItemUsePrediction.TYPE.read(payload));
            assertFalse(input.takeItemUsePrediction(7).consumed());
            assertNull(input.takeItemUsePrediction(7));
        } finally {
            payload.release();
        }
        input.recordItemUsePrediction(new ItemUsePrediction(8, true));
        assertNull(input.takeItemUsePrediction(9));
        assertNull(input.takeItemUsePrediction(8));
        input.recordItemUsePrediction(new ItemUsePrediction(0, true));
        assertTrue(input.takeItemUsePrediction(0).consumed());
        input.recordItemUsePrediction(new ItemUsePrediction(1, true));
        input.clearItemUsePrediction();
        assertNull(input.takeItemUsePrediction(1));
    }

}
