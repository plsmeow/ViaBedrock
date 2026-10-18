package net.raphimc.viabedrock.protocol.data.enums.bedrock;

import com.viaversion.viaversion.libs.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ActorFlagsMappingTest {

    @Test
    void molangMappingsCoverExactlyTheActorFlags() throws Exception {
        try (var stream = ActorFlagsMappingTest.class.getResourceAsStream(
                "/assets/viabedrock/data/bedrock/entity_flag_molang_query_mappings.json")) {
            assertNotNull(stream);
            final var mappings = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            final var flags = Arrays.stream(ActorFlags.values()).map(Enum::name).collect(Collectors.toSet());
            assertEquals(flags, mappings.keySet());
        }
    }

}
