/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2026 RK_01/RaphiMC and contributors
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
package net.raphimc.viabedrock.protocol.packet;

import net.raphimc.viabedrock.api.io.NbtUtf8;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.content.InMemoryContent;
import net.raphimc.viabedrock.api.resourcepack.definition.TextDefinitions;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.MatchmakingState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

final class MatchmakingPacketsTest {

    @Test
    void stateToastsUseTheNativeKeysAndArguments() throws Exception {
        final TextDefinitions texts = texts();
        assertEquals("In queue: Bed Wars",
                MatchmakingPackets.message(MatchmakingState.Matchmaking, "Bed Wars", null, texts));
        assertEquals("Loading Bed Wars!",
                MatchmakingPackets.message(MatchmakingState.MatchFound, "Bed Wars", null, texts));
        assertEquals("The queue was canceled",
                MatchmakingPackets.message(MatchmakingState.Canceled, "Bed Wars", null, texts));
        assertEquals("You left the queue",
                MatchmakingPackets.message(MatchmakingState.Canceled, "Bed Wars", new MatchmakingPackets.Options("", true), texts));
        assertEquals("Alex canceled the queue",
                MatchmakingPackets.message(MatchmakingState.Canceled, "Bed Wars", new MatchmakingPackets.Options("Alex", false), texts));
        assertEquals("The party has left the queue",
                MatchmakingPackets.message(MatchmakingState.PlayerLeftParty, "Bed Wars", null, texts));
        assertEquals("You left the server, the queue is canceled",
                MatchmakingPackets.message(MatchmakingState.PlayerLeftServer, "Bed Wars", new MatchmakingPackets.Options("", true), texts));
        assertEquals("Alex left the server, the queue is canceled",
                MatchmakingPackets.message(MatchmakingState.PlayerLeftServer, "Bed Wars", new MatchmakingPackets.Options("Alex", false), texts));
        assertEquals("The queue was canceled",
                MatchmakingPackets.message(MatchmakingState.PlayerLeftServer, "Bed Wars", null, texts));
        assertEquals("The server shut down, the queue is canceled",
                MatchmakingPackets.message(MatchmakingState.ServerShutdown, "Bed Wars", null, texts));
        assertEquals("The queue timed out",
                MatchmakingPackets.message(MatchmakingState.TimedOut, "Bed Wars", null, texts));
        assertEquals("Rejoining the queue with your party",
                MatchmakingPackets.message(MatchmakingState.RequeueAsParty, "Bed Wars", null, texts));
        assertNull(MatchmakingPackets.message(MatchmakingState.Idle, "Bed Wars", null, texts));
    }

    private static TextDefinitions texts() throws Exception {
        return new TextDefinitions(List.of(pack(String.join("\n",
                "matchmaking.toast.inQueue=In queue: %s",
                "matchmaking.toast.loading=Loading %s!",
                "matchmaking.toast.canceled=The queue was canceled",
                "matchmaking.toast.queueCanceled=You left the queue",
                "matchmaking.toast.canceledByPlayer=%s canceled the queue",
                "matchmaking.toast.partyLeftQueue=The party has left the queue",
                "matchmaking.toast.localPlayerLeftServer=You left the server, the queue is canceled",
                "matchmaking.toast.playerLeftServer=%s left the server, the queue is canceled",
                "matchmaking.toast.serverShutdown=The server shut down, the queue is canceled",
                "matchmaking.toast.timedOut=The queue timed out",
                "matchmaking.toast.requeueAsParty=Rejoining the queue with your party"))));
    }

    private static ResourcePack pack(final String lang) throws Exception {
        final var content = new InMemoryContent();
        content.putString("manifest.json", "{\"format_version\":2,\"header\":{\"uuid\":\"" + UUID.randomUUID()
                + "\",\"version\":[1,0,0],\"name\":\"Matchmaking texts\"}}");
        content.put("texts/en_US.lang", NbtUtf8.encode(lang));
        return new ResourcePack(content);
    }

}
