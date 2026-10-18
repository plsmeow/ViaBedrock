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

import java.nio.charset.StandardCharsets;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonNull;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import net.raphimc.viabedrock.api.resourcepack.ui.ServerFormUi;
import net.raphimc.viabedrock.api.resourcepack.ui.FormText;
import net.raphimc.viabedrock.api.model.NativeHudInputs;
import net.raphimc.viabedrock.api.model.NativeFormMessage;
import net.raphimc.viabedrock.api.model.ServerSettingsFormMessage;
import net.raphimc.viabedrock.api.model.NativeContainerMessage;
import net.raphimc.viabedrock.api.model.NativeContainerData;
import net.raphimc.viabedrock.api.model.NativeContainerItems;
import net.raphimc.viabedrock.api.model.NativeItemStackData;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ByteArrayTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.Holder;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandlers;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
import com.viaversion.viaversion.exception.InformativeException;
import com.viaversion.viaversion.libs.fastutil.ints.IntObjectPair;
import com.viaversion.viaversion.libs.mcstructs.converter.impl.v1_21_5.NbtConverter_v1_21_5;
import com.viaversion.viaversion.libs.mcstructs.core.Identifier;
import com.viaversion.viaversion.libs.mcstructs.dialog.ActionButton;
import com.viaversion.viaversion.libs.mcstructs.dialog.AfterAction;
import com.viaversion.viaversion.libs.mcstructs.dialog.Dialog;
import com.viaversion.viaversion.libs.mcstructs.dialog.Input;
import com.viaversion.viaversion.libs.mcstructs.dialog.action.CustomAllAction;
import com.viaversion.viaversion.libs.mcstructs.dialog.body.PlainMessageBody;
import com.viaversion.viaversion.libs.mcstructs.dialog.impl.MultiActionDialog;
import com.viaversion.viaversion.libs.mcstructs.dialog.impl.NoticeDialog;
import com.viaversion.viaversion.libs.mcstructs.dialog.input.BooleanInput;
import com.viaversion.viaversion.libs.mcstructs.dialog.input.NumberRangeInput;
import com.viaversion.viaversion.libs.mcstructs.dialog.input.SingleOptionInput;
import com.viaversion.viaversion.libs.mcstructs.dialog.input.TextInput;
import com.viaversion.viaversion.libs.mcstructs.dialog.serializer.DialogSerializer;
import com.viaversion.viaversion.libs.mcstructs.text.TextComponent;
import com.viaversion.viaversion.libs.mcstructs.text.components.StringComponent;
import com.viaversion.viaversion.libs.mcstructs.text.components.TranslationComponent;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ClientboundPackets26_3;
import com.viaversion.viaversion.protocols.v26_2to26_3.packet.ServerboundPackets26_3;
import com.viaversion.viaversion.protocol.packet.PacketWrapperImpl;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import net.lenni0451.mcstructs_bedrock.forms.Form;
import net.lenni0451.mcstructs_bedrock.forms.elements.*;
import net.lenni0451.mcstructs_bedrock.forms.serializer.FormSerializer;
import net.lenni0451.mcstructs_bedrock.forms.types.ActionForm;
import net.lenni0451.mcstructs_bedrock.forms.types.CustomForm;
import net.lenni0451.mcstructs_bedrock.forms.types.ModalForm;
import net.lenni0451.mcstructs_bedrock.text.utils.BedrockTextUtils;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.protocol.storage.CommandBlockSession;
import net.raphimc.viabedrock.api.model.CommandBlockOpen;
import net.raphimc.viabedrock.api.model.CartographyState;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.NativeStorageContainers;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.ContainerOpenContext;
import net.raphimc.viabedrock.api.model.container.dynamic.BundleContainer;
import net.raphimc.viabedrock.api.model.container.HorseContainer;
import net.raphimc.viabedrock.api.model.container.block.*;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.model.entity.ClientPlayerEntity;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ComplexInventoryTransaction_Type;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.*;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.EquipmentSlot;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.GameType;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.FurnaceOptions;
import net.raphimc.viabedrock.protocol.model.ItemCooldown;
import net.raphimc.viabedrock.protocol.model.CreativeCatalog;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.model.inventory.BedrockInventoryTransaction;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryActionData;
import net.raphimc.viabedrock.protocol.model.inventory.InventorySource;
import net.raphimc.viabedrock.protocol.model.inventory.InventoryTransactionData;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestAction;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestInfo;
import net.raphimc.viabedrock.protocol.model.inventory.ItemStackRequestSlotInfo;
import net.raphimc.viabedrock.protocol.model.recipe.EnchantData;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.GameTypeRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.rewriter.InventoryTransactionRewriter;
import net.raphimc.viabedrock.protocol.storage.*;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;
import net.raphimc.viabedrock.protocol.types.InventoryTypes;
import net.raphimc.viabedrock.protocol.types.item.BedrockItemType;
import net.raphimc.viabedrock.protocol.types.item.NetworkItemStackContext;
import net.raphimc.viabedrock.protocol.types.recipe.CraftingDataReader;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.logging.Level;

public final class InventoryPackets {

    static final int DIALOG_BUTTON_WIDTH = 200;
    private static final int DIALOG_FAKE_BUTTON_WIDTH = 300;
    private static final String DIALOG_FAKE_BUTTON_TEXT =
            "This is not actually a button, but has to be one because dialogs don't support adding"
                + " text only elements. Clicking it has the same effect as closing the dialog.";

    public static void handleContainerClose(final UserConnection user, final Container container) {
        if (!user.get(InventoryRequestTracker.class).deferDragClose(container, () -> closeContainer(user, container))) {
            closeContainer(user, container);
        }
    }

    private static void closeContainer(final UserConnection user, final Container container) {
        final var inventory = user.get(InventoryTracker.class);
        if (container instanceof LecternContainer lectern) {
            lectern.sendPageUpdate();
            inventory.setCurrentContainerClosed(false);
        } else {
            container.beginClose();
        }
    }

    static void sendIncrementalDragCapability(final UserConnection user) {
        final var game = user.get(GameSessionStorage.class);
        final var channels = user.get(ChannelStorage.class);
        if (user.getProtocolInfo().getClientState() != State.PLAY
                || game == null || !game.isInventoryServerAuthoritative()
                || channels == null || !channels.hasChannel(Container.INCREMENTAL_DRAG_CHANNEL)) {
            return;
        }
        final var packet = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, user);
        packet.write(Types.STRING, "minecraft:register");
        packet.write(Types.REMAINING_BYTES, Container.INCREMENTAL_DRAG_CHANNEL.getBytes(StandardCharsets.UTF_8));
        packet.send(BedrockProtocol.class);
    }

    static void handleStonecutterSelection(final PacketWrapper wrapper) {
        wrapper.cancel();
        final long playerId = wrapper.read(BedrockTypes.VAR_LONG);
        final byte containerId = wrapper.read(Types.UNSIGNED_BYTE).byteValue();
        final int recipeIndex = wrapper.read(BedrockTypes.VAR_INT);
        final InventoryTracker inventory = wrapper.user().get(InventoryTracker.class);
        final var player = wrapper.user().get(EntityTracker.class).getClientPlayer();
        if (playerId == player.uniqueId() && inventory.getCurrentContainer() instanceof StonecutterContainer stonecutter
                && stonecutter.containerId() == containerId) {
            stonecutter.applyServerSelection(recipeIndex);
        }
    }

    static void handleContainerData(final PacketWrapper wrapper) {
        final byte containerId = wrapper.read(Types.BYTE);
        final int id = wrapper.read(BedrockTypes.VAR_INT);
        final int value = wrapper.read(BedrockTypes.VAR_INT);
        final Container container = wrapper.user().get(InventoryTracker.class)
                .getContainerClientbound(containerId, null, null);
        if (container == null) {
            wrapper.cancel();
            return;
        }
        // Preserve the native int32 values before the Java compatibility projection.
        // Progress updates must not change the item revision used for request recovery.
        container.setData(id, value);
        if (container instanceof BrewingStandContainer && wrapper.user().get(InventoryTracker.class).getCurrentContainer() == container) {
            final var channels = wrapper.user().get(ChannelStorage.class);
            if (channels.hasChannel(NativeContainerMessage.WORKSTATIONS_CHANNEL) && channels.hasChannel(NativeContainerData.CHANNEL)) {
                final var update = wrapper.user().get(NativeContainerUiState.class).updateData(
                        Byte.toUnsignedInt(container.javaContainerId()), ContainerUi.Kind.BREWING_STAND, nativeContainerData(container));
                if (update != null) {
                    final var data = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
                    data.write(Types.STRING, NativeContainerData.CHANNEL);
                    data.write(NativeContainerData.TYPE, update);
                    data.send(BedrockProtocol.class);
                }
            }
        }
        final short javaId = container.translateContainerData(id);
        if (javaId < 0) {
            wrapper.cancel();
            NativeCookingUiState.after(wrapper);
            return;
        }
        wrapper.write(Types.VAR_INT, Byte.toUnsignedInt(container.javaContainerId()));
        wrapper.write(Types.SHORT, javaId);
        wrapper.write(Types.SHORT, (short) value);
        NativeCookingUiState.after(wrapper);
    }

    static void handleFurnaceOptions(final PacketWrapper wrapper) {
        final var options = wrapper.read(BedrockTypes.FURNACE_OPTIONS);
        final var preferences = wrapper.user().get(InventoryOptionsStorage.class);
        if (preferences.apply(options)) {
            preferences.writeJavaSettings(wrapper);
        } else {
            wrapper.cancel();
        }
        InventoryOptionsStorage.sendNativeUpdate(wrapper.user(), options);
        NativeCookingUiState.after(wrapper);
    }

    static void handleInventoryOptions(final PacketWrapper wrapper) {
        final var preferences = wrapper.user().get(InventoryOptionsStorage.class);
        preferences.applyInventory(wrapper.read(BedrockTypes.INVENTORY_OPTIONS), craftingInventory(wrapper.user()));
        preferences.writeJavaSettings(wrapper);
    }

    private static boolean craftingInventory(final UserConnection user) {
        final var container = user.get(InventoryTracker.class).getCurrentContainer();
        return container != null && container.type() == ContainerType.WORKBENCH;
    }

    static void handleJavaRecipeBookSettings(final PacketWrapper wrapper) {
        final int bookType = wrapper.read(Types.VAR_INT);
        final boolean open = wrapper.read(Types.BOOLEAN);
        final boolean filtering = wrapper.read(Types.BOOLEAN);
        if (bookType == 0) {
            wrapper.setPacketType(ServerboundBedrockPackets.SET_PLAYER_INVENTORY_OPTIONS);
            wrapper.write(BedrockTypes.INVENTORY_OPTIONS, wrapper.user().get(InventoryOptionsStorage.class)
                    .changeJavaInventoryBook(craftingInventory(wrapper.user()), open, filtering));
            return;
        }
        final var options = wrapper.user().get(InventoryOptionsStorage.class)
                .changeJavaFurnaceBook(bookType, open, filtering);
        if (options == null) {
            wrapper.cancel();
        } else {
            wrapper.write(BedrockTypes.FURNACE_OPTIONS, options);
            InventoryOptionsStorage.sendNativeUpdate(wrapper.user(), options);
            NativeCookingUiState.sendUpdate(wrapper.user());
        }
    }

    static void handleNativeFurnaceOptions(final UserConnection user, final FurnaceOptions options) {
        final var packet = PacketWrapper.create(ServerboundBedrockPackets.SET_PLAYER_FURNACE_OPTIONS, user);
        packet.write(BedrockTypes.FURNACE_OPTIONS, options);
        packet.sendToServer(BedrockProtocol.class);
        final var preferences = user.get(InventoryOptionsStorage.class);
        if (preferences.apply(options)) {
            preferences.sendJavaSettings(user);
        }
        InventoryOptionsStorage.sendNativeUpdate(user, options);
        NativeCookingUiState.sendUpdate(user);
    }

    static void handleContainerClose(final PacketWrapper wrapper) {
        final ContainerType containerType =
                ContainerType.getByValue(
                        wrapper.read(Types.BYTE)); // type
        final boolean serverInitiated =
                wrapper.read(Types.BOOLEAN); // server initiated

        final CommandBlockSession command = wrapper.user().get(CommandBlockSession.class);
        if (command != null && command.matches((byte) (int) wrapper.get(Types.VAR_INT, 0))) {
            WorldPackets.sendNativeCommandScreen(wrapper.user(), new CommandBlockOpen(false, command.containerId(), null));
            wrapper.user().remove(CommandBlockSession.class);
            wrapper.cancel();
            return;
        }

        final InventoryTracker inventoryTracker =
                wrapper.user().get(InventoryTracker.class);
        final Container container =
                serverInitiated
                        ? inventoryTracker.getCurrentContainer()
                        : inventoryTracker.getPendingCloseContainer();
        if (container == null) {
            wrapper.cancel();
            return;
        }

        if (serverInitiated && containerType != container.type()) {
            ViaBedrock.getPlatform()
                    .getLogger()
                    .log(
                            Level.WARNING,
                            "Server tried to close container, but"
                                + " container type was not correct");
            wrapper.cancel();
            return;
        }
        final var screens = wrapper.user().get(PlayerInventoryScreenTracker.class);
        final boolean correlatedClose = container instanceof InventoryContainer && screens != null && screens.ownsClose();
        if (container instanceof CartographyContainer cartography) {
            cartography.closeNameDialog();
        }
        inventoryTracker.setCurrentContainerClosed(serverInitiated);
        // A client-initiated close already dismissed its Java screen. Its acknowledgment
        // cannot close a later screen, but must still retire native state above.
        if (correlatedClose || !serverInitiated) {
            wrapper.cancel();
        }
    }

    static void handleModalFormRequest(final PacketWrapper wrapper) {
        final InventoryTracker inventoryTracker =
                wrapper.user().get(InventoryTracker.class);
        final int id = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // id
        final String data = wrapper.read(BedrockTypes.STRING); // data

        if (inventoryTracker.isNonInventoryScreenOpen()) {
            final PacketWrapper modalFormResponse =
                    PacketWrapper.create(
                            ServerboundBedrockPackets.MODAL_FORM_RESPONSE,
                            wrapper.user());
            modalFormResponse.write(BedrockTypes.UNSIGNED_VAR_INT, id); // id
            modalFormResponse.write(Types.BOOLEAN, false); // has response
            modalFormResponse.write(Types.BOOLEAN, true); // has cancel reason
            modalFormResponse.write(
                    Types.BYTE,
                    (byte) ModalFormCancelReason.UserBusy.getValue()); // cancel reason
            modalFormResponse.sendToServer(BedrockProtocol.class);
            wrapper.cancel();
            return;
        }

        final ResourcePackStorage resourcePackStorage = wrapper.user().get(ResourcePackStorage.class);
        final Form form;
        try {
            form = FormSerializer.deserialize(FormText.resolve(JsonParser.parseString(data).getAsJsonObject(),
                    resourcePackStorage.getTexts()::translate).toString());
        } catch (final Throwable e) { // Bedrock client shows error modal form
            ViaBedrock.getPlatform()
                    .getLogger()
                    .log(
                            Level.WARNING,
                            "Error while deserializing form data: " + data,
                            e);
            wrapper.cancel();
            return;
        }
        form.setTranslator(resourcePackStorage.getTexts()::translate);
        if (form instanceof ActionForm actionForm) {
            // ActionForm does not propagate its translator to element labels.
            for (final FormElement element : actionForm.getElements()) {
                element.setTranslator(form.getTranslator());
            }
        }
        inventoryTracker.closeContainerForForm();
        inventoryTracker.setCurrentForm(IntObjectPair.of(id, form));
        final int context = ResourcePackStorage.nativeUiContext(wrapper.user(), NativeFormMessage.CHANNEL);
        final boolean nativeCustom = form instanceof CustomForm && context != 0;
        final JsonObject formData = JsonParser.parseString(FormSerializer.serialize(form)).getAsJsonObject();
        final String formInputs = formData.toString();
        // The backend scene selects native or vanilla presentation; a confirmed frontend resolves the same form itself.
        final var scene = (form instanceof ActionForm || nativeCustom) && resourcePackStorage.isLoadedOnJavaClient()
                ? resourcePackStorage.getServerFormUi().resolve(formData) : null;
        if (scene != null && context != 0 && formInputs.getBytes(StandardCharsets.UTF_8).length <= NativeFormMessage.MAX_PAYLOAD_BYTES) {
            wrapper.setPacketType(ClientboundPackets26_3.CUSTOM_PAYLOAD);
            wrapper.write(Types.STRING, NativeFormMessage.CHANNEL);
            wrapper.write(NativeFormMessage.TYPE, new NativeFormMessage(context, id, formInputs));
            if (form instanceof ActionForm) {
                inventoryTracker.setCurrentFormTextLimits(ServerFormUi.actionTextLimits(scene));
            }
            return;
        }
        final var presentation = scene == null || nativeCustom ? null
                : ServerFormUi.presentation(scene);

        final Dialog dialog = createFormDialog(wrapper.user(), id, form, presentation);

        wrapper.write(
                Types.TRUSTED_COMPOUND_TAG_HOLDER,
                Holder.of(
                        (CompoundTag)
                                DialogSerializer.V1_21_6
                                        .getDirectCodec()
                                        .serialize(
                                                NbtConverter_v1_21_5.INSTANCE, dialog)
                                        .get())); // dialog data
    }

    /**
     * Returns the JSON response for presented action-form text values, or null for a mismatched payload. An optional
     * {@code text_set} byte per value marks fields that never gained focus or text: native clients send those as
     * {@code null}, and every other field as its string, including an empty one.
     */
    static String actionTextResponse(final CompoundTag payload, final List<Integer> limits) {
        if (limits.isEmpty() || payload.contains("button_id") || payload.contains("exit")
                || !(payload.get("text_values") instanceof ListTag<?> values) || values.size() != limits.size()) {
            return null;
        }
        final byte[] set;
        if (payload.contains("text_set")) {
            if (!(payload.get("text_set") instanceof ByteArrayTag flags) || flags.getValue().length != values.size()) {
                return null;
            }
            set = flags.getValue();
        } else {
            set = null;
        }
        final JsonArray response = new JsonArray();
        for (int index = 0; index < values.size(); index++) {
            if (!(values.get(index) instanceof StringTag value) || value.getValue().length() > limits.get(index)) {
                return null;
            }
            if (set != null && set[index] != 1) {
                if (set[index] != 0 || !value.getValue().isEmpty()) {
                    return null;
                }
                response.add(JsonNull.INSTANCE);
            } else {
                response.add(value.getValue());
            }
        }
        return response.toString();
    }

    public static void register(final BedrockProtocol protocol) {
        protocol.registerClientbound(ClientboundBedrockPackets.STONECUTTER_SET_RECIPE, null,
                InventoryPackets::handleStonecutterSelection);
        protocol.registerClientbound(ClientboundBedrockPackets.PLAYER_START_ITEM_COOLDOWN,
                ClientboundPackets26_3.COOLDOWN, wrapper -> {
                    wrapper.write(Types.STRING, ItemCooldown.javaGroup(wrapper.read(BedrockTypes.STRING)));
                    wrapper.write(Types.VAR_INT, Math.max(0, wrapper.read(BedrockTypes.VAR_INT)));
                });
        protocol.registerClientbound(ClientboundBedrockPackets.CREATIVE_CONTENT, null, wrapper -> {
            wrapper.cancel();
            final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
            final int groups = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
            final List<CreativeCatalog.Group> creativeGroups = new ArrayList<>(groups);
            for (int i = 0; i < groups; i++) {
                final int category = wrapper.read(Types.UNSIGNED_BYTE);
                final String name = wrapper.read(BedrockTypes.STRING);
                final BedrockItem icon = readCreativeItem(wrapper, itemRewriter);
                creativeGroups.add(new CreativeCatalog.Group(category, name, icon, itemRewriter.javaItem(icon)));
            }

            final int entries = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
            final List<CreativeCatalog.Entry> creativeEntries = new ArrayList<>(entries);
            for (int i = 0; i < entries; i++) {
                final int netId = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                final BedrockItem item = readCreativeItem(wrapper, itemRewriter);
                final int groupIndex = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                if (!item.isEmpty()) {
                    final Item javaItem = itemRewriter.javaItem(item);
                    if (javaItem.isEmpty()) {
                        continue;
                    }
                    final String bedrockName = itemRewriter.itemIdentifier(item);
                    final String javaName = BedrockProtocol.MAPPINGS.getJavaItems().inverse().get(javaItem.identifier());
                    final boolean canonical = Objects.equals(bedrockName, javaName);
                    creativeEntries.add(new CreativeCatalog.Entry(netId, groupIndex, item, javaItem,
                            !canonical, canonical));
                }
            }
            itemRewriter.setCreativeCatalog(creativeGroups, creativeEntries);
        });
        protocol.registerClientbound(
                ClientboundBedrockPackets.CONTAINER_OPEN,
                ClientboundPackets26_3.OPEN_SCREEN,
                wrapper -> {
                    final ChunkTracker chunkTracker = wrapper.user().get(ChunkTracker.class);
                    final BlockStateRewriter blockStateRewriter =
                            wrapper.user().get(BlockStateRewriter.class);
                    final InventoryTracker inventoryTracker =
                            wrapper.user().get(InventoryTracker.class);
                    final ByteBuf input = ((PacketWrapperImpl) wrapper).getInputBuffer();
                    final int packetStart = input.readerIndex();
                    final byte containerId = wrapper.read(Types.BYTE); // container id
                    final byte rawType = wrapper.read(Types.BYTE); // type
                    final ContainerType type = ContainerType.getByValue(rawType);
                    if (type == null) {
                        ViaBedrock.getPlatform()
                                .getLogger()
                                .log(Level.WARNING, "Unknown ContainerType: " + rawType);
                        wrapper.cancel();
                        return;
                    }
                    final BlockPosition position =
                            wrapper.read(BedrockTypes.BLOCK_POSITION); // position
                    final long entityUniqueId =
                            wrapper.read(BedrockTypes.VAR_LONG); // entity unique id
                    final byte[] packet = new byte[input.writerIndex() - packetStart];
                    input.getBytes(packetStart, packet);
                    if (chunkTracker.deferContainerOpen(position, packet)) {
                        // Native waits for the subchunk at the packet position before it handles any open type.
                        wrapper.cancel();
                        return;
                    }
                    final ContainerOpenContext openContext = new ContainerOpenContext(rawType, position, entityUniqueId);
                    final Entity containerEntity =
                            wrapper.user()
                                    .get(EntityTracker.class)
                                    .getEntityByUid(entityUniqueId);
                    final ContainerType screenType =
                            vehicleScreenType(type, containerEntity);
                    final BlockPosition containerPosition =
                            screenType != type || entityUniqueId != -1 ? null : position;

                    if (screenType == ContainerType.HORSE) {
                        openHorseContainer(wrapper, containerId, containerEntity, null, openContext);
                        return;
                    }

                    if (screenType == ContainerType.TRADE) {
                        // Offers and the merchant window arrive together in UPDATE_TRADE.
                        wrapper.cancel();
                        return;
                    }
                    if (screenType == ContainerType.CONTAINER && containerPosition != null
                            && !ChestContainer.opensAt(wrapper.user(), containerPosition)) {
                        // Native returns before any screen check and sends no reply.
                        wrapper.cancel();
                        return;
                    }
                    if (inventoryTracker.isAnyScreenOpen()) {
                        final Container current = inventoryTracker.getCurrentContainer();
                        if (current != null && current.containerId() == containerId && current.type() == type
                                && !inventoryTracker.isNonInventoryScreenOpen()) {
                            // Native rebinds an open menu of the same type to the reopened id and replies with
                            // nothing. A close here makes InvMenu-style servers reopen the menu in a loop.
                            wrapper.cancel();
                            return;
                        }
                        ViaBedrock.getPlatform()
                                .getLogger()
                                .log(
                                        Level.WARNING,
                                        "Server tried to open container while another container is"
                                            + " open");
                        PacketFactory.sendBedrockContainerClose(
                                wrapper.user(), (byte) -1, ContainerType.NONE);
                        wrapper.cancel();
                        return;
                    }
                    final BedrockBlockEntity blockEntity = containerPosition == null
                            ? null : chunkTracker.getBlockEntity(containerPosition);
                    final String blockTag = containerPosition == null ? null
                            : blockStateRewriter.tag(chunkTracker.getBlockState(containerPosition));
                    int size = 27;
                    if (blockEntity != null
                            && blockEntity.tag() != null
                            && "Chest".equals(blockEntity.tag().getString("id"))
                            && blockEntity.tag().contains("pairlead")) {
                        size = 54;
                    }
                    final int actorSize = screenType == ContainerType.CONTAINER ? actorContainerSize(containerEntity) : -1;
                    if (actorSize > 0) {
                        size = actorSize;
                    }
                    final int logicalSize = actorSize > 0 && actorSize != 27 && actorSize != 54 ? actorSize : -1;
                    final String defaultTitle = defaultContainerTitle(screenType, blockTag, size);
                    final ContainerTitle openingTitle = containerTitle(wrapper.user(), screenType, containerEntity, blockEntity, defaultTitle);
                    final TextComponent title = openingTitle.caption();
                    final Container container;
                    switch (screenType) {
                        case INVENTORY -> {
                            final InventoryContainer playerInventory = new InventoryContainer(
                                    wrapper.user(), containerId, position,
                                    inventoryTracker.getInventoryContainer());
                            inventoryTracker.setCurrentContainer(playerInventory, openContext);
                            final var screens = wrapper.user().get(PlayerInventoryScreenTracker.class);
                            if (screens != null) {
                                screens.opened();
                            }
                            wrapper.user().get(InventoryRequestTracker.class).handleInventoryOpen(playerInventory);
                            wrapper.cancel();
                            return;
                        }
                        case CONTAINER ->
                        container = logicalSize > 0
                                        ? ChestContainer.logical(wrapper.user(), containerId, title, logicalSize)
                                        : new ChestContainer(
                                                wrapper.user(), containerId, type, title,
                                                containerPosition, size);
                        case MINECART_CHEST, CHEST_BOAT ->
                        container =
                                        new ChestContainer(
                                                wrapper.user(), containerId, type, title, null, 27);
                        case HOPPER ->
                        container =
                                        new HopperContainer(
                                                wrapper.user(), containerId, type, title,
                                                containerPosition);
                        case MINECART_HOPPER ->
                        container =
                                        new HopperContainer(
                                                wrapper.user(), containerId, type,
                                                new TranslationComponent("container.hopper"), null);
                        case FURNACE ->
                        container =
                                        new FurnaceContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case BLAST_FURNACE ->
                        container =
                                        new BlastFurnaceContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case SMOKER ->
                        container =
                                        new SmokerContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case BREWING_STAND ->
                        container =
                                        new BrewingStandContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case BEACON ->
                        container =
                                        new BeaconContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case ENCHANTMENT ->
                        container =
                                        new EnchantmentContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case ANVIL ->
                        container =
                                        new AnvilContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case SMITHING_TABLE ->
                        container =
                                        new SmithingContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case CARTOGRAPHY -> container = new CartographyContainer(wrapper.user(), containerId, title, containerPosition);
                        case LOOM -> container = new LoomContainer(wrapper.user(), containerId, title, containerPosition);
                        case STONECUTTER ->
                        container =
                                        new StonecutterContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case COMMAND_BLOCK -> {
                            wrapper.cancel();
                            if (!WorldPackets.openNativeCommandBlock(wrapper.user(), containerId, blockEntity)) {
                                PacketFactory.sendBedrockContainerClose(wrapper.user(), containerId, ContainerType.NONE);
                            }
                            return;
                        }
                        case STRUCTURE_EDITOR -> {
                            wrapper.cancel();
                            StructureBlockPackets.handleEditorOpen(wrapper.user(), containerId, blockEntity);
                            return;
                        }
                        case LECTERN ->
                        container =
                                        new LecternContainer(
                                                wrapper.user(), containerId, title, containerPosition,
                                                blockEntity != null ? blockEntity.tag() : null);
                        case DISPENSER, DROPPER ->
                        container =
                                        new Generic3x3Container(
                                                wrapper.user(), containerId, type, title, containerPosition);
                        case WORKBENCH ->
                        container =
                                        new CraftingTableContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case GRINDSTONE ->
                        container =
                                        new GrindstoneContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case CRAFTER ->
                        container =
                                        new CrafterContainer(
                                                wrapper.user(), containerId, title, containerPosition);
                        case COMPOUND_CREATOR, ELEMENT_CONSTRUCTOR, MATERIAL_REDUCER, LAB_TABLE -> {
                            PacketFactory.sendBedrockContainerClose(
                                    wrapper.user(), containerId, ContainerType.NONE);
                            wrapper.cancel();
                            return;
                        }
                        case NONE,
                                CAULDRON,
                                JUKEBOX,
                                ARMOR,
                                HAND,
                                HUD,
                                DECORATED_POT -> { // Bedrock client can't open these containers
                            wrapper.cancel();
                            return;
                        }
                        default -> {
                            // throw new IllegalStateException("Unhandled ContainerType: " + type);
                            wrapper.cancel();
                            ViaBedrock.getPlatform()
                                    .getLogger()
                                    .log(
                                            Level.WARNING,
                                            "Tried to open unimplemented container: " + screenType);
                            PacketFactory.sendBedrockContainerClose(
                                    wrapper.user(), containerId, ContainerType.NONE);
                            return;
                        }
                    }
                    container.resolveBlockBinding();
                    inventoryTracker.setCurrentContainer(container, openContext);
                    if (container instanceof CartographyContainer cartography) {
                        cartography.sendState();
                        if (!wrapper.user().get(ChannelStorage.class).hasChannel(CartographyState.CHANNEL)) {
                            PacketFactory.sendJavaSystemChat(wrapper.user(), TextUtil.textComponentToNbt(
                                    TextUtil.stringToTextComponent("Shift-right-click the cartography output slot to edit the map name.")));
                        }
                    }

                    wrapper.write(Types.VAR_INT, (int) containerId); // container id
                    final int javaMenuId = screenType == ContainerType.CONTAINER && container.javaSize() != 27
                                    ? BedrockProtocol.MAPPINGS.getJavaMenuId(
                                            "minecraft:generic_9x" + container.javaSize() / 9)
                                    : BedrockProtocol.MAPPINGS
                                            .getBedrockToJavaContainers()
                                            .get(screenType);
                    wrapper.write(Types.VAR_INT, javaMenuId); // type
                    wrapper.write(Types.TAG, TextUtil.textComponentToNbt(container.title())); // title
                    if (container instanceof LecternContainer lectern) {
                        lectern.sendInitialState();
                    }
                    if (container instanceof FurnaceContainer && NativeCookingUiState.enabled(wrapper.user())) {
                        wrapper.send(BedrockProtocol.class);
                        wrapper.cancel();
                        NativeCookingUiState.sendOpening(wrapper.user(), openingTitle.presentation());
                    } else {
                        sendNativeContainerPresentation(wrapper, container instanceof ChestContainer chest && chest.logical()
                                ? ContainerUi.Kind.LOGICAL_CHEST
                                : nativeContainerKind(screenType, blockTag, container.size()), openingTitle.presentation());
                    }
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.CONTAINER_CLOSE,
                ClientboundPackets26_3.CONTAINER_CLOSE,
                new PacketHandlers() {
                    @Override
                    protected void register() {
                        map(Types.BYTE, Types.VAR_INT); // container id
                        handler(InventoryPackets::handleContainerClose);
                    }
                });
        protocol.registerClientbound(ClientboundBedrockPackets.UPDATE_EQUIP,
                ClientboundPackets26_3.MOUNT_SCREEN_OPEN, InventoryPackets::handleUpdateEquip);
        protocol.registerClientbound(
                ClientboundBedrockPackets.INVENTORY_CONTENT,
                ClientboundPackets26_3.CONTAINER_SET_CONTENT,
                wrapper -> {
                    final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
                    final int containerId =
                            wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // container id
                    final BedrockItem[] items =
                            wrapper.read(itemRewriter.newItemArrayType()); // items
                    final FullContainerName containerName =
                            wrapper.read(BedrockTypes.FULL_CONTAINER_NAME); // container name
                    final BedrockItem storageItem =
                            wrapper.read(itemRewriter.newItemType()); // storage item
                    final InventoryTracker inventoryTracker =
                            wrapper.user().get(InventoryTracker.class);
                    final Container container =
                            inventoryTracker.getContainerClientbound(
                                    (byte) containerId, containerName, storageItem);
                    if (container != null) {
                        container.retainStackIdentities(items);
                    }
                    if (container != null && container.setItems(items)) {
                        container.markServerUpdate();
                        if (container == inventoryTracker.getHudContainer()
                                && inventoryTracker.getCurrentContainer() instanceof CartographyContainer cartography
                                && items.length > 13) {
                            cartography.setItems(new BedrockItem[]{items[12], items[13], BedrockItem.empty()});
                            cartography.markServerUpdate();
                            PacketFactory.sendJavaContainerSetContent(wrapper.user(), cartography);
                        }
                        wrapper.user().get(InventoryRequestTracker.class)
                                .handleAuthoritativeContent(container);
                        wrapper.user().get(InventoryRequestTracker.class)
                                .handleLegacyOffhandUpdate(container);
                        wrapper.user().get(InventoryRequestTracker.class)
                                .handleLegacyCursorPlacementUpdate(container);
                        if (container.type() == ContainerType.HUD) {
                            inventoryTracker.getInventoryContainer().updateCraftingOutput();
                        }
                        if (container instanceof StonecutterContainer stonecutter) {
                            stonecutter.refreshInput();
                            wrapper.cancel();
                            return;
                        }
                        PacketFactory.writeJavaContainerSetContent(wrapper, container);
                        PacketFactory.sendJavaCursorForHudUpdate(wrapper.user(), container);
                        NativeCookingUiState.after(wrapper);
                    } else {
                        wrapper.cancel();
                    }
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.INVENTORY_SLOT,
                ClientboundPackets26_3.CONTAINER_SET_SLOT,
                wrapper -> {
                    final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
                    final int containerId =
                            wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // container id
                    final int slot = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // slot
                    final FullContainerName containerName =
                            wrapper.read(
                                    BedrockTypes.OPTIONAL_FULL_CONTAINER_NAME); // container name
                    final BedrockItem storageItem =
                            wrapper.read(itemRewriter.optionalNewItemType()); // storage item
                    final BedrockItem item = wrapper.read(itemRewriter.newItemType()); // item
                    final InventoryTracker inventoryTracker =
                            wrapper.user().get(InventoryTracker.class);
                    final Container container =
                            inventoryTracker.getContainerClientboundSlot(
                                    (byte) containerId, slot, containerName, storageItem);
                    if (container != null) {
                        container.retainStackIdentity(slot, item);
                    }
                    if (container != null && container.setItem(slot, item)) {
                        container.markServerUpdate();
                        wrapper.user().get(InventoryRequestTracker.class)
                                .handleAuthoritativeSlot(container, slot);
                        if (wrapper.user().get(InventoryRequestTracker.class)
                                .handleLegacyOffhandUpdate(container)) {
                            wrapper.setPacketType(ClientboundPackets26_3.CONTAINER_SET_CONTENT);
                            PacketFactory.writeJavaContainerSetContent(
                                    wrapper, inventoryTracker.getInventoryContainer());
                            return;
                        }
                        if (wrapper.user().get(InventoryRequestTracker.class)
                                .handleLegacyCursorPlacementUpdate(container)) {
                            wrapper.setPacketType(ClientboundPackets26_3.CONTAINER_SET_CONTENT);
                            PacketFactory.writeJavaContainerSetContent(
                                    wrapper, inventoryTracker.getInventoryContainer());
                            return;
                        }
                        if (container instanceof CraftingTableContainer table && slot >= 32 && slot <= 40) {
                            table.refreshOutput();
                            wrapper.cancel();
                            return;
                        }
                        if (container.type() == ContainerType.HUD
                                && ((slot >= 28 && slot <= 31) || slot == 50)) {
                            inventoryTracker.getInventoryContainer().refreshCraftingOutput();
                            wrapper.cancel();
                            return;
                        }
                        if (container instanceof StonecutterContainer stonecutter && slot == 3) {
                            stonecutter.refreshInput();
                            wrapper.cancel();
                            return;
                        }
                        final boolean bundleOnCursor = container instanceof BundleContainer bundle
                                && bundle.javaHoldingContainer() == inventoryTracker.getHudContainer()
                                && bundle.javaSlot(slot) == 0;
                        if ((container.type() == ContainerType.HUD && slot == 0) || bundleOnCursor) { // cursor item
                            wrapper.setPacketType(ClientboundPackets26_3.SET_CURSOR_ITEM);
                        } else {
                            PacketFactory.sendNativeContainerItems(wrapper.user(), container);
                            if (container.javaSlot(slot) < 0) {
                                wrapper.cancel();
                                return;
                            }
                            wrapper.write(
                                    Types.VAR_INT,
                                    (int) container.javaContainerId()); // container id
                            wrapper.write(Types.VAR_INT, 0); // revision
                            wrapper.write(Types.SHORT, (short) container.javaSlot(slot)); // slot
                        }
                        wrapper.write(
                                VersionedTypes.V26_3.item, container.getJavaItem(slot)); // item
                        NativeCookingUiState.after(wrapper);
                    } else {
                        wrapper.cancel();
                    }
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.MODAL_FORM_REQUEST,
                ClientboundPackets26_3.SHOW_DIALOG,
                InventoryPackets::handleModalFormRequest);
        protocol.registerClientbound(ClientboundBedrockPackets.SERVER_SETTINGS_RESPONSE, ClientboundPackets26_3.CUSTOM_PAYLOAD,
                InventoryPackets::handleServerSettingsResponse);
        protocol.registerClientbound(
                ClientboundBedrockPackets.CLOSE_FORM,
                ClientboundPackets26_3.CLEAR_DIALOG,
                wrapper -> {
                    final InventoryTracker inventoryTracker =
                            wrapper.user().get(InventoryTracker.class);
                    if (inventoryTracker.getCurrentForm() != null) {
                        inventoryTracker.closeCurrentForm();
                    }
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.PLAYER_HOTBAR,
                ClientboundPackets26_3.SET_HELD_SLOT,
                wrapper -> {
                    final InventoryContainer inventoryContainer =
                            wrapper.user().get(InventoryTracker.class).getInventoryContainer();
                    final int slot = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // selected slot
                    final byte containerId = wrapper.read(Types.BYTE); // container id
                    final boolean shouldSelectSlot =
                            wrapper.read(Types.BOOLEAN); // should select slot
                    if (containerId == inventoryContainer.containerId()
                            && shouldSelectSlot
                            && inventoryContainer.setSelectedHotbarSlot(slot)) {
                        wrapper.write(Types.VAR_INT, slot); // slot
                    } else {
                        wrapper.cancel();
                        if (containerId
                                != inventoryContainer
                                        .containerId()) { // Bedrock client doesn't render hotbar
                            // selection and held item anymore
                            ViaBedrock.getPlatform()
                                    .getLogger()
                                    .log(
                                            Level.WARNING,
                                            "Tried to set hotbar slot with wrong container id: "
                                                    + containerId);
                        }
                    }
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.CONTAINER_REGISTRY_CLEANUP,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final InventoryTracker inventoryTracker =
                            wrapper.user().get(InventoryTracker.class);
                    final FullContainerName[] removedContainers =
                            wrapper.read(
                                    BedrockTypes.FULL_CONTAINER_NAME_ARRAY); // removed containers
                    for (FullContainerName containerName : removedContainers) {
                        inventoryTracker.removeDynamicContainer(containerName);
                    }
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.SET_PLAYER_FURNACE_OPTIONS,
                ClientboundPackets26_3.RECIPE_BOOK_SETTINGS,
                InventoryPackets::handleFurnaceOptions);
        protocol.registerClientbound(
                ClientboundBedrockPackets.SET_PLAYER_INVENTORY_OPTIONS,
                ClientboundPackets26_3.RECIPE_BOOK_SETTINGS,
                InventoryPackets::handleInventoryOptions);
        protocol.registerClientbound(
                ClientboundBedrockPackets.CRAFTING_DATA,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final CraftingDataTracker tracker =
                            wrapper.user().get(CraftingDataTracker.class);
                    final CraftingDataReader.Data data = CraftingDataReader.read(wrapper);
                    tracker.updateCraftingDataList(data.recipes(), data.clearRecipes());
                    wrapper.user().get(InventoryTracker.class).getInventoryContainer()
                            .refreshCraftingOutput();
                    tracker.sendJavaUpdateRecipes(wrapper.user());
                    NativeCookingUiState.sendUpdate(wrapper.user());
                    if (wrapper.user().get(InventoryTracker.class).getCurrentContainer() instanceof CartographyContainer cartography) {
                        cartography.refresh();
                    }
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.UNLOCKED_RECIPES,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final int type = wrapper.read(BedrockTypes.INT_LE);
                    final int count = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                    final List<String> ids = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        ids.add(wrapper.read(BedrockTypes.STRING));
                    }
                    final CraftingDataTracker tracker =
                            wrapper.user().get(CraftingDataTracker.class);
                    final ClientPlayerEntity player = wrapper.user().get(EntityTracker.class).getClientPlayer();
                    final GameRulesStorage rules = wrapper.user().get(GameRulesStorage.class);
                    final Set<String> toastIds = player == null ? Set.of() : CraftingDataTracker.recipeToastIds(type, ids,
                            GameTypeRewriter.isCreativeMode(player.gameType(), wrapper.user().get(GameSessionStorage.class).getLevelGameType()),
                            Boolean.TRUE.equals(rules.getGameRule("recipesUnlock")), Boolean.TRUE.equals(rules.getGameRule("showRecipeMessages")));
                    tracker.updateUnlockedRecipes(type, ids);
                    if (!toastIds.isEmpty() && ResourcePackStorage.nativeUiContext(wrapper.user(), NativeHudInputs.CHANNEL) != 0) {
                        // A native UI frontend shows the native recipe toast instead of Java's.
                        final List<String> items = tracker.recipeToastItems(ids);
                        if (!items.isEmpty()) {
                            HudPackets.presentToast(wrapper.user(), wrapper.user().get(NativeToastQueue.class)
                                    .add(new NativeToastQueue.RecipeUnlock(items)));
                        }
                        tracker.sendJavaUpdateRecipes(wrapper.user());
                    } else {
                        tracker.sendJavaUpdateRecipes(wrapper.user(), toastIds);
                    }
                    NativeCookingUiState.sendUpdate(wrapper.user());
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.CONTAINER_SET_DATA,
                ClientboundPackets26_3.CONTAINER_SET_DATA,
                InventoryPackets::handleContainerData);
        protocol.registerClientbound(
                ClientboundBedrockPackets.PLAYER_ENCHANT_OPTIONS,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final int size = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                    final List<EnchantData> options = new ArrayList<>(size);
                    for (int i = 0; i < size; i++) {
                        final int cost = Byte.toUnsignedInt(wrapper.read(Types.BYTE));
                        wrapper.read(BedrockTypes.INT_LE);
                        final List<EnchantData.Enchantment> enchantments = new ArrayList<>();
                        for (int group = 0; group < 3; group++) {
                            final int count = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                            for (int j = 0; j < count; j++) {
                                final int enchant = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                                final int enchantLevel =
                                        Byte.toUnsignedInt(wrapper.read(Types.BYTE));
                                enchantments.add(new EnchantData.Enchantment(enchant, enchantLevel));
                            }
                        }
                        wrapper.read(BedrockTypes.STRING);
                        final int netId = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
                        options.add(new EnchantData(cost, enchantments, netId));
                    }
                    if (wrapper.user().get(InventoryTracker.class).getCurrentContainer()
                            instanceof EnchantmentContainer enchantment) {
                        enchantment.setEnchantData(options);
                    }
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.ITEM_STACK_RESPONSE,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final InventoryRequestTracker tracker =
                            wrapper.user().get(InventoryRequestTracker.class);
                    for (var response : wrapper.read(InventoryTypes.ITEM_STACK_RESPONSES)) {
                        tracker.handleResponse(response);
                    }
                });
        protocol.registerClientbound(
                ClientboundBedrockPackets.PLAYER_ARMOR_DAMAGE,
                ClientboundPackets26_3.SET_EQUIPMENT,
                wrapper -> {
                    if (!wrapper.user()
                            .get(GameSessionStorage.class)
                            .isInventoryServerAuthoritative()) {
                        wrapper.cancel();
                        return;
                    }
                    final int size = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // size
                    if (size <= 0) {
                        wrapper.cancel();
                        return;
                    }
                    final Container armorContainer =
                            wrapper.user().get(InventoryTracker.class).getArmorContainer();

                    wrapper.write(
                            Types.VAR_INT,
                            wrapper.user()
                                    .get(EntityTracker.class)
                                    .getClientPlayer()
                                    .javaId()); // entity id
                    for (int i = 0; i < size; i++) {
                        final int rawArmorSlot = wrapper.read(BedrockTypes.VAR_INT); // armor slot
                        final SharedTypes_Legacy_ArmorSlot armorSlot =
                                SharedTypes_Legacy_ArmorSlot.getByValue(rawArmorSlot);
                        if (armorSlot
                                == null) { // Bedrock client ignores the whole packet if an unknown
                            // armor slot is sent
                            ViaBedrock.getPlatform()
                                    .getLogger()
                                    .log(
                                            Level.WARNING,
                                            "Unknown SharedTypes_Legacy_ArmorSlot: "
                                                    + rawArmorSlot);
                            wrapper.cancel();
                            return;
                        }
                        final short damage = wrapper.read(BedrockTypes.SHORT_LE); // damage

                        final BedrockItem item =
                                armorSlot.getValue() < armorContainer.size()
                                        ? armorContainer.getItem(armorSlot.getValue())
                                        : BedrockItem.empty();
                        if (item.tag() == null) {
                            item.setTag(new CompoundTag());
                        }
                        item.tag().putInt("Damage", damage);

                        final EquipmentSlot equipmentSlot =
                            switch (armorSlot) {
                            case Head -> EquipmentSlot.HEAD;
                            case Torso -> EquipmentSlot.CHEST;
                            case Legs -> EquipmentSlot.LEGS;
                            case Feet -> EquipmentSlot.FEET;
                            case Body -> EquipmentSlot.BODY;
                        };
                        wrapper.write(
                                Types.BYTE,
                                (byte)
                                        (equipmentSlot.ordinal()
                                                | (i < (size - 1) ? Byte.MIN_VALUE : 0))); // slot
                        wrapper.write(
                                VersionedTypes.V26_3.item,
                                wrapper.user().get(ItemRewriter.class).javaItem(item)); // item
                    }
                });

        protocol.registerServerbound(
                ServerboundPackets26_3.BUNDLE_ITEM_SELECTED,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final int slot = wrapper.read(Types.VAR_INT);
                    final int selectedItem = wrapper.read(Types.VAR_INT);
                    final InventoryTracker inventory = wrapper.user().get(InventoryTracker.class);
                    final Container screen = inventory.getCurrentContainer() != null
                            ? inventory.getCurrentContainer() : inventory.getInventoryContainer();
                    if (inventory.getPendingCloseContainer() != null
                            || slot < 0 || slot > Short.MAX_VALUE || selectedItem < -1) {
                        return;
                    }
                    final InventoryRequestTracker requests = wrapper.user().get(InventoryRequestTracker.class);
                    if (requests.hasPending()) {
                        if (!requests.queueBundleSelection(screen, (short) slot, selectedItem)) {
                            PacketFactory.sendJavaContainerSetContent(wrapper.user(), screen);
                        }
                    } else {
                        screen.selectBundleItem((short) slot, selectedItem);
                    }
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.CONTAINER_CLICK,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final int containerId = wrapper.read(Types.VAR_INT); // container id
                    final int revision = wrapper.read(Types.VAR_INT); // revision
                    final short slot = wrapper.read(Types.SHORT); // slot
                    final byte button = wrapper.read(Types.BYTE); // button
                    final ContainerInput action =
                            ContainerInput.values()[wrapper.read(Types.VAR_INT)]; // action

                    final InventoryTracker inventoryTracker =
                            wrapper.user().get(InventoryTracker.class);
                    wrapper.user().get(InventoryRequestTracker.class).keepPlayerInventoryOpen();
                    final var screens = wrapper.user().get(PlayerInventoryScreenTracker.class);
                    if (containerId == 0 && screens != null && screens.ownsClose() && !screens.acceptsClicks()) {
                        PacketFactory.sendJavaContainerSetContent(wrapper.user(), inventoryTracker.getInventoryContainer());
                        return;
                    }
                    if (inventoryTracker.getPendingCloseContainer() != null) {
                        wrapper.cancel();
                        return;
                    }
                    final Container container =
                            inventoryTracker.getContainerServerbound((byte) containerId);
                    if (wrapper.user().get(InventoryRequestTracker.class).isWaitingForDragClose()) {
                        return;
                    }
                    final InventoryRequestTracker requestTracker =
                            wrapper.user().get(InventoryRequestTracker.class);
                    final var nativeContainer = wrapper.user().get(NativeContainerUiState.class);
                    if (nativeContainer != null && nativeContainer.blocksVanillaClicks()) {
                        if (container != null) {
                            PacketFactory.sendJavaContainerSetContent(wrapper.user(), container);
                        }
                        return;
                    }
                    if (requestTracker.isRecoveringLegacyOffhand()) {
                        return;
                    }
                    if (container == null) {
                        if (containerId == ContainerID.CONTAINER_ID_INVENTORY.getValue()) {
                            final boolean requestOpen = !requestTracker.isWaitingForInventoryOpen();
                            if (!requestTracker.queueInventoryOpenClick(
                                    revision, slot, button, action)) {
                                PacketFactory.sendJavaContainerSetContent(
                                        wrapper.user(), inventoryTracker.getInventoryContainer());
                                return;
                            }
                            if (requestOpen) {
                                final PacketWrapper interact = PacketWrapper.create(
                                        ServerboundBedrockPackets.INTERACT, wrapper.user());
                                interact.write(Types.UNSIGNED_BYTE,
                                        (short) InteractPacketPayload_Action.OpenInventory.getValue());
                                interact.write(BedrockTypes.UNSIGNED_VAR_LONG,
                                        wrapper.user().get(EntityTracker.class).getClientPlayer().runtimeId());
                                interact.write(BedrockTypes.OPTIONAL_POSITION_3F, null);
                                interact.sendToServer(BedrockProtocol.class);
                            }
                        }

                        wrapper.cancel();
                        return;
                    }
                    if (requestTracker.hasPending() || requestTracker.isWaitingForLegacyOffhand()) {
                        if (!requestTracker.queueClick(container, revision, slot, button, action)) {
                            PacketFactory.sendJavaContainerSetContent(wrapper.user(), container);
                        }
                        return;
                    }
                    if (handleLegacyOffhandClick(wrapper.user(), container, slot, button, action)) {
                        return;
                    }
                    if (!container.handleClick(revision, slot, button, action)) {
                        if (container.type() != ContainerType.INVENTORY) {
                            PacketFactory.sendJavaContainerSetContent(
                                    wrapper.user(), inventoryTracker.getInventoryContainer());
                        }
                        PacketFactory.sendJavaContainerSetContent(wrapper.user(), container);
                    }
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.RECIPE_BOOK_CHANGE_SETTINGS,
                ServerboundBedrockPackets.SET_PLAYER_FURNACE_OPTIONS,
                InventoryPackets::handleJavaRecipeBookSettings);
        protocol.registerServerbound(
                ServerboundPackets26_3.PLACE_RECIPE,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final int containerId = wrapper.read(Types.VAR_INT);
                    final int displayId = wrapper.read(Types.VAR_INT);
                    final boolean maxItems = wrapper.read(Types.BOOLEAN);
                    final InventoryTracker inventory = wrapper.user().get(InventoryTracker.class);
                    final Container container = inventory.getContainerServerbound((byte) containerId);
                    if (container instanceof CraftingTableContainer
                            || container instanceof InventoryContainer || container instanceof FurnaceContainer) {
                        final CraftingDataTracker recipes =
                                wrapper.user().get(CraftingDataTracker.class);
                        final CraftingDataStorage recipe = recipes.getDisplayedRecipe(displayId);
                        final boolean compatible = recipe != null && (container instanceof FurnaceContainer furnace
                                ? furnace.acceptsRecipe(recipe) : "crafting_table".equals(recipe.recipe().getRecipeTag()));
                        final boolean placed = compatible && switch (container) {
                            case CraftingTableContainer table -> table.handleRecipePlacement(recipe, maxItems);
                            case FurnaceContainer furnace -> furnace.handleRecipePlacement(recipe, maxItems);
                            case InventoryContainer player -> player.handleRecipePlacement(recipe, maxItems);
                            default -> false;
                        };
                        if (placed) {
                            return;
                        }
                        PacketFactory.sendJavaContainerSetContent(wrapper.user(), container);
                        if (container != inventory.getInventoryContainer()) {
                            PacketFactory.sendJavaContainerSetContent(
                                    wrapper.user(), inventory.getInventoryContainer());
                        }
                        if (compatible) {
                            recipes.sendJavaGhostRecipe(wrapper.user(), containerId, displayId);
                        }
                    }
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.CONTAINER_BUTTON_CLICK,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final int containerId = wrapper.read(Types.VAR_INT);
                    final int button = wrapper.read(Types.VAR_INT);
                    final InventoryTracker tracker = wrapper.user().get(InventoryTracker.class);
                    if (tracker.getPendingCloseContainer() != null) {
                        return;
                    }
                    final Container container = tracker.getContainerServerbound((byte) containerId);
                    if (container == null) {
                        return;
                    }
                    final InventoryRequestTracker requestTracker = wrapper.user().get(InventoryRequestTracker.class);
                    if (requestTracker.isRecoveringLegacyOffhand()) {
                        return;
                    }
                    if (requestTracker.hasPending() || requestTracker.isWaitingForLegacyOffhand()) {
                        if (!requestTracker.queueButtonClick(container, button)) {
                            PacketFactory.sendJavaContainerSetContent(wrapper.user(), container);
                        }
                        return;
                    }
                    if (!container.handleButtonClick(button)) {
                        PacketFactory.sendJavaContainerSetContent(wrapper.user(), container);
                    }
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.SET_BEACON,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final int primary =
                            wrapper.read(Types.BOOLEAN) ? wrapper.read(Types.VAR_INT) : -1;
                    final int secondary =
                            wrapper.read(Types.BOOLEAN) ? wrapper.read(Types.VAR_INT) : -1;
                    if (wrapper.user().get(InventoryTracker.class).getCurrentContainer()
                            instanceof BeaconContainer beacon) {
                        beacon.updateEffects(primary, secondary);
                    }
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.RENAME_ITEM,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final String name = wrapper.read(Types.STRING);
                    if (wrapper.user().get(InventoryTracker.class).getCurrentContainer()
                            instanceof AnvilContainer anvil) {
                        anvil.setRenameText(name);
                    } else if (wrapper.user().get(InventoryTracker.class).getCurrentContainer()
                            instanceof CartographyContainer cartography) {
                        cartography.setRenameText(name);
                    }
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.CONTAINER_SLOT_STATE_CHANGED,
                ServerboundBedrockPackets.TOGGLE_CRAFTER_SLOT_REQUEST,
                wrapper -> {
                    final int slot = wrapper.read(Types.VAR_INT);
                    final int windowId = wrapper.read(Types.VAR_INT);
                    final boolean enabled = wrapper.read(Types.BOOLEAN);
                    final Container container =
                            wrapper.user()
                                    .get(InventoryTracker.class)
                                    .getContainerServerbound((byte) windowId);
                    if (!(container instanceof CrafterContainer) || slot < 0 || slot >= 9) {
                        wrapper.cancel();
                        return;
                    }
                    wrapper.write(BedrockTypes.INT_LE, container.position().x());
                    wrapper.write(BedrockTypes.INT_LE, container.position().y());
                    wrapper.write(BedrockTypes.INT_LE, container.position().z());
                    wrapper.write(Types.UNSIGNED_BYTE, (short) slot);
                    wrapper.write(Types.BOOLEAN, !enabled);
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.SET_CREATIVE_MODE_SLOT,
                null,
                InventoryPackets::handleCreativeSlotPacket);
        protocol.registerServerbound(
                ServerboundPackets26_3.CUSTOM_CLICK_ACTION,
                ServerboundBedrockPackets.MODAL_FORM_RESPONSE,
                wrapper -> {
                    final String id = wrapper.read(Types.STRING); // id
                    final CompoundTag payload =
                            (CompoundTag) wrapper.read(Types.CUSTOM_CLICK_ACTION_TAG); // payload
                    if (id.startsWith(CartographyContainer.NAME_RESPONSE_PREFIX)) {
                        wrapper.cancel();
                        if (wrapper.user().get(InventoryTracker.class).getCurrentContainer() instanceof CartographyContainer cartography) {
                            cartography.handleNameResponse(id, payload);
                        }
                        return;
                    }
                    if (NpcDialoguePackets.handleResponse(wrapper, id, payload)) {
                        return;
                    }
                    if (DataDrivenUiPackets.handleResponse(wrapper, id, payload)) {
                        return;
                    }
                    if (handleServerSettingsClick(wrapper, id, payload)) {
                        return;
                    }
                    final InventoryTracker inventoryTracker =
                            wrapper.user().get(InventoryTracker.class);
                    if (inventoryTracker.getCurrentForm() == null) {
                        wrapper.cancel();
                        return;
                    }

                    final Form form = inventoryTracker.getCurrentForm().right();
                    final int formId = inventoryTracker.getCurrentForm().leftInt();
                    if (!id.equals("viabedrock:form/" + formId)) {
                        wrapper.cancel();
                        return;
                    }

                    if ((form instanceof CustomForm || form instanceof ActionForm) && payload.getBoolean("fallback", false)) {
                        inventoryTracker.setCurrentFormTextLimits(List.of());
                        wrapper.cancel();
                        final Dialog dialog = createFormDialog(wrapper.user(), formId, form, null);
                        final PacketWrapper fallback = PacketWrapper.create(ClientboundPackets26_3.SHOW_DIALOG, wrapper.user());
                        fallback.write(Types.TRUSTED_COMPOUND_TAG_HOLDER, Holder.of((CompoundTag) DialogSerializer.V1_21_6
                                .getDirectCodec().serialize(NbtConverter_v1_21_5.INSTANCE, dialog).get()));
                        fallback.send(BedrockProtocol.class);
                        return;
                    }
                    final List<Integer> textLimits = inventoryTracker.getCurrentFormTextLimits();
                    inventoryTracker.setCurrentForm(null);
                    if (form instanceof ActionForm && payload.contains("text_values")) {
                        // A native action form submits its authored text values as a JSON string array.
                        final String response = actionTextResponse(payload, textLimits);
                        wrapper.write(BedrockTypes.UNSIGNED_VAR_INT, formId); // id
                        wrapper.write(Types.BOOLEAN, response != null); // has response
                        if (response != null) {
                            wrapper.write(BedrockTypes.STRING, response + '\n'); // response
                        }
                        wrapper.write(Types.BOOLEAN, response == null); // has cancel reason
                        if (response == null) {
                            wrapper.write(Types.BYTE, (byte) ModalFormCancelReason.UserClosed.getValue()); // cancel reason
                        }
                        return;
                    }
                    if (payload.contains("exit") && payload.getBoolean("exit")) {
                        wrapper.write(BedrockTypes.UNSIGNED_VAR_INT, formId); // id
                        wrapper.write(Types.BOOLEAN, false); // has response
                        wrapper.write(Types.BOOLEAN, true); // has cancel reason
                        wrapper.write(
                                Types.BYTE,
                                (byte)
                                        ModalFormCancelReason.UserClosed
                                                .getValue()); // cancel reason
                        return;
                    }

                    if (form instanceof ModalForm modalForm) {
                        modalForm.setClickedButton(payload.getInt("button_id"));
                    } else if (form instanceof ActionForm actionForm) {
                        actionForm.setClickedButton(payload.getInt("button_id"));
                    } else if (form instanceof CustomForm customForm) {
                        for (int elementIndex = 0;
                                elementIndex < customForm.getElements().length;
                                elementIndex++) {
                            final String inputKey = String.valueOf(elementIndex);
                            if (!payload.contains(inputKey)) {
                                continue;
                            }
                            final FormElement element = customForm.getElements()[elementIndex];
                            if (element instanceof CheckboxFormElement checkbox) {
                                checkbox.setChecked(payload.getBoolean(inputKey));
                            } else if (element instanceof DropdownFormElement dropdown) {
                                dropdown.setSelected(Integer.parseInt(payload.getString(inputKey)));
                            } else if (element instanceof SliderFormElement slider) {
                                slider.setCurrent(payload.getFloat(inputKey));
                            } else if (element instanceof StepSliderFormElement stepSlider) {
                                stepSlider.setSelected(
                                        Integer.parseInt(payload.getString(inputKey)));
                            } else if (element instanceof TextFieldFormElement textField) {
                                textField.setValue(payload.getString(inputKey));
                            }
                        }
                    } else {
                        throw new IllegalArgumentException(
                                "Unhandled form type: " + form.getClass().getSimpleName());
                    }

                    wrapper.write(BedrockTypes.UNSIGNED_VAR_INT, formId); // id
                    wrapper.write(Types.BOOLEAN, true); // has response
                    wrapper.write(BedrockTypes.STRING, formResponse(form) + '\n'); // response
                    wrapper.write(Types.BOOLEAN, false); // has cancel reason
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.CONTAINER_CLOSE,
                ServerboundBedrockPackets.CONTAINER_CLOSE,
                new PacketHandlers() {
                    @Override
                    protected void register() {
                        map(Types.VAR_INT, Types.BYTE); // container id
                        create(Types.BYTE, (byte) ContainerType.NONE.getValue()); // type
                        create(Types.BOOLEAN, false); // server initiated
                        handler(
                                wrapper -> {
                                    final InventoryTracker inventoryTracker =
                                            wrapper.user().get(InventoryTracker.class);
                                    final byte containerId = wrapper.get(Types.BYTE, 0);
                                    final var screens = wrapper.user().get(PlayerInventoryScreenTracker.class);
                                    if (containerId == 0 && screens != null && screens.ownsClose()) {
                                        wrapper.cancel();
                                        return;
                                    }
                                    final CommandBlockSession command = wrapper.user().get(CommandBlockSession.class);
                                    if (command != null && command.matches(containerId)) {
                                        command.beginClose();
                                        return;
                                    }
                                    final Container container =
                                            inventoryTracker.getContainerServerbound(containerId);
                                    if (container == null) {
                                        if (containerId == ContainerID.CONTAINER_ID_INVENTORY.getValue()) {
                                            wrapper.user().get(InventoryRequestTracker.class)
                                                    .clearQueuedScreenInteractions();
                                        }
                                        wrapper.cancel();
                                        return;
                                    }

                                    wrapper.cancel();
                                    handleContainerClose(wrapper.user(), container);
                                });
                    }
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.EDIT_BOOK,
                null,
                wrapper -> {
                    wrapper.cancel();
                    final int slot = wrapper.read(Types.VAR_INT);
                    final int pageCount = wrapper.read(Types.VAR_INT);
                    if (pageCount < 0 || pageCount > 100) {
                        return;
                    }
                    final List<String> pages = new ArrayList<>(pageCount);
                    for (int index = 0; index < pageCount; index++) {
                        final String page = wrapper.read(Types.STRING);
                        if (page.length() > 1024) {
                            return;
                        }
                        pages.add(page);
                    }
                    final String title = wrapper.read(Types.BOOLEAN) ? wrapper.read(Types.STRING) : null;
                    if (title != null && title.length() > 32) {
                        return;
                    }

                    final InventoryContainer inventory = wrapper.user().get(InventoryTracker.class).getInventoryContainer();
                    if (slot != inventory.getSelectedHotbarSlot()) {
                        return;
                    }
                    final BedrockItem book = inventory.getItem(slot);
                    final Integer bookId = wrapper.user().get(ItemRewriter.class).getItems().get("minecraft:writable_book");
                    if (bookId == null || book.identifier() != bookId) {
                        return;
                    }
                    final List<String> previousPages = new ArrayList<>();
                    if (book.tag() != null && book.tag().get("pages") instanceof ListTag<?> existingPages) {
                        for (final Tag page : existingPages) {
                            previousPages.add(page instanceof CompoundTag content ? content.getString("text", "") : "");
                        }
                    }
                    sendBookEdits(wrapper.user(), slot, previousPages, pages, title);
                    final CompoundTag updatedTag = book.tag() == null ? new CompoundTag() : book.tag().copy();
                    final ListTag<CompoundTag> updatedPages = new ListTag<>(CompoundTag.class);
                    for (final String page : pages) {
                        final CompoundTag content = new CompoundTag();
                        content.put("text", new StringTag(page));
                        content.put("photoname", new StringTag(""));
                        updatedPages.add(content);
                    }
                    updatedTag.put("pages", updatedPages);
                    book.setTag(updatedTag);
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.SET_CARRIED_ITEM,
                ServerboundBedrockPackets.MOB_EQUIPMENT,
                wrapper -> {
                    final short slot = wrapper.read(Types.SHORT); // slot
                    final EntityTracker entityTracker = wrapper.user().get(EntityTracker.class);
                    if (entityTracker != null && entityTracker.getClientPlayer() != null) {
                        entityTracker.getClientPlayer().foodUseFeed().stop();
                    }
                    wrapper.user()
                            .get(InventoryTracker.class)
                            .getInventoryContainer()
                            .setSelectedHotbarSlot(slot, wrapper); // slot
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.PICK_ITEM_FROM_BLOCK,
                ServerboundBedrockPackets.BLOCK_PICK_REQUEST,
                wrapper -> {
                    wrapper.passthroughAndMap(
                            Types.BLOCK_POSITION1_14, BedrockTypes.BLOCK_POSITION); // position
                    wrapper.passthrough(Types.BOOLEAN); // include data
                    wrapper.write(
                            Types.UNSIGNED_BYTE,
                            (short)
                                    9); // number of empty hotbar slots (vanilla client always sends
                    // 9)
                });
        protocol.registerServerbound(
                ServerboundPackets26_3.PICK_ITEM_FROM_ENTITY,
                ServerboundBedrockPackets.ENTITY_PICK_REQUEST,
                wrapper -> {
                    final int entityId = wrapper.read(Types.VAR_INT); // entity id
                    final boolean includeData = wrapper.read(Types.BOOLEAN); // include data

                    final Entity entity =
                            wrapper.user().get(EntityTracker.class).getEntityByJid(entityId);
                    if (entity == null) {
                        wrapper.cancel();
                        return;
                    }

                    wrapper.write(BedrockTypes.LONG_LE, entity.uniqueId()); // entity unique id
                    wrapper.write(
                            Types.UNSIGNED_BYTE,
                            (short)
                                    9); // number of empty hotbar slots (vanilla client always sends
                    // 9)
                    wrapper.write(Types.BOOLEAN, includeData); // include data
                });
    }

    private static ContainerTitle containerTitle(final UserConnection user, final ContainerType type, final Entity actor,
                                                final BedrockBlockEntity blockEntity, final String fallback) {
        // Native chest minecart menus use the actor's literal name like generic actor containers.
        if ((type == ContainerType.CONTAINER || type == ContainerType.MINECART_CHEST) && actor != null) {
            final String filtered = actorTitle(actor, ActorDataIds.FILTERED_NAME);
            final String name = filtered.isEmpty() ? actorTitle(actor, ActorDataIds.NAME) : filtered;
            if (!name.isEmpty()) {
                return new ContainerTitle(TextUtil.stringToTextComponent(user.get(ResourcePackStorage.class).getTexts().translate(name)), name, true);
            }
        }
        if (blockEntity != null && blockEntity.tag().get("CustomName") instanceof StringTag customName) {
            final String raw = customName.getValue();
            return new ContainerTitle(TextUtil.stringToTextComponent(user.get(ResourcePackStorage.class).getTexts().translate(raw)), raw, false);
        }
        // Bedrock-only keys such as container.repairAndDisenchant fall back to the pack's text on Java clients.
        final ResourcePackStorage resources = user.get(ResourcePackStorage.class);
        final String bedrockText = resources == null ? fallback : resources.getTexts().lookup().apply(fallback);
        final TranslationComponent title = new TranslationComponent(fallback);
        if (!fallback.equals(bedrockText)) {
            title.setFallback(bedrockText);
        }
        return new ContainerTitle(title, fallback, true);
    }

    /**
     * The native client sizes an actor's generic container from its bounded positive CONTAINER_SIZE metadata.
     * Standard 27/54-slot containers keep their existing families; other sizes use the variable-size presentation.
     */
    static int actorContainerSize(final Entity actor) {
        final var data = actor == null ? null : actor.entityData().get(ActorDataIds.CONTAINER_SIZE);
        if (data == null || data.dataType() != EntityDataTypesBedrock.INT || !(data.value() instanceof Integer size)
                || size < ContainerUi.Kind.MIN_LOGICAL_SLOTS || size > ContainerUi.Kind.MAX_LOGICAL_SLOTS) {
            return -1;
        }
        return size;
    }

    private static String actorTitle(final Entity actor, final ActorDataIds field) {
        final var data = actor.entityData().get(field);
        return data != null && data.dataType() == EntityDataTypesBedrock.STRING && data.value() instanceof String value ? value : "";
    }

    static ContainerUi.Kind nativeContainerKind(final ContainerType type, final String blockTag, final int size) {
        return switch (type) {
            case CONTAINER -> {
                if (size == 54) {
                    yield ContainerUi.Kind.CHEST_6_ROWS;
                }
                if (size != 27) {
                    yield null;
                }
                yield CustomBlockTags.BARREL.equals(blockTag) ? ContainerUi.Kind.BARREL
                        : CustomBlockTags.SHULKER_BOX.equals(blockTag) ? ContainerUi.Kind.SHULKER_BOX
                        : CustomBlockTags.ENDER_CHEST.equals(blockTag) ? ContainerUi.Kind.ENDER_CHEST
                        : ContainerUi.Kind.CHEST_3_ROWS;
            }
            case MINECART_CHEST, CHEST_BOAT -> size == 27 ? ContainerUi.Kind.CHEST_3_ROWS : null;
            case HOPPER, MINECART_HOPPER -> size == 5 ? ContainerUi.Kind.HOPPER : null;
            case DISPENSER -> size == 9 ? ContainerUi.Kind.DISPENSER : null;
            case DROPPER -> size == 9 ? ContainerUi.Kind.DROPPER : null;
            case BREWING_STAND -> size == 5 ? ContainerUi.Kind.BREWING_STAND : null;
            default -> null;
        };
    }

    static void sendNativeContainerPresentation(final PacketWrapper wrapper, final ContainerUi.Kind kind, final ContainerUi.Title title) {
        final var channels = wrapper.user().get(ChannelStorage.class);
        final boolean workstations = kind == ContainerUi.Kind.BREWING_STAND;
        final boolean families = channels.hasChannel(NativeContainerMessage.FAMILIES_CHANNEL);
        if (kind == null || workstations && (!channels.hasChannel(NativeContainerMessage.WORKSTATIONS_CHANNEL)
                || !channels.hasChannel(NativeContainerData.CHANNEL)) || !workstations && !families && !kind.legacy()) {
            return;
        }
        final boolean nativeActions = !workstations && channels.hasChannel(NativeContainerMessage.CURRENT_CHANNEL)
                && channels.hasChannel(net.raphimc.viabedrock.api.model.NativeContainerStatus.CHANNEL)
                && NativeStorageContainers.matches(wrapper.user().get(InventoryTracker.class).getCurrentContainer(), kind);
        // A logical container presents its high slots only through the item channel and count-one actions.
        if (kind.logical() && (!families || !nativeActions || !channels.hasChannel(NativeContainerItems.CHANNEL)
                || !wrapper.user().get(GameSessionStorage.class).isInventoryServerAuthoritative())) {
            return;
        }
        if (!workstations && !families && !nativeActions && !channels.hasChannel(NativeContainerMessage.CHANNEL)) {
            return;
        }
        final var resources = wrapper.user().get(ResourcePackStorage.class);
        // Every container channel version requires a confirmed frontend program; otherwise the vanilla menu remains.
        final int context = resources.getUiContextGeneration();
        if (context == 0) {
            return;
        }
        final var state = wrapper.user().get(NativeContainerUiState.class);
        final var ui = resources.getContainerUi();
        final Container container = workstations ? wrapper.user().get(InventoryTracker.class).getCurrentContainer() : null;
        if (workstations && (!(container instanceof BrewingStandContainer)
                || Byte.toUnsignedInt(container.javaContainerId()) != wrapper.get(Types.VAR_INT, 0))) {
            return;
        }
        final int containerSlots = kind.logical() ? wrapper.user().get(InventoryTracker.class).getCurrentContainer().size()
                : kind.containerSlots();
        final var message = nativeActions ? state.prepareActions(context, wrapper.get(Types.VAR_INT, 0), kind, containerSlots, title, ui,
                value -> wrapper.user().get(GameSessionStorage.class).isInventoryServerAuthoritative()
                        ? net.raphimc.viabedrock.api.model.container.NativeContainerActionBackend.create(wrapper.user(), value)
                        : net.raphimc.viabedrock.api.model.container.NativeContainerLegacyActions.create(wrapper.user(), value))
                : state.prepare(context, wrapper.get(Types.VAR_INT, 0), kind, title, ui, workstations ? nativeContainerData(container) : List.of());
        if (message == null) {
            return;
        }
        wrapper.send(BedrockProtocol.class);
        wrapper.cancel();
        final PacketWrapper presentation = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
        presentation.write(Types.STRING, workstations ? NativeContainerMessage.WORKSTATIONS_CHANNEL : families ? NativeContainerMessage.FAMILIES_CHANNEL
                : nativeActions ? NativeContainerMessage.CURRENT_CHANNEL : NativeContainerMessage.CHANNEL);
        presentation.write(workstations ? NativeContainerMessage.WORKSTATIONS_TYPE : families ? NativeContainerMessage.FAMILIES_TYPE
                : nativeActions ? NativeContainerMessage.CURRENT_TYPE : NativeContainerMessage.TYPE, message);
        presentation.send(BedrockProtocol.class);
        if (kind.logical()) {
            PacketFactory.sendNativeContainerItems(wrapper.user(), wrapper.user().get(InventoryTracker.class).getCurrentContainer());
        }
    }

    private static List<Integer> nativeContainerData(final Container container) {
        return List.of(container.getData().getOrDefault(0, 0), container.getData().getOrDefault(1, 0), container.getData().getOrDefault(2, 0));
    }

    /**
     * Java dialog buttons draw one line, and a raw line break renders as a glyph. Bedrock form buttons show each line,
     * so servers often put a subtitle such as a player count on a second line. Join the lines with a space instead.
     */
    static TextComponent buttonLabel(final String text) {
        return TextUtil.stringToTextComponent(text.replaceAll("[ \\t]*(?:\\R[ \\t]*)+", " "));
    }

    private static Dialog createFormDialog(final UserConnection user, final int id, final Form form,
            final ServerFormUi.Presentation presentation) {
        return createFormDialog(user, "form/" + id, form, presentation);
    }

    private static Dialog createFormDialog(final UserConnection user, final String responsePath, final Form form,
            final ServerFormUi.Presentation presentation) {
        final ResourcePackStorage resourcePackStorage = user.get(ResourcePackStorage.class);
        final Identifier responseIdentifier = Identifier.of("viabedrock", responsePath);
        final CompoundTag exitButtonAdditions = new CompoundTag();
        exitButtonAdditions.putBoolean("exit", true);
        final ActionButton exitButton =
                new ActionButton(
                        new StringComponent(
                                resourcePackStorage.getTexts().get("gui.close")),
                        DIALOG_BUTTON_WIDTH,
                        new CustomAllAction(responseIdentifier, exitButtonAdditions));

        final Dialog dialog;
        if (form instanceof ModalForm modalForm) {
            final MultiActionDialog actionDialog =
                    new MultiActionDialog(
                            TextUtil.stringToTextComponent(form.getTitle()),
                            true,
                            false,
                            AfterAction.CLOSE,
                            new ArrayList<>(),
                            new ArrayList<>(),
                            new ArrayList<>(),
                            exitButton,
                            1);
            addTextToDialog(user, actionDialog, modalForm.getText());
            final CompoundTag button1Additions = new CompoundTag();
            button1Additions.putInt("button_id", 0);
            actionDialog
                    .getActions()
                    .add(
                            new ActionButton(
                                    buttonLabel(modalForm.getButton1()),
                                    DIALOG_BUTTON_WIDTH,
                                    new CustomAllAction(
                                            responseIdentifier, button1Additions)));
            final CompoundTag button2Additions = new CompoundTag();
            button2Additions.putInt("button_id", 1);
            actionDialog
                    .getActions()
                    .add(
                            new ActionButton(
                                    buttonLabel(modalForm.getButton2()),
                                    DIALOG_BUTTON_WIDTH,
                                    new CustomAllAction(
                                            responseIdentifier, button2Additions)));
            dialog = actionDialog;
        } else if (form instanceof ActionForm actionForm) {
            if (actionForm.getElements().length == 0) { // Text only form
                final NoticeDialog noticeDialog =
                        new NoticeDialog(
                                TextUtil.stringToTextComponent(presentation == null ? form.getTitle() : presentation.title()),
                                true,
                                false,
                                AfterAction.CLOSE,
                                new ArrayList<>(),
                                new ArrayList<>(),
                                exitButton);
                addTextToDialog(user, noticeDialog, actionForm.getText());
                dialog = noticeDialog;
            } else {
                final MultiActionDialog actionDialog =
                        new MultiActionDialog(
                                TextUtil.stringToTextComponent(presentation == null ? form.getTitle() : presentation.title()),
                                true,
                                false,
                                AfterAction.CLOSE,
                                new ArrayList<>(),
                                new ArrayList<>(),
                                new ArrayList<>(),
                                exitButton,
                                1);
                addTextToDialog(user, actionDialog, presentation == null ? actionForm.getText() : presentation.content());
                int buttonIndex = 0;
                for (int elementIndex = 0;
                        elementIndex < actionForm.getElements().length;
                        elementIndex++) {
                    final FormElement element = actionForm.getElements()[elementIndex];
                    if (element instanceof ButtonFormElement button) {
                        final int sourceIndex = buttonIndex++;
                        if (presentation != null && !presentation.buttons().containsKey(sourceIndex)) {
                            continue;
                        }
                        final CompoundTag buttonAdditions = new CompoundTag();
                        buttonAdditions.putInt("button_id", sourceIndex);
                        actionDialog
                                .getActions()
                                .add(
                                        new ActionButton(
                                                buttonLabel(presentation == null || presentation.buttons().get(sourceIndex).isBlank()
                                                                ? button.getText() : presentation.buttons().get(sourceIndex)),
                                                DIALOG_BUTTON_WIDTH,
                                                new CustomAllAction(
                                                        responseIdentifier,
                                                        buttonAdditions)));
                    } else if (element instanceof HeaderFormElement header) {
                        actionDialog
                                .getActions()
                                .add(
                                        new ActionButton(
                                                buttonLabel(header.getText()),
                                                new StringComponent(
                                                        DIALOG_FAKE_BUTTON_TEXT),
                                                DIALOG_FAKE_BUTTON_WIDTH,
                                                exitButton.getAction()));
                    } else if (element instanceof LabelFormElement label) {
                        actionDialog
                                .getActions()
                                .add(
                                        new ActionButton(
                                                buttonLabel(label.getText()),
                                                new StringComponent(
                                                        DIALOG_FAKE_BUTTON_TEXT),
                                                DIALOG_FAKE_BUTTON_WIDTH,
                                                exitButton.getAction()));
                    } else if (element instanceof DividerFormElement) {
                        // No op
                    } else {
                        throw new IllegalArgumentException(
                                "Unhandled form element type: "
                                        + element.getClass().getSimpleName());
                    }
                }
                dialog = actionDialog;
            }
        } else if (form instanceof CustomForm customForm) {
            final MultiActionDialog actionDialog =
                    new MultiActionDialog(
                            TextUtil.stringToTextComponent(form.getTitle()),
                            true,
                            false,
                            AfterAction.CLOSE,
                            new ArrayList<>(),
                            new ArrayList<>(),
                            new ArrayList<>(),
                            exitButton,
                            1);
            for (int elementIndex = 0;
                    elementIndex < customForm.getElements().length;
                    elementIndex++) {
                final FormElement element = customForm.getElements()[elementIndex];
                final String inputKey = String.valueOf(elementIndex);
                if (element instanceof CheckboxFormElement checkbox) {
                    final BooleanInput booleanInput =
                            new BooleanInput(
                                    TextUtil.stringToTextComponent(checkbox.getText()));
                    booleanInput.setInitial(checkbox.getDefaultValue());
                    actionDialog.getInputs().add(new Input(inputKey, booleanInput));
                } else if (element instanceof DropdownFormElement dropdown) {
                    final SingleOptionInput singleOptionInput =
                            new SingleOptionInput(
                                    new ArrayList<>(dropdown.getOptions().length),
                                    TextUtil.stringToTextComponent(dropdown.getText()));
                    for (int dropdownIndex = 0;
                            dropdownIndex < dropdown.getOptions().length;
                            dropdownIndex++) {
                        final String option = dropdown.getOptions()[dropdownIndex];
                        singleOptionInput
                                .getOptions()
                                .add(
                                        new SingleOptionInput.Entry(
                                                String.valueOf(dropdownIndex),
                                                TextUtil.stringToTextComponent(option),
                                                dropdownIndex
                                                        == dropdown
                                                                .getDefaultOption()));
                    }
                    actionDialog
                            .getInputs()
                            .add(new Input(inputKey, singleOptionInput));
                } else if (element instanceof SliderFormElement slider) {
                    final NumberRangeInput numberRangeInput =
                            new NumberRangeInput(
                                    TextUtil.stringToTextComponent(slider.getText()),
                                    new NumberRangeInput.Range(
                                            slider.getMin(),
                                            slider.getMax(),
                                            slider.getDefaultValue(),
                                            slider.getStep()));
                    actionDialog.getInputs().add(new Input(inputKey, numberRangeInput));
                } else if (element instanceof StepSliderFormElement stepSlider) {
                    final SingleOptionInput singleOptionInput =
                            new SingleOptionInput(
                                    new ArrayList<>(stepSlider.getSteps().length),
                                    TextUtil.stringToTextComponent(
                                            stepSlider.getText()));
                    for (int stepIndex = 0;
                            stepIndex < stepSlider.getSteps().length;
                            stepIndex++) {
                        final String step = stepSlider.getSteps()[stepIndex];
                        final String stepKey = String.valueOf(stepIndex);
                        singleOptionInput
                                .getOptions()
                                .add(
                                        new SingleOptionInput.Entry(
                                                stepKey,
                                                TextUtil.stringToTextComponent(step),
                                                stepIndex
                                                        == stepSlider
                                                                .getDefaultStep()));
                    }
                    actionDialog
                            .getInputs()
                            .add(new Input(inputKey, singleOptionInput));
                } else if (element instanceof TextFieldFormElement textField) {
                    final TextInput textInput =
                            new TextInput(
                                    TextUtil.stringToTextComponent(
                                            textField.getText()));
                    textInput.setMaxLength(100);
                    textInput.setInitial(textField.getDefaultValue());
                    actionDialog.getInputs().add(new Input(inputKey, textInput));
                } else if (element instanceof HeaderFormElement header) {
                    addTextToDialog(user, actionDialog, header.getText());
                } else if (element instanceof LabelFormElement label) {
                    addTextToDialog(user, actionDialog, label.getText());
                } else if (element instanceof DividerFormElement) {
                    if (user
                            .getProtocolInfo()
                            .protocolVersion()
                            .newerThanOrEqualTo(ProtocolVersion.v1_21_6)) {
                        final TextInput textInput =
                                new TextInput(new StringComponent());
                        textInput.setLabelVisible(false);
                        textInput.setMaxLength(Integer.MAX_VALUE);
                        textInput.setMultiline(new TextInput.MultilineOptions(null, 1));
                        actionDialog.getInputs().add(new Input("dummy", textInput));
                    }
                } else {
                    throw new IllegalArgumentException(
                            "Unhandled form element type: "
                                    + element.getClass().getSimpleName());
                }
            }
            actionDialog
                    .getActions()
                    .add(
                            new ActionButton(
                                    TextUtil.stringToTextComponent(
                                            resourcePackStorage
                                                    .getTexts()
                                                    .get("gui.submit")),
                                    DIALOG_BUTTON_WIDTH,
                                    new CustomAllAction(responseIdentifier, null)));
            dialog = actionDialog;
        } else {
            throw new IllegalArgumentException(
                    "Unhandled form type: " + form.getClass().getSimpleName());
        }
        return dialog;
    }

    private static void sendBookEdits(final UserConnection user, final int slot,
            final List<String> previousPages, final List<String> pages, final String title) {
        for (int index = 0; index < pages.size(); index++) {
            if (index < previousPages.size() && pages.get(index).equals(previousPages.get(index))) {
                continue;
            }
            final PacketWrapper edit = PacketWrapper.create(ServerboundBedrockPackets.BOOK_EDIT, user);
            edit.write(BedrockTypes.VAR_INT, slot);
            edit.write(Types.UNSIGNED_BYTE, (short) (index < previousPages.size() ? 0 : 1));
            edit.write(BedrockTypes.VAR_INT, index);
            edit.write(BedrockTypes.STRING, pages.get(index));
            edit.write(BedrockTypes.STRING, ""); // photo name
            edit.sendToServer(BedrockProtocol.class);
        }
        for (int index = previousPages.size() - 1; index >= pages.size(); index--) {
            final PacketWrapper edit = PacketWrapper.create(ServerboundBedrockPackets.BOOK_EDIT, user);
            edit.write(BedrockTypes.VAR_INT, slot);
            edit.write(Types.UNSIGNED_BYTE, (short) 2); // delete page
            edit.write(BedrockTypes.VAR_INT, index);
            edit.sendToServer(BedrockProtocol.class);
        }
        if (title != null) {
            final PacketWrapper finish = PacketWrapper.create(ServerboundBedrockPackets.BOOK_EDIT, user);
            finish.write(BedrockTypes.VAR_INT, slot);
            finish.write(Types.UNSIGNED_BYTE, (short) 4); // finalize
            finish.write(BedrockTypes.STRING, title);
            finish.write(BedrockTypes.STRING, user.getProtocolInfo().getUsername());
            finish.write(BedrockTypes.STRING, user.get(AuthData.class).getXuid());
            finish.sendToServer(BedrockProtocol.class);
        }
    }

    static void handleUpdateEquip(final PacketWrapper wrapper) throws InformativeException {
        final byte containerId = wrapper.read(Types.BYTE);
        final ContainerType type = ContainerType.getByValue(wrapper.read(Types.BYTE));
        wrapper.read(BedrockTypes.VAR_INT); // Actor metadata supplies the supported inventory layout
        final long uniqueId = wrapper.read(BedrockTypes.VAR_LONG);
        final var tag = wrapper.read(BedrockTypes.NETWORK_TAG);
        if (type != ContainerType.HORSE || !(tag instanceof CompoundTag equipment)) {
            wrapper.cancel();
            return;
        }
        final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByUid(uniqueId);
        openHorseContainer(wrapper, containerId, entity, equipment, null);
    }

    private static void openHorseContainer(final PacketWrapper wrapper, final byte containerId,
                                          final Entity entity, final CompoundTag equipment,
                                          final ContainerOpenContext openContext) {
        final InventoryTracker tracker = wrapper.user().get(InventoryTracker.class);
        if (tracker.getCurrentContainer() instanceof HorseContainer horse
                && entity != null && horse.matches(containerId, entity.uniqueId())) {
            if (equipment != null) {
                horse.updateEquipment(equipment);
            }
            if (openContext != null) {
                tracker.retainCurrentContainerOpenContext(horse, openContext);
            }
            wrapper.cancel();
            return;
        }
        final HorseContainer horse = HorseContainer.create(wrapper.user(), containerId, entity);
        if (horse == null || tracker.isAnyScreenOpen()) {
            PacketFactory.sendBedrockContainerClose(wrapper.user(), containerId, ContainerType.NONE);
            wrapper.cancel();
            return;
        }
        if (equipment != null) {
            horse.updateEquipment(equipment);
        }
        tracker.setCurrentContainer(horse, openContext);
        horse.writeJavaOpen(wrapper);
    }

    static ContainerType vehicleScreenType(final ContainerType type, final Entity entity) {
        if (entity == null || (type != ContainerType.CONTAINER && type != ContainerType.HOPPER)) {
            return type;
        }
        return switch (entity.type()) {
            case "minecraft:chest_boat" -> ContainerType.CHEST_BOAT;
            case "minecraft:chest_minecart" -> ContainerType.MINECART_CHEST;
            case "minecraft:hopper_minecart" -> ContainerType.MINECART_HOPPER;
            default -> type;
        };
    }

    /**
     * The native screen title when the container has no custom name. The vanilla anvil and grindstone screens author
     * container.repair and container.repairAndDisenchant, and the native enchanting screen shows the table's name.
     */
    static String defaultContainerTitle(final ContainerType type, final String blockTag, final int size) {
        final String name = switch (type) {
            case ANVIL -> "repair";
            case GRINDSTONE -> "repairAndDisenchant";
            case ENCHANTMENT -> null;
            case CONTAINER -> CustomBlockTags.BARREL.equals(blockTag) ? "barrel"
                    : CustomBlockTags.SHULKER_BOX.equals(blockTag) ? "shulkerbox"
                    : CustomBlockTags.ENDER_CHEST.equals(blockTag) ? "enderchest"
                    : size == 54 ? "chestDouble" : "chest";
            case CHEST_BOAT -> "chest";
            case MINECART_CHEST -> "minecart";
            case MINECART_HOPPER, HOPPER -> "hopper";
            case WORKBENCH -> "crafting";
            case FURNACE -> "furnace";
            case BLAST_FURNACE -> "blast_furnace";
            case SMOKER -> "smoker";
            case BREWING_STAND -> "brewing";
            case SMITHING_TABLE -> "upgrade";
            case CARTOGRAPHY -> "cartography_table";
            default -> type.name().toLowerCase(java.util.Locale.ROOT);
        };
        return name == null ? "tile.enchanting_table.name" : "container." + name;
    }

    static void handleCreativeSlotPacket(final PacketWrapper wrapper) {
        wrapper.cancel();
        final int javaSlot = wrapper.read(Types.SHORT);
        final Item javaItem = wrapper.read(VersionedTypes.V26_3.lengthPrefixedItem);

        final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
        final InventoryRequestTracker requests = wrapper.user().get(InventoryRequestTracker.class);
        if (requests.hasPending() || requests.isWaitingForLegacyOffhand()
                || requests.isWaitingForInventoryOpen()
                || inventoryTracker.getPendingCloseContainer() != null) {
            if (!requests.queueCreativeSlot(inventoryTracker.getInventoryContainer(), javaSlot, javaItem)) {
                PacketFactory.sendJavaContainerSetContent(wrapper.user(), inventoryTracker.getInventoryContainer());
            }
            return;
        }
        if (!handleCreativeSlot(wrapper.user(), javaSlot, javaItem)) {
            PacketFactory.sendJavaContainerSetContent(wrapper.user(), inventoryTracker.getInventoryContainer());
        }
    }

    public static boolean handleCreativeSlot(final UserConnection user, final int javaSlot, final Item javaItem) {
        final InventoryTracker tracker = user.get(InventoryTracker.class);
        final InventoryContainer inventory = tracker.getInventoryContainer();
        final boolean dropping = javaSlot == -1;
        if ((!dropping && (javaSlot < 5 || javaSlot > 45)) || dropping && javaItem.isEmpty()
                || tracker.getPendingCloseContainer() != null) {
            return false;
        }
        final EntityTracker entities = user.get(EntityTracker.class);
        final var player = entities != null ? entities.getClientPlayer() : null;
        final GameType mode = player != null ? player.gameType() : GameType.Undefined;
        if (!GameTypeRewriter.isCreativeMode(mode, mode == GameType.Default
                ? user.get(GameSessionStorage.class).getLevelGameType() : GameType.Undefined)) {
            return false;
        }
        final Container target = dropping ? inventory : javaSlot < 9 ? tracker.getArmorContainer()
                : javaSlot == 45 ? tracker.getOffhandContainer() : inventory;
        final int slot = dropping ? -1 : target.bedrockSlot(javaSlot);
        final CreativeCatalog.Entry entry = javaItem.isEmpty() ? null
                : user.get(ItemRewriter.class).creativeCatalog().creativeEntry(javaItem);
        if (!javaItem.isEmpty() && (entry == null || javaItem.amount() < 1 || javaItem.amount() > Math.min(255,
                user.get(ItemRewriter.class).maxStackSize(entry.bedrockItem())))) {
            return false;
        }
        final BedrockItem creativeItem = javaItem.isEmpty() ? BedrockItem.empty() : entry.bedrockItem().copy();
        if (!creativeItem.isEmpty()) {
            creativeItem.setAmount(javaItem.amount());
        }
        if (dropping ? creativeItem.itemLockMode() != 0
                : !target.canPlaceItem(slot, creativeItem, creativeItem.amount())) {
            return false;
        }
        final Container current = tracker.getCurrentContainer();
        if (current != null && !(current instanceof InventoryContainer)) {
            return false;
        }
        final BedrockItem previous = dropping ? BedrockItem.empty() : target.getItem(slot);
        if (!dropping && (previous.isEmpty() && creativeItem.isEmpty()
                || previous.amount() == creativeItem.amount()
                    && NativeItemStackData.fromItem(previous).equals(NativeItemStackData.fromItem(creativeItem)))) {
            return true;
        }
        if (current == null) {
            final InventoryRequestTracker requests = user.get(InventoryRequestTracker.class);
            if (!requests.queueCreativeSlot(inventory, javaSlot, javaItem)) {
                return false;
            }
            if (requests.beginInventoryOpen()) {
                requests.openPlayerInventoryTemporarily();
                final PacketWrapper interact = PacketWrapper.create(ServerboundBedrockPackets.INTERACT, user);
                ClientPlayerPackets.writeOpenInventoryInteraction(interact,
                        user.get(EntityTracker.class).getClientPlayer().runtimeId());
                interact.sendToServer(BedrockProtocol.class);
            }
            return true;
        }
        if (!previous.isEmpty() && (previous.netId() == null || !target.canDiscardItem(slot, previous.amount()))) {
            return false;
        }
        final InventoryRequestTracker requests = user.get(InventoryRequestTracker.class);
        final int requestId = requests.nextRequestId();
        final ItemStackRequestInfo request = new ItemStackRequestInfo(requestId,
                creativeSlotActions(target, slot, previous,
                        creativeItem, entry == null ? 0 : entry.netId(), requestId),
                List.of(), TextProcessingEventOrigin.unknown);
        requests.addRequest(new InventoryRequestStorage(request, 0,
                tracker.getHudContainer().copy(), List.of(target.copy())));
        if (!dropping) {
            requests.setPredictingClick(true);
            try {
                target.setItem(slot, creativeItem.copy());
            } finally {
                requests.setPredictingClick(false);
            }
        }
        PacketFactory.sendBedrockInventoryRequest(user, new ItemStackRequestInfo[] {request});
        PacketFactory.sendJavaContainerSetContent(user, inventory);
        return true;
    }

    static List<ItemStackRequestAction> creativeSlotActions(final Container container,
            final int slot, final BedrockItem previous, final BedrockItem creativeItem,
            final int creativeId, final int requestId) {
        final List<ItemStackRequestAction> actions = new ArrayList<>();
        if (!creativeItem.isEmpty()) {
            actions.add(new ItemStackRequestAction.CraftCreativeAction(creativeId, 1));
            actions.add(new ItemStackRequestAction.CraftResultsDeprecatedAction(List.of(creativeItem.copy()), 1));
        }
        if (!previous.isEmpty()) {
            actions.add(new ItemStackRequestAction.DestroyAction(previous.amount(),
                    container.requestSlotInfo(slot, previous.netId())));
        }
        if (!creativeItem.isEmpty()) {
            final ItemStackRequestSlotInfo output = new ItemStackRequestSlotInfo(
                    new FullContainerName(ContainerEnumName.CreatedOutputContainer, null), (byte) 50, requestId);
            if (slot == -1) {
                actions.add(new ItemStackRequestAction.DropAction(creativeItem.amount(), output, false));
            } else {
                actions.add(new ItemStackRequestAction.PlaceAction(creativeItem.amount(), output,
                        container.requestSlotInfo(slot, 0)));
            }
        }
        return actions;
    }

    public static boolean handleLegacyOffhandClick(final UserConnection user, final Container container,
                                                   final short slot, final byte button, final ContainerInput action) {
        final InventoryTracker inventoryTracker = user.get(InventoryTracker.class);
        final InventoryRequestTracker requestTracker = user.get(InventoryRequestTracker.class);
        final BedrockItem cursor = inventoryTracker.getHudContainer().getItem(0);
        final boolean offhandSlotClick = container instanceof InventoryContainer
                && slot == 45 && button == 0 && action == ContainerInput.PICKUP;
        if (!offhandSlotClick && !requestTracker.hasLegacyOffhandCursor()) {
            return false;
        }
        if (user.get(GameSessionStorage.class).isInventoryServerAuthoritative()) {
            return false;
        }
        if (requestTracker.hasLegacyOffhandCursor() && !offhandSlotClick) {
            if (container instanceof InventoryContainer inventory
                    && slot >= 9 && slot < 45 && button == 0 && action == ContainerInput.PICKUP) {
                final int inventorySlot = inventory.bedrockSlot(slot);
                if (!cursor.isEmpty() && inventory.getItem(inventorySlot).isEmpty()) {
                    final BedrockInventoryTransaction transaction =
                            legacyCursorInventoryTransaction(cursor, inventorySlot);
                    requestTracker.awaitLegacyCursorPlacement(cursor, inventorySlot);
                    sendLegacyInventoryTransaction(user, transaction);
                    return true;
                }
            }
            PacketFactory.sendJavaContainerSetContent(user, container);
            return true;
        }
        if (!offhandSlotClick) {
            return false;
        }
        final Container offhandContainer = inventoryTracker.getOffhandContainer();
        final BedrockItem offhand = offhandContainer.getItem(0);
        final BedrockInventoryTransaction transaction;
        if (!cursor.isEmpty() && offhand.isEmpty()) {
            if (!offhandContainer.canPlaceItem(0, cursor, cursor.amount())) {
                PacketFactory.sendJavaContainerSetContent(user, container);
                return true;
            }
            transaction = legacyOffhandTransaction(cursor);
            requestTracker.awaitLegacyOffhand(cursor);
        } else if (cursor.isEmpty() && !offhand.isEmpty()) {
            if (!offhandContainer.canTakeItem(0, offhand.amount())) {
                PacketFactory.sendJavaContainerSetContent(user, container);
                return true;
            }
            transaction = legacyOffhandTakeTransaction(offhand);
            requestTracker.awaitLegacyOffhandTake(offhand);
        } else {
            return false;
        }
        sendLegacyInventoryTransaction(user, transaction);
        return true;
    }

    private static void sendLegacyInventoryTransaction(
            final UserConnection user, final BedrockInventoryTransaction transaction) {
        final PacketWrapper packet = PacketWrapper.create(ServerboundBedrockPackets.INVENTORY_TRANSACTION, user);
        packet.write(user.get(InventoryTransactionRewriter.class).getInventoryTransactionType(), transaction);
        packet.sendToServer(BedrockProtocol.class);
    }

    static BedrockInventoryTransaction legacyCursorInventoryTransaction(
            final BedrockItem cursor, final int inventorySlot) {
        final InventorySource playerUi = new InventorySource(
                InventorySourceType.Container_Inventory,
                ContainerID.CONTAINER_ID_PLAYER_ONLY_UI.getValue(),
                InventorySourceFlags.No_Flag);
        final InventorySource inventory = new InventorySource(
                InventorySourceType.Container_Inventory,
                ContainerID.CONTAINER_ID_INVENTORY.getValue(),
                InventorySourceFlags.No_Flag);
        return new BedrockInventoryTransaction(
                0, null, List.of(
                        new InventoryActionData(playerUi, 0, cursor, BedrockItem.empty()),
                        new InventoryActionData(inventory, inventorySlot, BedrockItem.empty(), cursor)),
                ComplexInventoryTransaction_Type.NormalTransaction,
                new InventoryTransactionData.NormalTransactionData());
    }

    static BedrockInventoryTransaction legacyOffhandTransaction(final BedrockItem cursor) {
        final InventorySource playerUi = new InventorySource(
                InventorySourceType.Container_Inventory,
                ContainerID.CONTAINER_ID_PLAYER_ONLY_UI.getValue(),
                InventorySourceFlags.No_Flag);
        final InventorySource offhand = new InventorySource(
                InventorySourceType.Container_Inventory,
                ContainerID.CONTAINER_ID_OFFHAND.getValue(),
                InventorySourceFlags.No_Flag);
        return new BedrockInventoryTransaction(
                0, null, List.of(
                        new InventoryActionData(playerUi, 0, cursor, BedrockItem.empty()),
                        new InventoryActionData(offhand, 0, BedrockItem.empty(), cursor)),
                ComplexInventoryTransaction_Type.NormalTransaction,
                new InventoryTransactionData.NormalTransactionData());
    }

    static BedrockInventoryTransaction legacyOffhandTakeTransaction(final BedrockItem item) {
        final InventorySource offhand = new InventorySource(
                InventorySourceType.Container_Inventory,
                ContainerID.CONTAINER_ID_OFFHAND.getValue(),
                InventorySourceFlags.No_Flag);
        final InventorySource playerUi = new InventorySource(
                InventorySourceType.Container_Inventory,
                ContainerID.CONTAINER_ID_PLAYER_ONLY_UI.getValue(),
                InventorySourceFlags.No_Flag);
        return new BedrockInventoryTransaction(
                0, null, List.of(
                        new InventoryActionData(offhand, 0, item, BedrockItem.empty()),
                        new InventoryActionData(playerUi, 0, BedrockItem.empty(), item)),
                ComplexInventoryTransaction_Type.NormalTransaction,
                new InventoryTransactionData.NormalTransactionData());
    }

    private static BedrockItem readCreativeItem(final PacketWrapper wrapper, final ItemRewriter itemRewriter)
            throws InformativeException {
        return readCreativeItem(wrapper, itemRewriter.getItems().getOrDefault("minecraft:shield", 0), itemRewriter);
    }

    static BedrockItem readCreativeItem(final PacketWrapper wrapper, final int blockingId, final NetworkItemStackContext context)
            throws InformativeException {
        final int id = wrapper.read(BedrockTypes.VAR_INT);
        final int amount = wrapper.read(BedrockTypes.UNSIGNED_SHORT_LE);
        final int data = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT);
        final int blockRuntimeId = wrapper.read(BedrockTypes.VAR_INT);
        final byte[] userData = wrapper.read(BedrockTypes.BYTE_ARRAY);
        if (id == 0) {
            return BedrockItem.empty();
        }
        final BedrockItem item = context.createNetworkItem(id, (short) data, (byte) amount, blockRuntimeId);
        final ByteBuf buffer = Unpooled.wrappedBuffer(userData);
        try {
            if (!item.isEmpty()) {
                BedrockItemType.readUserData(buffer, item, blockingId);
            }
        } finally {
            buffer.release();
        }
        return item;
    }

    static void addTextToDialog(
            final UserConnection userConnection, final Dialog dialog, final String text) {
        if (dialog.getInputs().isEmpty()) {
            // Java pads each body message like a paragraph, but Bedrock spaces a line break like wrapped text.
            // One message keeps that spacing, and Java breaks its lines at each newline.
            dialog.getBody().add(new PlainMessageBody(TextUtil.stringToTextComponent(text)));
        } else {
            if (userConnection
                    .getProtocolInfo()
                    .protocolVersion()
                    .newerThanOrEqualTo(ProtocolVersion.v1_21_6)) {
                for (String line : BedrockTextUtils.split(text, "\n")) {
                    final TextInput textInput = new TextInput(TextUtil.stringToTextComponent(line));
                    textInput.setMaxLength(Integer.MAX_VALUE);
                    textInput.setMultiline(new TextInput.MultilineOptions(null, 1));
                    dialog.getInputs().add(new Input("dummy", textInput));
                }
            } else { // VB compatibility
                dialog.getInputs()
                        .add(
                                new Input(
                                        "dummy",
                                        new BooleanInput(TextUtil.stringToTextComponent(text))));
            }
        }
    }

    public static void swapOffhand(final UserConnection user) {
        final InventoryTracker inventory = user.get(InventoryTracker.class);
        final InventoryContainer hotbar = inventory.getInventoryContainer();
        final int slot = Byte.toUnsignedInt(hotbar.getSelectedHotbarSlot());
        if (hotbar.getItem(slot).isEmpty() && inventory.getOffhandContainer().getItem(0).isEmpty()) {
            return;
        }
        final InventoryRequestTracker requests = user.get(InventoryRequestTracker.class);
        final short javaSlot = (short) (36 + slot);
        final Container container = inventory.getContainerServerbound((byte) 0);
        if (inventory.getPendingCloseContainer() != null) {
            PacketFactory.sendJavaContainerSetContent(user, hotbar);
            return;
        }
        if (container == null) {
            final boolean open = !requests.isWaitingForInventoryOpen();
            if (!requests.queueInventoryOpenClick(0, javaSlot, (byte) 40, ContainerInput.SWAP)) {
                PacketFactory.sendJavaContainerSetContent(user, hotbar);
                return;
            }
            requests.openPlayerInventoryTemporarily();
            if (open) {
                final PacketWrapper interact = PacketWrapper.create(ServerboundBedrockPackets.INTERACT, user);
                ClientPlayerPackets.writeOpenInventoryInteraction(interact,
                        user.get(EntityTracker.class).getClientPlayer().runtimeId());
                interact.sendToServer(BedrockProtocol.class);
            }
        } else if (requests.hasPending()) {
            if (!requests.queueClick(container, 0, javaSlot, (byte) 40, ContainerInput.SWAP)) {
                PacketFactory.sendJavaContainerSetContent(user, hotbar);
            }
        } else if (!container.handleClick(0, javaSlot, (byte) 40, ContainerInput.SWAP)) {
            PacketFactory.sendJavaContainerSetContent(user, hotbar);
        }
    }

    /**
     * The native settings screen shows a server settings response only while it waits for one, and only as a custom
     * form. A frontend without a confirmed UI program still receives the form and asks for the ordinary controls.
     */
    static void handleServerSettingsResponse(final PacketWrapper wrapper) {
        final int id = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // id
        final String data = wrapper.read(BedrockTypes.STRING); // data
        final ServerSettingsFormStorage settings = wrapper.user().get(ServerSettingsFormStorage.class);
        final ChannelStorage channels = wrapper.user().get(ChannelStorage.class);
        if (settings == null || channels == null || !channels.hasChannel(ServerSettingsFormMessage.CHANNEL)) {
            wrapper.cancel();
            return;
        }
        final ResourcePackStorage resourcePackStorage = wrapper.user().get(ResourcePackStorage.class);
        final Form form;
        try {
            form = FormSerializer.deserialize(FormText.resolve(JsonParser.parseString(data).getAsJsonObject(),
                    resourcePackStorage.getTexts()::translate).toString());
        } catch (final Throwable e) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Error while deserializing server settings form: " + data, e);
            wrapper.cancel();
            return;
        }
        final String formInputs = FormSerializer.serialize(form);
        if (!(form instanceof CustomForm customForm)
                || formInputs.getBytes(StandardCharsets.UTF_8).length > NativeFormMessage.MAX_PAYLOAD_BYTES
                || !settings.receive(id, customForm)) {
            wrapper.cancel();
            return;
        }
        customForm.setTranslator(resourcePackStorage.getTexts()::translate);
        wrapper.write(Types.STRING, ServerSettingsFormMessage.CHANNEL);
        wrapper.write(ServerSettingsFormMessage.TYPE, new ServerSettingsFormMessage(
                resourcePackStorage.getUiContextGeneration(), id, formInputs));
    }

    /**
     * Translates the frontend's settings screen lifetime. Opening it requests the server settings form. Leaving the
     * form submits its values, as leaving the native settings screen does. Closing the settings screen without opening
     * the form sends the native UserClosed cancellation.
     */
    static boolean handleServerSettingsClick(final PacketWrapper wrapper, final String id, final CompoundTag payload) {
        if (!id.equals(ServerSettingsFormMessage.REQUEST_IDENTIFIER) && !id.startsWith(ServerSettingsFormMessage.RESPONSE_PREFIX)) {
            return false;
        }
        wrapper.cancel();
        ServerSettingsFormStorage settings = wrapper.user().get(ServerSettingsFormStorage.class);
        if (settings == null) {
            settings = new ServerSettingsFormStorage();
            wrapper.user().put(settings);
        }
        if (id.equals(ServerSettingsFormMessage.REQUEST_IDENTIFIER)) {
            final ServerSettingsFormStorage.Pending previous = settings.open();
            if (previous != null) {
                sendFormCancel(wrapper.user(), previous.formId());
            }
            PacketWrapper.create(ServerboundBedrockPackets.SERVER_SETTINGS_REQUEST, wrapper.user()).sendToServer(BedrockProtocol.class);
            return true;
        }
        final int formId;
        try {
            formId = Integer.parseInt(id.substring(ServerSettingsFormMessage.RESPONSE_PREFIX.length()));
        } catch (final NumberFormatException invalid) {
            return true;
        }
        final CustomForm form = settings.form(formId);
        if (form == null || payload == null) {
            return true;
        }
        if (payload.getBoolean("fallback", false)) {
            final Dialog dialog = createFormDialog(wrapper.user(), "server_settings/" + formId, form, null);
            final PacketWrapper show = PacketWrapper.create(ClientboundPackets26_3.SHOW_DIALOG, wrapper.user());
            show.write(Types.TRUSTED_COMPOUND_TAG_HOLDER, Holder.of((CompoundTag) DialogSerializer.V1_21_6
                    .getDirectCodec().serialize(NbtConverter_v1_21_5.INSTANCE, dialog).get()));
            show.send(BedrockProtocol.class);
            return true;
        }
        settings.close();
        if (payload.getBoolean("closed", false)) {
            sendFormCancel(wrapper.user(), formId);
            return true;
        }
        applyCustomInputs(form, payload);
        final PacketWrapper response = PacketWrapper.create(ServerboundBedrockPackets.MODAL_FORM_RESPONSE, wrapper.user());
        response.write(BedrockTypes.UNSIGNED_VAR_INT, formId); // id
        response.write(Types.BOOLEAN, true); // has response
        response.write(BedrockTypes.STRING, formResponse(form) + '\n'); // response
        response.write(Types.BOOLEAN, false); // has cancel reason
        response.sendToServer(BedrockProtocol.class);
        return true;
    }

    private static void sendFormCancel(final UserConnection user, final int formId) {
        final PacketWrapper response = PacketWrapper.create(ServerboundBedrockPackets.MODAL_FORM_RESPONSE, user);
        response.write(BedrockTypes.UNSIGNED_VAR_INT, formId); // id
        response.write(Types.BOOLEAN, false); // has response
        response.write(Types.BOOLEAN, true); // has cancel reason
        response.write(Types.BYTE, (byte) ModalFormCancelReason.UserClosed.getValue()); // cancel reason
        response.sendToServer(BedrockProtocol.class);
    }

    private static void applyCustomInputs(final CustomForm customForm, final CompoundTag payload) {
        for (int elementIndex = 0; elementIndex < customForm.getElements().length; elementIndex++) {
            final String inputKey = String.valueOf(elementIndex);
            if (!payload.contains(inputKey)) {
                continue;
            }
            final FormElement element = customForm.getElements()[elementIndex];
            if (element instanceof CheckboxFormElement checkbox) {
                checkbox.setChecked(payload.getBoolean(inputKey));
            } else if (element instanceof DropdownFormElement dropdown) {
                dropdown.setSelected(Integer.parseInt(payload.getString(inputKey)));
            } else if (element instanceof SliderFormElement slider) {
                slider.setCurrent(payload.getFloat(inputKey));
            } else if (element instanceof StepSliderFormElement stepSlider) {
                stepSlider.setSelected(Integer.parseInt(payload.getString(inputKey)));
            } else if (element instanceof TextFieldFormElement textField) {
                textField.setValue(payload.getString(inputKey));
            }
        }
    }

    /**
     * Native clients write a whole-number slider value without a fraction, such as {@code 6}. The forms library
     * serializes the Java float as {@code 6.0}, which servers that compare or parse the raw value can reject.
     */
    static String formResponse(final Form form) {
        if (!(form instanceof CustomForm customForm)) {
            return form.serializeResponse();
        }
        final JsonArray response = JsonParser.parseString(form.serializeResponse()).getAsJsonArray();
        final FormElement[] elements = customForm.getElements();
        for (int index = 0; index < elements.length && index < response.size(); index++) {
            if (elements[index] instanceof SliderFormElement slider) {
                final float value = slider.getCurrent();
                if (value == Math.rint(value) && Math.abs(value) < (1L << 53)) {
                    response.set(index, new JsonPrimitive((long) value));
                }
            }
        }
        return response.toString();
    }

    private InventoryPackets() { }

    private record ContainerTitle(TextComponent caption, String source, boolean localize) {

        private ContainerUi.Title presentation() {
            final String raw = this.source == null ? this.caption.asLegacyFormatString() : this.source;
            return raw.length() <= 8192 ? new ContainerUi.Title(raw, this.localize) : null;
        }
    }

}
