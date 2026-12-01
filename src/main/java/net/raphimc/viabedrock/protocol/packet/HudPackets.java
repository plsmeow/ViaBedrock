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

import com.viaversion.nbt.tag.Tag;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.GameProfile;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandlers;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.util.Pair;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;
import net.lenni0451.mcstructs_bedrock.text.components.RootBedrockComponent;
import net.lenni0451.mcstructs_bedrock.text.serializer.BedrockComponentSerializer;
import net.lenni0451.mcstructs_bedrock.text.utils.BedrockTranslator;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.NativeBossBarTints;
import net.raphimc.viabedrock.api.model.NativeHudInputs;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import net.raphimc.viabedrock.protocol.model.Position3f;
import net.raphimc.viabedrock.protocol.model.PlaySound;
import net.raphimc.viabedrock.api.resourcepack.ui.HudToastUi;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.api.model.NativeHudMessage;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.model.entity.PlayerEntity;
import net.raphimc.viabedrock.api.model.scoreboard.ScoreboardEntry;
import net.raphimc.viabedrock.api.model.scoreboard.ScoreboardObjective;
import net.raphimc.viabedrock.api.resourcepack.ui.HudRootUi;
import net.raphimc.viabedrock.api.resourcepack.ui.ScoreboardUi;
import net.raphimc.viabedrock.api.resourcepack.ui.ServerFormUi;
import net.raphimc.viabedrock.api.resourcepack.ui.JsonUiProgram;
import net.raphimc.viabedrock.api.util.*;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.IdentityDefinition_Type;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.*;
import net.raphimc.viabedrock.protocol.data.enums.java.ObjectiveAction;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.BossEventOperationType;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.CustomChatCompletionsAction;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ObjectiveCriteriaRenderType;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.PlayerInfoUpdateAction;
import net.raphimc.viabedrock.protocol.model.SkinData;
import net.raphimc.viabedrock.protocol.provider.SkinProvider;
import net.raphimc.viabedrock.protocol.storage.*;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

public final class HudPackets {

    static void writeObjectivePresentation(final PacketWrapper wrapper, final String objectiveName,
                                           final ObjectiveAction action, final Tag displayName, final boolean hideNumbers) {
        wrapper.write(Types.STRING, objectiveName); // objective name
        wrapper.write(Types.BYTE, (byte) action.ordinal()); // mode
        wrapper.write(Types.TAG, displayName); // display name
        wrapper.write(Types.VAR_INT, ObjectiveCriteriaRenderType.INTEGER.ordinal()); // display mode
        wrapper.write(Types.BOOLEAN, hideNumbers); // has number format
        if (hideNumbers) {
            wrapper.write(Types.VAR_INT, 0); // blank number format (unit payload)
        }
    }

    static void sendNativeRoot(final UserConnection user) {
        updateBossBarPresentation(user);
        sendNativeRoot(user, false);
        sendNativeScoreboard(user);
    }

    /** The sidebar objective the HUD shows, or null when there is none or it has more rows than a HUD collection. */
    private static HudRootUi.Sidebar hudSidebar(final UserConnection user) {
        final ScoreboardTracker tracker = user.get(ScoreboardTracker.class);
        final ScoreboardObjective sidebar = tracker == null ? null : tracker.sidebar();
        if (sidebar == null) {
            return null;
        }
        final var rows = sidebar.sidebarRows();
        return rows.size() > ServerFormUi.MAX_BUTTONS ? null : new HudRootUi.Sidebar(tracker.sidebarTitle(), rows);
    }

    /** An accepted HUD can ignore the native sidebar control; Mineville presents its rows in its own panels instead. */
    static boolean hidesSidebar(final UserConnection user) {
        final ResourcePackStorage resources = user.get(ResourcePackStorage.class);
        return resources != null && resources.getJsonUiProgram().ignores("hud.root_panel/sidebar");
    }

    /** HUD decorations read the sidebar too, so a sidebar change refreshes the decoration root with the scoreboard. */
    public static void sidebarChanged(final UserConnection user) {
        sendNativeScoreboard(user);
        sendNativeRoot(user, true);
    }

    static void sendNativeScoreboard(final UserConnection user) {
        final int context = ResourcePackStorage.nativeUiContext(user, NativeHudInputs.CHANNEL);
        if (user.getProtocolInfo().getClientState() != State.PLAY || context == 0) {
            return;
        }
        final ScoreboardTracker tracker = user.get(ScoreboardTracker.class);
        final ScoreboardObjective sidebar = tracker == null ? null : tracker.sidebar();
        final var rows = sidebar == null ? List.<ScoreboardUi.Row>of() : sidebar.sidebarRows();
        final var scene = sidebar == null || rows.size() > ServerFormUi.MAX_BUTTONS ? null : new ScoreboardUi(tracker.sidebarTitle(), rows)
                .resolve(user.get(ResourcePackStorage.class).getJsonUiProgram());
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
        packet.write(Types.STRING, NativeHudInputs.CHANNEL);
        packet.write(NativeHudInputs.TYPE, scene == null ? NativeHudInputs.clear(context, NativeHudInputs.Kind.SCOREBOARD)
                : new NativeHudInputs(context, NativeHudInputs.Kind.SCOREBOARD, NativeHudInputs.scoreboard(tracker.sidebarTitle(), rows).toString(),
                true, NativeHudMessage.ANIMATION_LIFETIME));
        packet.send(BedrockProtocol.class);
    }

    private static void sendNativeRoot(final UserConnection user, final boolean onlyChanged) {
        final int context = ResourcePackStorage.nativeUiContext(user, NativeHudInputs.CHANNEL);
        if (user.getProtocolInfo().getClientState() != State.PLAY || context == 0) {
            return;
        }
        final NativeHudBossBars bossBars = user.get(NativeHudBossBars.class);
        final var bars = bossBars == null ? List.<NativeHudBossBars.Bar>of() : bossBars.bars();
        final NativeHudTitleState titles = user.get(NativeHudTitleState.class);
        final List<String> names = bars.stream().map(NativeHudBossBars.Bar::name).toList();
        final List<Float> progress = bars.stream().map(NativeHudBossBars.Bar::progress).toList();
        final String title = titles == null ? "" : titles.title();
        final String subtitle = titles == null ? "" : titles.subtitle();
        // The frontend resolves from the retained state this resolution starts from.
        final HudRootUi.Sidebar sidebar = hudSidebar(user);
        final var inputs = NativeHudInputs.root(names, progress, title, subtitle, titles == null ? null : titles.rootBindings(), sidebar);
        final var root = new HudRootUi(names, progress, title, subtitle, titles == null ? null : titles.rootBindings(), sidebar)
                .resolve(user.get(ResourcePackStorage.class).getJsonUiProgram());
        final String scene = root == null ? "" : root.toString();
        if (bossBars != null && !bossBars.retainRoot(scene) && onlyChanged) {
            return;
        }
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
        packet.write(Types.STRING, NativeHudInputs.CHANNEL);
        packet.write(NativeHudInputs.TYPE, root == null ? NativeHudInputs.clear(context, NativeHudInputs.Kind.ROOT)
                : new NativeHudInputs(context, NativeHudInputs.Kind.ROOT, inputs.toString(), true, NativeHudMessage.ANIMATION_LIFETIME));
        packet.send(BedrockProtocol.class);
    }

    /**
     * The Bedrock client answers each boss bar it adds or removes with PlayerAdded or PlayerRemoved for the same
     * actor. Servers can wait for these replies before finishing a load, and repeat the request until they arrive.
     * Native 1.26.60 replies echo the name, filtered name and percent and always carry BLUE and PROGRESS.
     */
    private static void acknowledgeBossEvent(final UserConnection user, final long bossEntityUniqueId, final BossEventUpdateType request,
                                     final String name, final String filteredName, final float healthPercent) {
        final PacketWrapper reply = PacketWrapper.create(ServerboundBedrockPackets.BOSS_EVENT, user);
        reply.write(BedrockTypes.VAR_LONG, bossEntityUniqueId); // boss entity unique id
        reply.write(Types.BYTE, (byte) (request == BossEventUpdateType.Add
                ? BossEventUpdateType.PlayerAdded : BossEventUpdateType.PlayerRemoved).getValue()); // update type
        reply.write(BedrockTypes.STRING, name); // boss name
        reply.write(BedrockTypes.STRING, filteredName); // filtered boss name
        reply.write(BedrockTypes.FLOAT_LE, healthPercent); // health percent
        reply.write(Types.BYTE, (byte) BossBarColor.BLUE.getValue()); // color
        reply.write(Types.BYTE, (byte) BossBarOverlay.PROGRESS.getValue()); // overlay
        reply.sendToServer(BedrockProtocol.class);
    }

    /**
     * Native boss bars are rows of the HUD's boss_bars collection. An accepted HUD can present a row through
     * its own controls and hide it from the native boss panel, so the Java bar follows that authored panel.
     */
    public static void presentBossBars(final UserConnection user) {
        updateBossBarPresentation(user);
        sendNativeRoot(user, true);
    }

    private static void updateBossBarPresentation(final UserConnection user) {
        final ResourcePackStorage resources = user.get(ResourcePackStorage.class);
        if (resources == null || !user.has(NativeHudBossBars.class)
                || user.getProtocolInfo().getClientState() != State.PLAY) {
            return;
        }
        final JsonUiProgram program = resources.getJsonUiProgram();
        final boolean nativeHudAvailable = ResourcePackStorage.nativeUiContext(user, NativeHudInputs.CHANNEL) != 0;
        final EntityTracker entityTracker = user.get(EntityTracker.class);
        for (final NativeHudBossBars.Change change : user.get(NativeHudBossBars.class)
                .present(nativeHudAvailable, names -> HudRootUi.bossBarVisibility(program, names))) {
            final Entity entity = entityTracker.getEntityByUid(change.bar().uniqueId());
            if (entity == null) {
                continue;
            }
            if (change.added()) {
                entity.setHasBossBar(true);
                sendJavaBossEvent(user, entity, BossEventOperationType.ADD, change.bar());
            } else if (change.removed()) {
                entity.setHasBossBar(false);
                sendJavaBossEvent(user, entity, BossEventOperationType.REMOVE, change.bar());
            } else {
                sendJavaBossEvent(user, entity, BossEventOperationType.UPDATE_NAME, change.bar());
            }
        }
        sendBossBarTints(user);
    }

    /**
     * The Java bar color closest to how the Bedrock client draws a boss bar color. Bedrock tints one gray bar with
     * the color's RGBA from the map built at 0x144b583f0: pink (0.953, 0.545, 0.667), blue, red, green, yellow,
     * purple (1, 0, 1), rebecca purple (0.4, 0.2, 0.6) and white, and draws an unknown color as purple. Bedrock's
     * purple is magenta, so it maps to Java's magenta pink bar; rebecca purple maps to Java's violet purple bar.
     */
    static int javaBossBarColor(final int bedrockColor) {
        final BossBarColor color = BossBarColor.getByValue(bedrockColor, BossBarColor.PURPLE);
        return switch (color) {
            case PINK, PURPLE -> 0;
            case BLUE -> 1;
            case RED -> 2;
            case GREEN -> 3;
            case YELLOW -> 4;
            case REBECCA_PURPLE -> 5;
            case WHITE -> 6;
        };
    }

    /** Sends the native tint of every bar Java shows, for clients that draw Bedrock's tinted gray bar. */
    private static void sendBossBarTints(final UserConnection user) {
        final ChannelStorage channels = user.get(ChannelStorage.class);
        final NativeHudBossBars bossBars = user.get(NativeHudBossBars.class);
        if (channels == null || bossBars == null || !channels.hasChannel(NativeBossBarTints.CHANNEL)
                || user.getProtocolInfo().getClientState() != State.PLAY) {
            return;
        }
        final EntityTracker entityTracker = user.get(EntityTracker.class);
        final List<NativeBossBarTints.Bar> tints = new ArrayList<>();
        for (final NativeHudBossBars.Bar bar : bossBars.bars()) {
            final Entity entity = entityTracker.getEntityByUid(bar.uniqueId());
            if (entity != null && entity.hasBossBar() && tints.size() < NativeBossBarTints.MAX_BARS) {
                tints.add(new NativeBossBarTints.Bar(entity.javaUuid(), nativeBossBarTint(bar.color())));
            }
        }
        final PacketWrapper packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
        packet.write(Types.STRING, NativeBossBarTints.CHANNEL);
        packet.write(NativeBossBarTints.TYPE, new NativeBossBarTints(tints));
        packet.send(BedrockProtocol.class);
    }

    /** The tint the Bedrock client multiplies its gray boss bar by, as 0xRRGGBB, from the color map at 0x144b583f0. */
    static int nativeBossBarTint(final int bedrockColor) {
        return switch (BossBarColor.getByValue(bedrockColor, BossBarColor.PURPLE)) {
            case PINK -> 0xF38BAA; // (0.9529412, 0.54509807, 0.6666667)
            case BLUE -> 0x0000FF;
            case RED -> 0xFF0000;
            case GREEN -> 0x00FF00;
            case YELLOW -> 0xFFFF00;
            case PURPLE -> 0xFF00FF;
            case REBECCA_PURPLE -> 0x663399; // (0.4, 0.2, 0.6)
            case WHITE -> 0xFFFFFF;
        };
    }

    private static void sendJavaBossEvent(final UserConnection user, final Entity entity, final BossEventOperationType operation,
                                          final NativeHudBossBars.Bar bar) {
        final PacketWrapper bossEvent = PacketWrapper.create(ClientboundPackets26_3.BOSS_EVENT, user);
        bossEvent.write(Types.UUID, entity.javaUuid()); // uuid
        bossEvent.write(Types.VAR_INT, operation.ordinal()); // operation
        switch (operation) {
            case ADD -> {
                bossEvent.write(Types.TAG, bossName(user, bar)); // name
                bossEvent.write(Types.FLOAT, bar.progress()); // progress
                bossEvent.write(Types.VAR_INT, javaBossBarColor(bar.color())); // color
                bossEvent.write(Types.VAR_INT, bar.overlay()); // overlay
                bossEvent.write(Types.UNSIGNED_BYTE, (short) 0); // flags
            }
            case UPDATE_PROGRESS -> bossEvent.write(Types.FLOAT, bar.progress()); // progress
            case UPDATE_NAME -> bossEvent.write(Types.TAG, bossName(user, bar)); // name
            case UPDATE_STYLE -> {
                bossEvent.write(Types.VAR_INT, javaBossBarColor(bar.color())); // color
                bossEvent.write(Types.VAR_INT, bar.overlay()); // overlay
            }
            default -> {
            }
        }
        bossEvent.send(BedrockProtocol.class);
    }

    private static Tag bossName(final UserConnection user, final NativeHudBossBars.Bar bar) {
        return TextUtil.stringToNbt(user.get(ResourcePackStorage.class).getTexts().translate(bar.name()));
    }

    /**
     * Shows a toast phase through the native HUD frontend. Showing a toast plays random.toast at full volume and pitch,
     * like the native toast manager's UI sound (0x140fa1710). A recipe toast plays random.toast_recipe_unlocking_in
     * instead, and random.toast_recipe_unlocking_out when it starts sliding out (0x140fa05d5). A toast whose popup
     * does not resolve is skipped.
     */
    public static void presentToast(final UserConnection user, final NativeToastQueue.Step step) {
        if (step == null) {
            return;
        }
        final int context = ResourcePackStorage.nativeUiContext(user, NativeHudInputs.CHANNEL);
        final var resources = user.get(ResourcePackStorage.class);
        final JsonObject inputs;
        final String sound;
        switch (step.toast()) {
            case NativeToastQueue.Toast toast -> {
                inputs = NativeHudInputs.toast(toast.title(), toast.content(), step.phase());
                sound = step.phase() == HudToastUi.Phase.IN ? "random.toast" : null;
            }
            case NativeToastQueue.RecipeUnlock recipes -> {
                final var texts = resources.getTexts();
                final String title = texts.translate("recipeToast.newUnlock.title");
                final String more = recipes.items().size() > NativeToastQueue.RecipeUnlock.SHOWN_ENTRIES
                        ? "+ " + (recipes.items().size() - NativeToastQueue.RecipeUnlock.SHOWN_ENTRIES)
                        + texts.translate("recipeToast.newUnlock.moreRecipes") : "";
                // The client measures the widest line with its font (0x140fa4b80). Character count stands in here.
                inputs = NativeHudInputs.recipeToast(recipes.moreRecipes() > 0 ? more : title,
                        more.length() > title.length() ? more : title, recipes.items().get(recipes.index()), step.phase());
                sound = step.update() ? null : step.phase() == HudToastUi.Phase.IN
                        ? "random.toast_recipe_unlocking_in" : "random.toast_recipe_unlocking_out";
            }
        }
        if (context == 0 || new NativeHudInputs(context, NativeHudInputs.Kind.TOAST, inputs.toString(), !step.update(), step.ticks())
                .resolve(resources.getJsonUiProgram()).scene().isEmpty()) {
            return;
        }
        final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
        payload.write(Types.STRING, NativeHudInputs.CHANNEL);
        payload.write(NativeHudInputs.TYPE, new NativeHudInputs(context, NativeHudInputs.Kind.TOAST, inputs.toString(), !step.update(), step.ticks()));
        payload.send(BedrockProtocol.class);
        final ClientPlayerEntity player = user.get(EntityTracker.class).getClientPlayer();
        if (sound != null && player != null) {
            final Position3f position = player.position();
            final PacketWrapper packet = PacketWrapper.create(ClientboundBedrockPackets.PLAY_SOUND, user);
            packet.write(PlaySound.TYPE, new PlaySound(sound, new BlockPosition((int) (position.x() * 8),
                    (int) (position.y() * 8), (int) (position.z() * 8)), 1F, 1F, 0, true, null, null));
            packet.send(BedrockProtocol.class, false);
        }
    }

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.TOAST_REQUEST, null, wrapper -> {
            wrapper.cancel();
            final String title = wrapper.read(BedrockTypes.STRING); // title
            final String content = wrapper.read(BedrockTypes.STRING); // content
            // Java has no packet for a custom toast, so only a native UI frontend can present one.
            if (ResourcePackStorage.nativeUiContext(wrapper.user(), NativeHudInputs.CHANNEL) == 0) {
                return;
            }
            presentToast(wrapper.user(), wrapper.user().get(NativeToastQueue.class).add(new NativeToastQueue.Toast(title, content)));
        });
        protocol.registerClientbound(ClientboundBedrockPackets.PLAYER_LIST, null, wrapper -> {
            final PlayerListStorage playerListStorage = wrapper.user().get(PlayerListStorage.class);
            final ScoreboardTracker scoreboardTracker = wrapper.user().get(ScoreboardTracker.class);
            final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);

            wrapper.cancel();

            final int size = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // size

            final List<GameProfile> profiles = new ArrayList<>();

            final List<UUID> uuidsToRemove = new ArrayList<>();
            final List<UUID> uuidsToUnlist = new ArrayList<>();
            final List<String> removeNames = new ArrayList<>();

            for (int i = 0; i < size; i++) {
                final PlayerListPacketType action = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT) == 1 ? PlayerListPacketType.Add : PlayerListPacketType.Remove; // action
                wrapper.read(Types.UNSIGNED_BYTE); // ordinal #blameMojang

                switch (action) {
                    case Add -> {
                        final UUID uuid = wrapper.read(BedrockTypes.UUID); // uuid
                        final long entityUniqueId = wrapper.read(BedrockTypes.VAR_LONG); // actorUniqueId
                        final String name = wrapper.read(BedrockTypes.STRING); // name
                        final String xuid = wrapper.read(BedrockTypes.STRING); // xuid
                        final String playFabId = wrapper.read(BedrockTypes.STRING); // skin PlayFab id
                        final String platformOnlineId = wrapper.read(BedrockTypes.STRING); // platform online id
                        final int deviceOs = wrapper.read(BedrockTypes.INT_LE); // device os
                        final SkinData skin = wrapper.read(BedrockTypes.SKIN); // skin
                        final boolean isTeacher = wrapper.read(Types.BOOLEAN); // is teacher
                        final boolean isHost = wrapper.read(Types.BOOLEAN); // is host
                        final boolean isSubClient = wrapper.read(Types.BOOLEAN); // is sub client
                        wrapper.read(BedrockTypes.INT_LE); // color (argb)

                        profiles.add(new GameProfile(name, uuid, new GameProfile.Property[]{
                            new GameProfile.Property("xuid", xuid),
                            new GameProfile.Property("playfab_id", playFabId),
                            new GameProfile.Property("platform_online_id", platformOnlineId),
                            new GameProfile.Property("device_os", String.valueOf(deviceOs)),
                            new GameProfile.Property("is_teacher", String.valueOf(isTeacher)),
                            new GameProfile.Property("is_host", String.valueOf(isHost)),
                            new GameProfile.Property("is_subclient", String.valueOf(isSubClient))
                        }));

                        final String cleanName = StringUtil.cleanPlayerName(name);
                        playerListStorage.getOrCreateJavaProfileName(uuid, cleanName);
                        final Pair<Long, String> previous = playerListStorage.addPlayer(uuid, entityUniqueId, name);
                        Via.getManager().getProviders().get(SkinProvider.class).setSkin(wrapper.user(), uuid, skin);
                        if (entityTracker != null && entityTracker.getEntityByUid(entityUniqueId) instanceof PlayerEntity player && player.javaUuid().equals(uuid)) {
                            player.updateName(cleanName);
                        }
                        if (previous != null && previous.key() != entityUniqueId) {
                            scoreboardTracker.updatePlayerEntries(wrapper.user(), previous.key());
                        }
                        scoreboardTracker.updatePlayerEntries(wrapper.user(), entityUniqueId);
                    }
                    case Remove -> {
                        final UUID uuid = wrapper.read(BedrockTypes.UUID); // uuid
                        final Pair<Long, String> entry = playerListStorage.removePlayer(uuid);
                        wrapper.user().get(PlayerWaypointTracker.class).remove(uuid);
                        if ((entityTracker != null && entityTracker.hasPlayer(uuid)) || uuid.equals(wrapper.user().getProtocolInfo().getUuid())) {
                            uuidsToUnlist.add(uuid);
                        } else {
                            uuidsToRemove.add(uuid);
                        }
                        if (entry != null) {
                            scoreboardTracker.updatePlayerEntries(wrapper.user(), entry.key());
                            removeNames.add(entry.value());
                        }
                    }
                    default -> throw new IllegalStateException("Unhandled PlayerListPacketType: " + action);
                }
            }

            if (!uuidsToRemove.isEmpty()) {
                final PacketWrapper infoRemovePacket = PacketWrapper.create(ClientboundPackets26_3.PLAYER_INFO_REMOVE, wrapper.user());
                infoRemovePacket.write(Types.UUID_ARRAY, uuidsToRemove.toArray(new UUID[0])); // uuids
                infoRemovePacket.send(BedrockProtocol.class);
            }
            if (!uuidsToUnlist.isEmpty()) {
                final PacketWrapper infoUpdatePacket = PacketWrapper.create(ClientboundPackets26_3.PLAYER_INFO_UPDATE, wrapper.user());
                infoUpdatePacket.write(Types.PROFILE_ACTIONS_ENUM1_21_4, BitSets.create(8, PlayerInfoUpdateAction.UPDATE_LISTED));
                infoUpdatePacket.write(Types.VAR_INT, uuidsToUnlist.size());
                for (UUID uuid : uuidsToUnlist) {
                    infoUpdatePacket.write(Types.UUID, uuid);
                    infoUpdatePacket.write(Types.BOOLEAN, false);
                }
                infoUpdatePacket.send(BedrockProtocol.class);
            }
            if (!removeNames.isEmpty()) {
                PacketFactory.sendJavaCustomChatCompletions(wrapper.user(), CustomChatCompletionsAction.REMOVE, removeNames.toArray(new String[0]));
            }

            if (!profiles.isEmpty()) {
                final PacketWrapper infoAddPacket = PacketWrapper.create(ClientboundPackets26_3.PLAYER_INFO_UPDATE, wrapper.user());
                infoAddPacket.write(Types.PROFILE_ACTIONS_ENUM1_21_4, BitSets.create(8, PlayerInfoUpdateAction.ADD_PLAYER, PlayerInfoUpdateAction.UPDATE_GAME_MODE, PlayerInfoUpdateAction.UPDATE_LISTED, PlayerInfoUpdateAction.UPDATE_DISPLAY_NAME)); // actions
                infoAddPacket.write(Types.VAR_INT, profiles.size()); // length
                for (GameProfile profile : profiles) {
                    infoAddPacket.write(Types.UUID, profile.id()); // uuid
                    infoAddPacket.write(Types.STRING, playerListStorage.getJavaProfileName(profile.id())); // username
                    infoAddPacket.write(Types.PROFILE_PROPERTY_ARRAY, profile.properties()); // properties
                    final var clientPlayer = wrapper.user().get(EntityTracker.class).getClientPlayer();
                    infoAddPacket.write(Types.VAR_INT, (profile.id().equals(clientPlayer.javaUuid()) ? clientPlayer.javaGameMode()
                            : playerListStorage.getJavaGameMode(profile.id(), wrapper.user().get(GameSessionStorage.class).getLevelGameType())).ordinal()); // game mode
                    infoAddPacket.write(Types.BOOLEAN, true); // listed
                    infoAddPacket.write(Types.OPTIONAL_TAG, TextUtil.stringToNbt(profile.name())); // display name
                }
                infoAddPacket.send(BedrockProtocol.class);

                final List<String> names = new ArrayList<>();
                for (GameProfile profile : profiles) {
                    names.add(profile.name());
                }

                PacketFactory.sendJavaCustomChatCompletions(wrapper.user(), CustomChatCompletionsAction.ADD, names.toArray(new String[0]));
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.SET_TITLE, null, wrapper -> {
            final int rawType = wrapper.read(BedrockTypes.VAR_INT); // type
            final SetTitlePacket_TitleType type = SetTitlePacket_TitleType.getByValue(rawType);
            if (type == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown SetTitlePacketPayload_TitleType: " + rawType);
                wrapper.cancel();
                return;
            }
            String text = wrapper.read(BedrockTypes.STRING); // text
            final int fadeInTicks = wrapper.read(BedrockTypes.VAR_INT); // fade in ticks
            final int stayTicks = wrapper.read(BedrockTypes.VAR_INT); // stay ticks
            final int fadeOutTicks = wrapper.read(BedrockTypes.VAR_INT); // fade out ticks
            wrapper.read(BedrockTypes.STRING); // xuid
            wrapper.read(BedrockTypes.STRING); // platform online id
            wrapper.read(BedrockTypes.STRING); // filtered text

            final Function<String, String> translator = wrapper.user().get(ResourcePackStorage.class).getTexts().lookup();
            final String originalText = text;
            try {
                if (type.getValue() >= SetTitlePacket_TitleType.TitleTextObject.getValue() && type.getValue() <= SetTitlePacket_TitleType.ActionbarTextObject.getValue()) {
                    final RootBedrockComponent rootComponent = BedrockComponentSerializer.deserialize(text);
                    TextUtil.setTranslator(rootComponent, translator);
                    text = rootComponent.asString();
                }

                final boolean actionbar = type == SetTitlePacket_TitleType.Actionbar || type == SetTitlePacket_TitleType.ActionbarTextObject;
                final var resources = wrapper.user().get(ResourcePackStorage.class);
                final int context = ResourcePackStorage.nativeUiContext(wrapper.user(), NativeHudInputs.CHANNEL);
                if (context != 0) {
                    if (actionbar && text.isEmpty()) {
                        wrapper.cancel();
                        return;
                    }
                    final var hud = actionbar ? wrapper.user().get(NativeHudActionbarState.class).update(type, text, resources, context)
                            : wrapper.user().get(NativeHudTitleState.class).update(type, text, fadeInTicks, stayTicks, fadeOutTicks, resources, context);
                    if (!actionbar) {
                        // Accepted packs can present prefixed titles in persistent root controls instead of the title factory.
                        sendNativeRoot(wrapper.user(), true);
                    }
                    if (hud != null) {
                        final PacketWrapper payload = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                        payload.write(Types.STRING, NativeHudInputs.CHANNEL);
                        payload.write(NativeHudInputs.TYPE, hud);
                        payload.send(BedrockProtocol.class);
                        if (!hud.inputs().isEmpty()) {
                            wrapper.cancel();
                            return;
                        }
                    }
                }

                switch (type) {
                    case Clear, Reset -> {
                        wrapper.setPacketType(ClientboundPackets26_3.CLEAR_TITLES);
                        wrapper.write(Types.BOOLEAN, type == SetTitlePacket_TitleType.Reset); // reset
                    }
                    case Title, TitleTextObject -> {
                        wrapper.setPacketType(ClientboundPackets26_3.SET_TITLE_TEXT);
                        wrapper.write(Types.TAG, TextUtil.stringToNbt(text)); // text
                    }
                    case Subtitle, SubtitleTextObject -> {
                        wrapper.setPacketType(ClientboundPackets26_3.SET_SUBTITLE_TEXT);
                        wrapper.write(Types.TAG, TextUtil.stringToNbt(text)); // text
                    }
                    case Actionbar, ActionbarTextObject -> {
                        wrapper.setPacketType(ClientboundPackets26_3.SET_ACTION_BAR_TEXT);
                        wrapper.write(Types.TAG, TextUtil.stringToNbt(text)); // text
                    }
                    case Times -> {
                        wrapper.setPacketType(ClientboundPackets26_3.SET_TITLES_ANIMATION);
                        wrapper.write(Types.INT, fadeInTicks); // fade in ticks
                        wrapper.write(Types.INT, stayTicks); // stay ticks
                        wrapper.write(Types.INT, fadeOutTicks); // fade out ticks
                    }
                    default -> throw new IllegalStateException("Unhandled SetTitlePacketPayload_TitleType: " + type);
                }
            } catch (final Throwable e) { // Bedrock client silently ignores errors
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Error while translating '" + originalText + "'", e);
                wrapper.cancel();
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.SET_DISPLAY_OBJECTIVE, ClientboundPackets26_3.SET_DISPLAY_OBJECTIVE, wrapper -> {
            final ScoreboardTracker scoreboardTracker = wrapper.user().get(ScoreboardTracker.class);

            final String displaySlot = wrapper.read(BedrockTypes.STRING); // display slot
            final String objectiveName = wrapper.read(BedrockTypes.STRING); // objective name
            final String displayName = wrapper.read(BedrockTypes.STRING); // display name
            wrapper.read(BedrockTypes.STRING); // criteria
            final ObjectiveSortOrder sortOrder = ObjectiveSortOrder.getByValue(wrapper.read(BedrockTypes.VAR_INT), ObjectiveSortOrder.Descending); // sort order | Any invalid value is treated as no sorting, but Java Edition doesn't support that

            switch (displaySlot) {
                case "sidebar" -> wrapper.write(Types.VAR_INT, 1); // position
                case "belowname" -> wrapper.write(Types.VAR_INT, 2); // position
                case "list" -> wrapper.write(Types.VAR_INT, 0); // position
                default -> {
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown bedrock scoreboard display slot: " + displaySlot);
                    wrapper.cancel();
                    return;
                }
            }
            wrapper.write(Types.STRING, displaySlot.equals("sidebar") && hidesSidebar(wrapper.user()) ? "" : objectiveName); // objective name

            if (displaySlot.equals("sidebar")) {
                scoreboardTracker.setSidebar(objectiveName, displayName);
            }
            if (objectiveName.isEmpty()) {
                sidebarChanged(wrapper.user());
                return;
            }

            final boolean newObjective = !scoreboardTracker.hasObjective(objectiveName);
            if (newObjective) {
                scoreboardTracker.addObjective(objectiveName, new ScoreboardObjective(objectiveName, sortOrder));
            }

            final ResourcePackStorage resourcePacks = wrapper.user().get(ResourcePackStorage.class);
            scoreboardTracker.getObjective(objectiveName).setFormattingColors(wrapper.user(),
                    displaySlot.equals("sidebar") ? resourcePacks.getTextFormatting().colors() : Map.of());
            final String translatedTitle = resourcePacks.getTexts().translate(displayName);
            final Tag title = displaySlot.equals("sidebar")
                    ? resourcePacks.getScoreboardUi().titleComponent(displayName, translatedTitle)
                    : TextUtil.stringToNbt(translatedTitle);
            final PacketWrapper scoreboardObjective = PacketWrapper.create(ClientboundPackets26_3.SET_OBJECTIVE, wrapper.user());
            final boolean hideNumbers = displaySlot.equals("sidebar") && !resourcePacks.getScoreboardUi().showsNumbers();
            scoreboardTracker.getObjective(objectiveName).setNumbersShown(wrapper.user(), !hideNumbers);
            writeObjectivePresentation(scoreboardObjective, objectiveName,
                    newObjective ? ObjectiveAction.ADD : ObjectiveAction.CHANGE,
                    title, hideNumbers);
            scoreboardObjective.send(BedrockProtocol.class);
            sidebarChanged(wrapper.user());
        });
        protocol.registerClientbound(ClientboundBedrockPackets.SET_SCORE, null, wrapper -> {
            wrapper.cancel();
            final ScoreboardTracker scoreboardTracker = wrapper.user().get(ScoreboardTracker.class);

            final int count = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // count
            for (int i = 0; i < count; i++) {
                final ScorePacketEntryAction action = ScorePacketEntryAction.getByValue(wrapper.read(BedrockTypes.UNSIGNED_VAR_INT)); // action
                wrapper.read(BedrockTypes.STRING); // type name #blameMojang
                final long scoreboardId = wrapper.read(BedrockTypes.VAR_LONG); // scoreboard id

                final String objectiveName;
                final ScoreboardEntry entry;

                switch (action) {
                    case Remove -> {
                        if (wrapper.read(Types.BOOLEAN)) {
                            objectiveName = wrapper.read(BedrockTypes.STRING);
                        } else {
                            objectiveName = null;
                        }
                        entry = null;
                    }
                    case ChangePlayer, ChangeEntity -> {
                        objectiveName = wrapper.read(BedrockTypes.STRING);
                        final int score = wrapper.read(BedrockTypes.INT_LE); // score
                        final long entityId = wrapper.read(BedrockTypes.VAR_LONG); // Entity Id
                        final IdentityDefinition_Type type = action == ScorePacketEntryAction.ChangePlayer ? IdentityDefinition_Type.Player : IdentityDefinition_Type.Entity;
                        entry = new ScoreboardEntry(score, type, entityId, null);
                    }
                    case ChangeFakePlayer -> {
                        objectiveName = wrapper.read(BedrockTypes.STRING);
                        final int score = wrapper.read(BedrockTypes.INT_LE); // score
                        final String name = wrapper.read(BedrockTypes.STRING); // Fake Player Name
                        entry = new ScoreboardEntry(score, IdentityDefinition_Type.FakePlayer, null, name);
                    }
                    default -> throw new IllegalStateException("Unhandled ScorePacketEntryAction: " + action);
                }

                if (action == ScorePacketEntryAction.Remove) {
                    removeScoreEntries(scoreboardTracker, wrapper.user(), scoreboardId, objectiveName);
                    continue;
                }

                final ScoreboardObjective objective = scoreboardTracker.getObjective(objectiveName);
                final Pair<ScoreboardObjective, ScoreboardEntry> existingEntry = scoreboardTracker.getEntry(scoreboardId);
                if (existingEntry != null) {
                    existingEntry.key().removeEntry(wrapper.user(), scoreboardId);
                    if (entry != null && objective != null) {
                        existingEntry.value().setScore(entry.score());
                        objective.addEntry(wrapper.user(), scoreboardId, existingEntry.value());
                    }
                } else if (entry != null && objective != null) {
                    final ScoreboardEntry sameTargetEntry = objective.getEntryWithSameTarget(entry);
                    if (sameTargetEntry != null) {
                        sameTargetEntry.setScore(entry.score());
                        objective.updateEntryInPlace(wrapper.user(), sameTargetEntry);
                    } else if (entry.isValid()) {
                        objective.addEntry(wrapper.user(), scoreboardId, entry);
                    }
                }
            }
            sidebarChanged(wrapper.user());
        });
        protocol.registerClientbound(ClientboundBedrockPackets.SET_SCOREBOARD_IDENTITY, null, wrapper -> {
            wrapper.cancel();
            final ScoreboardTracker scoreboardTracker = wrapper.user().get(ScoreboardTracker.class);

            final byte rawAction = wrapper.read(Types.BYTE); // action
            final ScoreboardIdentityPacketType action = ScoreboardIdentityPacketType.getByValue(rawAction);
            if (action == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown ScoreboardIdentityPacketType: " + rawAction);
                return;
            }
            final int count = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // count
            for (int i = 0; i < count; i++) {
                final long scoreboardId = wrapper.read(BedrockTypes.VAR_LONG); // scoreboard id
                if (wrapper.read(Types.BOOLEAN)) {
                    wrapper.read(BedrockTypes.VAR_LONG); // playerId
                    // TODO: Only update if it points to the client player? wtf is this for mojang
                }

                final Pair<ScoreboardObjective, ScoreboardEntry> entry = scoreboardTracker.getEntry(scoreboardId);
                switch (action) {
                    case Update -> {
                        final long entityUniqueId = wrapper.read(BedrockTypes.VAR_LONG); // entity unique id
                        if (entry == null) {
                            continue;
                        }
                        final ScoreboardEntry scoreboardEntry = entry.value();

                        if (scoreboardEntry.entityUniqueId() == null) {
                            scoreboardEntry.updateTarget(IdentityDefinition_Type.Player, entityUniqueId, scoreboardEntry.fakePlayerName());
                            entry.key().updateEntry(wrapper.user(), scoreboardEntry);
                        }
                    }
                    case Remove -> {
                        if (entry == null) {
                            continue;
                        }
                        final ScoreboardEntry scoreboardEntry = entry.value();

                        if (scoreboardEntry.fakePlayerName() != null) {
                            scoreboardEntry.updateTarget(IdentityDefinition_Type.FakePlayer, null, scoreboardEntry.fakePlayerName());
                            entry.key().updateEntry(wrapper.user(), scoreboardEntry);
                        }
                    }
                    default -> throw new IllegalStateException("Unhandled ScoreboardIdentityPacketType: " + action);
                }
            }
            sidebarChanged(wrapper.user());
        });
        protocol.registerClientbound(ClientboundBedrockPackets.REMOVE_OBJECTIVE, ClientboundPackets26_3.SET_OBJECTIVE, new PacketHandlers() {
            @Override
            protected void register() {
                map(BedrockTypes.STRING, Types.STRING); // objective name
                create(Types.BYTE, (byte) ObjectiveAction.REMOVE.ordinal()); // mode
                handler(wrapper -> {
                    wrapper.user().get(ScoreboardTracker.class).removeObjective(wrapper.get(Types.STRING, 0));
                    sidebarChanged(wrapper.user());
                });
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.BOSS_EVENT, null, wrapper -> {
            wrapper.cancel();
            final long bossEntityUniqueId = wrapper.read(BedrockTypes.VAR_LONG); // boss entity unique id
            final int rawUpdateType = wrapper.read(Types.BYTE); // update type
            final BossEventUpdateType updateType = BossEventUpdateType.getByValue(rawUpdateType);
            if (updateType == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown BossEventUpdateType: " + rawUpdateType);
                return;
            }

            final String bossName = wrapper.read(BedrockTypes.STRING);
            final String filteredBossName = wrapper.read(BedrockTypes.STRING); // filtered boss name
            final float healthPercent = wrapper.read(BedrockTypes.FLOAT_LE);
            final int color = wrapper.read(Types.BYTE) & 0xFF;
            final int overlay = wrapper.read(Types.BYTE);

            final UserConnection user = wrapper.user();
            final Entity entity = user.get(EntityTracker.class).getEntityByUid(bossEntityUniqueId);
            if (entity == null) {
                return;
            }
            if (updateType == BossEventUpdateType.Add || updateType == BossEventUpdateType.Remove) {
                acknowledgeBossEvent(user, bossEntityUniqueId, updateType, bossName, filteredBossName, healthPercent);
            }
            final NativeHudBossBars bossBars = user.get(NativeHudBossBars.class);
            final NativeHudBossBars.Bar bar = bossBars.get(bossEntityUniqueId);
            switch (updateType) {
                case Add -> {
                    if (!bossBars.add(bossEntityUniqueId, bossName, healthPercent, color, overlay)) {
                        return;
                    }
                }
                case Remove -> {
                    if (bar == null) {
                        return;
                    }
                    bossBars.remove(bossEntityUniqueId);
                    if (entity.hasBossBar()) {
                        entity.setHasBossBar(false);
                        sendJavaBossEvent(user, entity, BossEventOperationType.REMOVE, null);
                    }
                }
                case Update_Percent -> {
                    if (bar != null) {
                        bar.setProgress(healthPercent);
                        if (entity.hasBossBar()) {
                            sendJavaBossEvent(user, entity, BossEventOperationType.UPDATE_PROGRESS, bar);
                        }
                        sendNativeRoot(user, true);
                    }
                    return;
                }
                case Update_Name -> {
                    if (bar == null) {
                        return;
                    }
                    bar.setName(bossName);
                }
                case Update_Properties, Update_Style -> {
                    if (bar != null) {
                        bar.setStyle(color, overlay);
                        if (entity.hasBossBar()) {
                            sendJavaBossEvent(user, entity, BossEventOperationType.UPDATE_STYLE, bar);
                            sendBossBarTints(user);
                        }
                    }
                    return;
                }
                case PlayerAdded, PlayerRemoved, Query -> {
                    return;
                }
                default -> throw new IllegalStateException("Unhandled BossEventUpdateType: " + updateType);
            }
            presentBossBars(user);
        });
        protocol.registerClientbound(ClientboundBedrockPackets.DEATH_INFO, null, wrapper -> {
            wrapper.cancel();
            final GameSessionStorage gameSession = wrapper.user().get(GameSessionStorage.class);
            final String message = wrapper.read(BedrockTypes.STRING); // death cause message
            final String[] parameters = wrapper.read(BedrockTypes.STRING_ARRAY); // parameters

            final Function<String, String> translator = wrapper.user().get(ResourcePackStorage.class).getTexts().lookup();
            final String translated = BedrockTranslator.translate(message, translator, parameters);
            gameSession.setDeathMessageSource(translated);
            gameSession.setDeathMessage(TextUtil.stringToTextComponent(translated));
            PacketFactory.sendJavaDeathMessage(wrapper.user());
        });
    }

    static void removeScoreEntries(final ScoreboardTracker tracker, final UserConnection user, final long scoreboardId, final String objectiveName) {
        if (objectiveName != null) {
            final ScoreboardObjective objective = tracker.getObjective(objectiveName);
            if (objective != null && objective.getEntry(scoreboardId) != null) {
                objective.removeEntry(user, scoreboardId);
            }
            return;
        }

        Pair<ScoreboardObjective, ScoreboardEntry> entry;
        while ((entry = tracker.getEntry(scoreboardId)) != null) {
            entry.key().removeEntry(user, scoreboardId);
        }
    }

    private HudPackets() {
    }

}
