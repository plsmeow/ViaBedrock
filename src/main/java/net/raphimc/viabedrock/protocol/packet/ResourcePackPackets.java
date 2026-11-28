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
package net.raphimc.viabedrock.protocol.packet;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.protocols.v1_21_7to1_21_9.packet.ServerboundConfigurationPackets1_21_9;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundConfigurationPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import net.raphimc.viabedrock.api.resourcepack.BaseGameVersion;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.resourcepack.NativeResourcePayloadPack;
import net.raphimc.viabedrock.api.resourcepack.ResourcePack;
import net.raphimc.viabedrock.api.resourcepack.http.ConvertedResourcePackCache;
import java.io.IOException;
import net.raphimc.viabedrock.api.resourcepack.ui.NativeUiContext;
import net.raphimc.viabedrock.api.resourcepack.BedrockResourcePackPayloads;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.ProtocolConstants;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.PackType;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.ResourcePackResponse;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ResourcePackAction;
import net.raphimc.viabedrock.protocol.model.Experiment;
import net.raphimc.viabedrock.protocol.provider.ResourcePackProvider;
import net.raphimc.viabedrock.protocol.storage.ChannelStorage;
import net.raphimc.viabedrock.protocol.storage.JavaResourcePackRequest;
import net.raphimc.viabedrock.protocol.storage.NativeResourcePublication;
import net.raphimc.viabedrock.protocol.storage.ResourcePackDownloadTracker;
import net.raphimc.viabedrock.protocol.storage.ResourcePackLoadStateTracker;
import net.raphimc.viabedrock.protocol.storage.ResourcePackStorage;
import net.raphimc.viabedrock.protocol.storage.CustomBlockPackStorage;
import net.raphimc.viabedrock.protocol.storage.WorldPacketBuffer;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.net.MalformedURLException;
import java.nio.charset.StandardCharsets;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

public final class ResourcePackPackets {

    private ResourcePackPackets() {
    }

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.RESOURCE_PACKS_INFO, null, wrapper -> {
            wrapper.cancel();
            if (wrapper.user().has(ResourcePackLoadStateTracker.class) || wrapper.user().has(ResourcePackStorage.class)) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received RESOURCE_PACKS_INFO after resource pack negotiation was already started/finished");
                return;
            }
            wrapper.read(Types.BOOLEAN); // resource pack required
            wrapper.read(Types.BOOLEAN); // has addon packs
            wrapper.read(Types.BOOLEAN); // has scripts
            wrapper.read(Types.BOOLEAN); // force disable vibrant visuals
            wrapper.read(BedrockTypes.UUID); // world template uuid
            wrapper.read(BedrockTypes.STRING); // world template version
            final ResourcePackLoadStateTracker.Info[] infos = new ResourcePackLoadStateTracker.Info[wrapper.read(BedrockTypes.UNSIGNED_VAR_INT)]; // resource packs size
            for (int i = 0; i < infos.length; i++) {
                final UUID id = wrapper.read(BedrockTypes.UUID); // pack id
                final String version = wrapper.read(BedrockTypes.STRING); // pack version
                wrapper.read(BedrockTypes.UNSIGNED_LONG_LE); // pack size
                final byte[] contentKey = wrapper.read(BedrockTypes.BYTE_ARRAY); // content key
                wrapper.read(BedrockTypes.STRING); // selected subpack name (stack selection is authoritative)
                final String contentId = wrapper.read(BedrockTypes.STRING); // content identity
                wrapper.read(Types.BOOLEAN); // has scripts
                wrapper.read(Types.BOOLEAN); // is addon pack
                wrapper.read(Types.BOOLEAN); // is ray tracing capable
                URL cdnUrl = null;
                try {
                    final String cdnUrlString = wrapper.read(BedrockTypes.STRING); // cdn url
                    if (!cdnUrlString.isEmpty()) {
                        cdnUrl = new URL(cdnUrlString);
                    }
                } catch (final MalformedURLException ignored) {
                }
                infos[i] = new ResourcePackLoadStateTracker.Info(new ResourcePack.Key(id, version), contentKey, contentId, cdnUrl);
            }
            final UserConnection user = wrapper.user();
            final ResourcePackLoadStateTracker loadStateTracker = new ResourcePackLoadStateTracker(user, infos);
            user.put(loadStateTracker);

            if (shouldTranslate(user)) {
                loadStateTracker.loadRequestedResourcePacks().thenRun(() -> {
                    user.getChannel().eventLoop().execute(() -> {
                        if (!user.getChannel().isActive() || user.get(ResourcePackLoadStateTracker.class) != loadStateTracker || loadStateTracker.hasReceivedStack()) {
                            return;
                        }
                        final PacketWrapper response = PacketWrapper.create(ServerboundBedrockPackets.RESOURCE_PACK_CLIENT_RESPONSE, user);
                        ResourcePackClientResponse.write(response, ResourcePackResponse.DownloadingFinished);
                        response.sendToServer(BedrockProtocol.class);
                    });
                }).exceptionally(e -> {
                    user.getChannel().eventLoop().execute(() -> {
                        if (user.getChannel().isActive() && user.get(ResourcePackLoadStateTracker.class) == loadStateTracker
                                && !loadStateTracker.hasReceivedStack()) {
                            BedrockProtocol.kickForIllegalState(user, "One of the server resource packs failed to load. Try again later.", e);
                        }
                    });
                    return null;
                });
            } else {
                final PacketWrapper response = PacketWrapper.create(ServerboundBedrockPackets.RESOURCE_PACK_CLIENT_RESPONSE, wrapper.user());
                ResourcePackClientResponse.write(response, ResourcePackResponse.DownloadingFinished);
                response.sendToServer(BedrockProtocol.class);
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.RESOURCE_PACK_STACK, null, wrapper -> {
            wrapper.cancel();
            final UserConnection user = wrapper.user();
            final ResourcePackLoadStateTracker loadStateTracker = user.get(ResourcePackLoadStateTracker.class);
            if (loadStateTracker == null) {
                sendStackFinished(user);
                return;
            }

            wrapper.read(Types.BOOLEAN); // resource pack required
            final ResourcePack.Key[] keys = new ResourcePack.Key[wrapper.read(BedrockTypes.UNSIGNED_VAR_INT)]; // resource packs size
            final String[] subpackNames = new String[keys.length];
            for (int i = 0; i < keys.length; i++) {
                final UUID id = UUID.fromString(wrapper.read(BedrockTypes.STRING)); // id
                final String version = wrapper.read(BedrockTypes.STRING); // version
                subpackNames[i] = wrapper.read(BedrockTypes.STRING); // selected subpack name
                keys[i] = new ResourcePack.Key(id, version);
            }
            final var baseGameVersion = BaseGameVersion.parse(wrapper.read(BedrockTypes.STRING)); // base game version
            final Experiment[] experiments = wrapper.read(BedrockTypes.EXPERIMENT_ARRAY); // experiments
            wrapper.read(Types.BOOLEAN); // experiments previously toggled
            wrapper.read(Types.BOOLEAN); // include editor packs
            for (Experiment experiment : experiments) {
                if (experiment.enabled()) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "This server uses an experimental resource pack: " + experiment.name());
                }
            }

            if (loadStateTracker.hasReceivedStack()) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received duplicate RESOURCE_PACK_STACK");
                return;
            }
            loadStateTracker.markStackReceived(keys.length != 0);
            // STACK is authoritative. Optional INFO packs cannot hold up an empty selection.
            if (keys.length != 0 && shouldTranslate(user)) {
                loadStateTracker.loadedFuture().whenCompleteAsync((ignored, error) -> {
                    if (!user.getChannel().isActive() || user.get(ResourcePackLoadStateTracker.class) != loadStateTracker) {
                        return;
                    }
                    if (error != null) {
                        BedrockProtocol.kickForIllegalState(user, "One of the server resource packs failed to load. Try again later.", error);
                    } else {
                        try {
                            finishStack(user, loadStateTracker, keys, subpackNames, baseGameVersion);
                        } catch (final Throwable e) {
                            BedrockProtocol.kickForIllegalState(user, "Failed to prepare the server resource packs.", e);
                        }
                    }
                }, user.getChannel().eventLoop());
            } else {
                try {
                    finishStack(user, loadStateTracker, keys, subpackNames, baseGameVersion);
                } catch (final Throwable e) {
                    BedrockProtocol.kickForIllegalState(user, "Failed to prepare the server resource packs.", e);
                }
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.RESOURCE_PACK_DATA_INFO, null, wrapper -> {
            wrapper.cancel();
            final ResourcePackLoadStateTracker loadStateTracker = wrapper.user().get(ResourcePackLoadStateTracker.class);
            if (loadStateTracker == null || loadStateTracker.hasEmptyStack()) {
                return;
            }
            final String key = wrapper.read(BedrockTypes.STRING); // resource name
            final long chunkSize = wrapper.read(BedrockTypes.UNSIGNED_INT_LE); // chunk size
            wrapper.read(BedrockTypes.UNSIGNED_INT_LE); // number of chunks (Ignored by the Bedrock client)
            final long size = wrapper.read(BedrockTypes.UNSIGNED_LONG_LE); // file size
            final byte[] hash = wrapper.read(BedrockTypes.BYTE_ARRAY); // file hash
            final boolean premium = wrapper.read(Types.BOOLEAN); // is premium pack
            final PackType type = PackType.getByValue(wrapper.read(Types.UNSIGNED_BYTE), PackType.Invalid); // pack type

            final ResourcePackDownloadTracker.Download download = wrapper.user().get(ResourcePackDownloadTracker.class).add(key, size, chunkSize, hash, premium, type);
            for (long chunk = 0; chunk < download.receivedChunks().length; chunk++) {
                final PacketWrapper resourcePackChunkRequest = wrapper.create(ServerboundBedrockPackets.RESOURCE_PACK_CHUNK_REQUEST);
                resourcePackChunkRequest.write(BedrockTypes.STRING, key); // resource name
                resourcePackChunkRequest.write(BedrockTypes.UNSIGNED_INT_LE, chunk); // chunk
                resourcePackChunkRequest.sendToServer(BedrockProtocol.class);
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.RESOURCE_PACK_CHUNK_DATA, null, wrapper -> {
            wrapper.cancel();
            final ResourcePackLoadStateTracker loadStateTracker = wrapper.user().get(ResourcePackLoadStateTracker.class);
            if (loadStateTracker == null || loadStateTracker.hasEmptyStack()) {
                return;
            }
            final String key = wrapper.read(BedrockTypes.STRING); // resource name
            final long chunk = wrapper.read(BedrockTypes.UNSIGNED_INT_LE); // chunk id
            wrapper.read(BedrockTypes.UNSIGNED_LONG_LE); // byte offset
            final byte[] data = wrapper.read(BedrockTypes.BYTE_ARRAY); // chunk data

            final ResourcePackDownloadTracker downloadTracker = wrapper.user().get(ResourcePackDownloadTracker.class);
            final ResourcePackDownloadTracker.Download download = downloadTracker.get(key);
            if (download != null && !download.isComplete()) {
                ViaBedrock.getPlatform().getLogger().log(Level.INFO, "Downloading resource pack chunk " + chunk + "/" + download.chunkSize() + " for " + key);
                if (download.acceptDataChunk(chunk, data)) {
                    finishDownload(wrapper.user(), downloadTracker, key, download);
                }
            } else {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Received RESOURCE_PACK_CHUNK_DATA for unknown pack: " + key);
            }

        });

        protocol.registerServerboundTransition(ServerboundConfigurationPackets1_21_9.RESOURCE_PACK, ServerboundBedrockPackets.RESOURCE_PACK_CLIENT_RESPONSE, wrapper -> {
            final UUID id = wrapper.read(Types.UUID); // id
            final ResourcePackAction action = ResourcePackAction.values()[wrapper.read(Types.VAR_INT)]; // action
            final JavaResourcePackRequest request = wrapper.user().get(JavaResourcePackRequest.class);
            if (request == null || !id.equals(request.id()) || action == ResourcePackAction.DISCARDED) {
                // Removing a previous server's pack must not complete this server's negotiation.
                wrapper.cancel();
                return;
            }
            final CustomBlockPackStorage customBlocks = wrapper.user().get(CustomBlockPackStorage.class);
            if (customBlocks != null) {
                wrapper.cancel();
                switch (action) {
                    case SUCCESSFULLY_LOADED -> customBlocks.complete(id, true);
                    case FAILED_DOWNLOAD, FAILED_RELOAD, DECLINED, INVALID_URL -> customBlocks.complete(id, false);
                    case ACCEPTED, DOWNLOADED -> { }
                    default -> throw new IllegalStateException("Unhandled ResourcePackAction: " + action);
                }
                return;
            }
            final ResourcePackStorage packStorage = wrapper.user().get(ResourcePackStorage.class);
            if (packStorage != null && id.equals(packStorage.getCustomBlockPackId())) {
                wrapper.cancel();
                return;
            }
            if (action != ResourcePackAction.ACCEPTED && action != ResourcePackAction.DOWNLOADED) {
                // Native answers the pack stack once. A Java reload can report the same pack again, for example when
                // a later pack joins the stack, and the server disconnects on a duplicate stack response.
                wrapper.user().remove(JavaResourcePackRequest.class);
            }
            switch (action) {
                case SUCCESSFULLY_LOADED -> {
                    final ResourcePackStorage resourcePackStorage = wrapper.user().get(ResourcePackStorage.class);
                    if (resourcePackStorage != null) {
                        resourcePackStorage.setLoadedOnJavaClient();
                    }
                    ResourcePackClientResponse.write(wrapper, ResourcePackResponse.ResourcePackStackFinished);
                }
                case FAILED_DOWNLOAD, FAILED_RELOAD -> {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Client resource pack download/load failed");
                    ResourcePackClientResponse.write(wrapper, ResourcePackResponse.ResourcePackStackFinished);
                }
                case DECLINED, INVALID_URL -> {
                    ResourcePackClientResponse.write(wrapper, ResourcePackResponse.ResourcePackStackFinished);
                }
                case ACCEPTED, DOWNLOADED -> wrapper.cancel();
                default -> throw new IllegalStateException("Unhandled ResourcePackAction: " + action);
            }
        });
    }

    private static void finishDownload(final UserConnection user, final ResourcePackDownloadTracker downloadTracker,
                                       final String key, final ResourcePackDownloadTracker.Download download) {
        final ResourcePackLoadStateTracker loadStateTracker = user.get(ResourcePackLoadStateTracker.class);
        final Function<Supplier<ResourcePack>, CompletableFuture<ResourcePack>> preparation = ViaBedrock.getResourcePackServer() != null
                ? ViaBedrock.getResourcePackServer()::prepareDownload : loadStateTracker != null ? loadStateTracker::prepareDownload : null;
        if (preparation == null) {
            throw new IllegalStateException("Received resource pack data without a load tracker");
        }
        ResourcePackDownloadCompletion.finish(preparation, user.getChannel().eventLoop(),
                () -> user.getChannel().isActive() && user.get(ResourcePackDownloadTracker.class) == downloadTracker
                        && user.get(ResourcePackLoadStateTracker.class) == loadStateTracker,
                downloadTracker, key, download, resourcePack -> {
                    if (download.type() == PackType.Resources && loadStateTracker != null) {
                        loadStateTracker.addRemoteResourcePack(resourcePack);
                    }
                }, error -> failDownload(user, loadStateTracker, error));
    }

    private static void failDownload(final UserConnection user, final ResourcePackLoadStateTracker loadStateTracker, final Throwable error) {
        if (loadStateTracker != null) {
            if (loadStateTracker.hasEmptyStack()) {
                return;
            }
            loadStateTracker.failLoading(error);
        }
        BedrockProtocol.kickForIllegalState(user, "One of the server resource packs failed to load. Try again later.", error);
    }

    private static void finishStack(final UserConnection user, final ResourcePackLoadStateTracker loadStateTracker, final ResourcePack.Key[] keys, final String[] subpackNames, final BaseGameVersion baseGameVersion) {
        final Function<Supplier<ResourcePackStorage>, CompletableFuture<ResourcePackStorage>> preparation = ViaBedrock.getResourcePackServer() != null
                ? ViaBedrock.getResourcePackServer()::prepareStorage : loadStateTracker::prepareStack;
        ResourcePackPreparation.prepare(preparation, user.getChannel().eventLoop(),
                () -> user.getChannel().isActive() && user.get(ResourcePackLoadStateTracker.class) == loadStateTracker,
                () -> prepareStack(loadStateTracker, keys, subpackNames, baseGameVersion), (storage, error) -> {
                    if (error != null) {
                        BedrockProtocol.kickForIllegalState(user, "Failed to prepare the server resource packs.", error);
                        return;
                    }
                    user.remove(ResourcePackLoadStateTracker.class);
                    user.put(storage);
                    if (shouldTranslate(user)) {
                        // A converted-pack cache hit skips UI conversion. Prime its shared program on bounded workers
                        // before advertising the pack, so the first HUD packet cannot initialize it on the event loop.
                        ViaBedrock.getResourcePackServer().prepare(storage)
                                .thenCombine(ViaBedrock.getResourcePackServer().prepareResources(storage::getJsonUiProgram), (pack, ui) -> pack)
                                .whenCompleteAsync((pack, conversionError) -> {
                                    if (!user.getChannel().isActive() || user.get(ResourcePackStorage.class) != storage) {
                                        return;
                                    }
                                    if (conversionError != null) {
                                        BedrockProtocol.kickForIllegalState(user, "Failed to convert the server resource packs.", conversionError);
                                        return;
                                    }
                                    try {
                                        final UUID httpToken = UUID.randomUUID();
                                        ViaBedrock.getResourcePackServer().addConnection(httpToken, user, pack);
                                        sendJavaResourcePack(user, pack, httpToken, true);
                                        user.put(new NativeResourcePublication(storage));
                                        publishNativePayload(user);
                                    } catch (final Throwable publicationError) {
                                        BedrockProtocol.kickForIllegalState(user, "Failed to advertise the server resource packs.", publicationError);
                                    }
                                }, user.getChannel().eventLoop());
                    } else {
                        sendStackFinished(user);
                    }
                }, error -> BedrockProtocol.kickForIllegalState(user, "Failed to publish the server resource packs.", error));
    }

    private static ResourcePackStorage prepareStack(final ResourcePackLoadStateTracker loadStateTracker, final ResourcePack.Key[] keys, final String[] subpackNames, final BaseGameVersion baseGameVersion) {
        loadStateTracker.saveRemoteResourcePacks();
        loadStateTracker.loadUnrequestedResourcePacks(keys);
        final List<ResourcePack> resourcePacks = new ArrayList<>();
        for (int i = 0; i < keys.length; i++) {
            final ResourcePack.Key key = keys[i];
            final ResourcePack resourcePack = loadStateTracker.getResourcePack(key);
            if (resourcePack != null) {
                final ResourcePackLoadStateTracker.Info info = loadStateTracker.getRequest(key);
                final boolean encrypted = resourcePack.isContentEncrypted();
                if (!openForStack(resourcePack, info)) {
                    continue;
                }
                if (encrypted) {
                    try {
                        Via.getManager().getProviders().get(ResourcePackProvider.class).save(resourcePack, info != null ? info.cacheIdentity() : null);
                    } catch (final Throwable e) {
                        ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to save resource pack: " + resourcePack.key(), e);
                    }
                }
                // The Hive names every pack in this field although its packs declare no subpacks.
                if (resourcePack.hasSubpacks() && !resourcePack.hasSubpack(subpackNames[i])) {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Server selected unknown subpack '" + subpackNames[i] + "' in resource pack " + key + ". Using the root pack.");
                }
                resourcePacks.add(resourcePack.selectSubpack(subpackNames[i]));
            } else {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Missing resource pack: " + key);
            }
        }
        return new ResourcePackStorage(resourcePacks, loadStateTracker.loadBuiltinResourcePacks(baseGameVersion), baseGameVersion);
    }

    /**
     * Decrypts an encrypted pack in place. Native Bedrock reports a pack it cannot decrypt
     * ("There was a problem loading pack") and joins without it, so a missing or wrong key skips the pack.
     */
    static boolean openForStack(final ResourcePack resourcePack, final ResourcePackLoadStateTracker.Info info) {
        if (!resourcePack.isContentEncrypted()) {
            return true;
        }
        if (info == null || info.contentKey().length == 0) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Skipping encrypted resource pack without a content key: " + resourcePack.key());
            return false;
        }
        try {
            resourcePack.decryptContent(info.contentKey(), info.contentId());
            return true;
        } catch (final RuntimeException e) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Skipping resource pack that could not be decrypted: " + resourcePack.key(), e);
            return false;
        }
    }

    private static void sendStackFinished(final UserConnection user) {
        final PacketWrapper response = PacketWrapper.create(ServerboundBedrockPackets.RESOURCE_PACK_CLIENT_RESPONSE, user);
        ResourcePackClientResponse.write(response, ResourcePackResponse.ResourcePackStackFinished);
        response.scheduleSendToServer(BedrockProtocol.class);
    }

    /** A non-null held buffer keeps its packets ahead of world packets that arrive while Java loads the blocks. */
    public static void loadCustomBlocks(final UserConnection user, final WorldPacketBuffer held, final Consumer<Boolean> joined) {
        final WorldPacketBuffer buffered = held != null ? held : new WorldPacketBuffer();
        final CustomBlockPackStorage gate = new CustomBlockPackStorage(loaded -> {
            user.remove(CustomBlockPackStorage.class);
            user.remove(WorldPacketBuffer.class);
            joined.accept(loaded);
            buffered.drain(user);
        });
        user.put(gate);
        user.put(buffered);
        final ResourcePackStorage storage = user.get(ResourcePackStorage.class);
        ViaBedrock.getResourcePackServer().prepare(storage).whenComplete((pack, error) -> {
            user.getChannel().eventLoop().execute(() -> {
                // A supplement or failure must belong to the base stack that is still accepted.
                if (!user.getChannel().isActive() || user.get(CustomBlockPackStorage.class) != gate
                        || user.get(ResourcePackStorage.class) != storage) {
                    return;
                }
                if (error != null) {
                    BedrockProtocol.kickForIllegalState(user, "Failed to prepare custom block models.", error);
                    return;
                }
                gate.expect(pack.id());
                storage.setCustomBlockPackId(pack.id());
                final UUID token = UUID.randomUUID();
                ViaBedrock.getResourcePackServer().addConnection(token, user, pack);
                sendJavaResourcePack(user, pack, token, false);
            });
        });
        if (held != null) {
            // Pre-play packets resume now, as they would have without off-thread block preparation.
            held.release(user);
        }
    }

    /** The frontend UI program token for this pack, or null when it nests no accepted sources. */
    private static String uiContext(final ConvertedResourcePackCache.Pack pack) {
        try {
            final var index = ConvertedResourcePackCache.sourceIndex(pack);
            return index == null ? null : NativeUiContext.token(BedrockResourcePackPayloads.sourcesKey(index));
        } catch (final IOException | RuntimeException unreadable) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Could not identify the converted pack's UI sources", unreadable);
            return null;
        }
    }

    private static boolean shouldTranslate(final UserConnection user) {
        return ViaBedrock.getConfig().shouldTranslateResourcePacks() && user.getProtocolInfo().protocolVersion().newerThanOrEqualTo(ProtocolConstants.JAVA_VERSION);
    }

    /**
     * Registers the native resource channel. Fabric clients register their configuration channels only after the server
     * registered its own, and the registration also tells the client that this server sends the payload pack.
     */
    static void announceNativePayload(final UserConnection user) {
        final PacketWrapper register = PacketWrapper.create(ClientboundConfigurationPackets26_3.CUSTOM_PAYLOAD, user);
        register.write(Types.STRING, "minecraft:register");
        register.write(Types.REMAINING_BYTES, NativeResourcePayloadPack.CHANNEL.getBytes(StandardCharsets.UTF_8));
        register.send(BedrockProtocol.class);
    }

    /**
     * Pushes the original Bedrock packs as a second Java pack once the client registered the native resource channel.
     * Vanilla Java clients never receive it, so their converted pack stays small and under Java's download cap.
     */
    public static void publishNativePayload(final UserConnection user) {
        final NativeResourcePublication publication = user.get(NativeResourcePublication.class);
        if (publication == null || !user.get(ChannelStorage.class).hasChannel(NativeResourcePayloadPack.CHANNEL) || !publication.request()) {
            return;
        }
        final ResourcePackStorage storage = publication.storage();
        ViaBedrock.getResourcePackServer().prepareNativePayload(storage)
                // The payload pack indexes the native sources, so it identifies the frontend UI program off the event loop.
                .thenCompose(pack -> ViaBedrock.getResourcePackServer().prepareResources(() -> {
                    storage.setUiContextToken(uiContext(pack));
                    return pack;
                }))
                .whenCompleteAsync((pack, error) -> pushNativePayload(user, publication, pack, error), user.getChannel().eventLoop());
    }

    private static void pushNativePayload(final UserConnection user, final NativeResourcePublication publication,
                                          final ConvertedResourcePackCache.Pack pack, final Throwable error) {
        if (!user.getChannel().isActive() || user.get(NativeResourcePublication.class) != publication) {
            return;
        }
        if (error != null) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Failed to prepare the native resource payload", error);
            return;
        }
        final UUID httpToken = UUID.randomUUID();
        ViaBedrock.getResourcePackServer().addConnection(httpToken, user, pack);
        // Java decodes play IDs as soon as it receives FINISH_CONFIGURATION, before it acknowledges the switch.
        // Follow the state of the clientbound stream and write now, so no state change can come in between.
        final PacketWrapper resourcePack = PacketWrapper.create(user.getProtocolInfo().getServerState() == State.PLAY
                ? ClientboundPackets26_3.RESOURCE_PACK_PUSH : ClientboundConfigurationPackets26_3.RESOURCE_PACK_PUSH, user);
        resourcePack.write(Types.UUID, pack.id()); // id
        resourcePack.write(Types.STRING, ViaBedrock.getResourcePackServer().getUrl() + "?token=" + httpToken); // url
        resourcePack.write(Types.STRING, pack.sha1()); // hash
        resourcePack.write(Types.BOOLEAN, false); // required
        // Java shows this second pack in its own prompt. Without a message it looks like an unexplained server request.
        resourcePack.write(Types.OPTIONAL_TAG, TextUtil.stringToNbt(
                "\n§aThis pack holds the server's original Bedrock resources for native Bedrock rendering. "
                    + "If you decline, Bedrock screens, models, and sounds fall back to the Java conversion.")
        ); // prompt
        resourcePack.send(BedrockProtocol.class);
    }

    private static void sendJavaResourcePack(final UserConnection user, final ConvertedResourcePackCache.Pack pack, final UUID httpToken,
                                            final boolean replaceStack) {
        user.put(new JavaResourcePackRequest(pack.id()));
        if (replaceStack) {
            // A destination base replaces every pack from the previous server, including its block supplement.
            final PacketWrapper remove = PacketWrapper.create(ClientboundConfigurationPackets26_3.RESOURCE_PACK_POP, user);
            remove.write(Types.OPTIONAL_UUID, null);
            remove.scheduleSend(BedrockProtocol.class);
        }
        final PacketWrapper resourcePack = PacketWrapper.create(ClientboundConfigurationPackets26_3.RESOURCE_PACK_PUSH, user);
        resourcePack.write(Types.UUID, pack.id()); // id
        resourcePack.write(Types.STRING, ViaBedrock.getResourcePackServer().getUrl() + "?token=" + httpToken); // url
        resourcePack.write(Types.STRING, pack.sha1()); // hash of the exact ZIP served by the HTTP server
        resourcePack.write(Types.BOOLEAN, false); // required
        resourcePack.write(Types.OPTIONAL_TAG, TextUtil.stringToNbt(
                "\n§aThis server uses Bedrock resource packs. Apply their Java Edition conversion? "
                    + "If you decline, some textures and models may be missing.")
        ); // prompt
        resourcePack.scheduleSend(BedrockProtocol.class);
    }

}
