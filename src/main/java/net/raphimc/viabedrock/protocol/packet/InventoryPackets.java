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

import net.raphimc.viabedrock.protocol.storage.GameSessionStorage;

import com.viaversion.viaversion.libs.gson.JsonArray;
import com.viaversion.viaversion.libs.gson.JsonNull;
import com.viaversion.viaversion.libs.gson.JsonObject;
import com.viaversion.viaversion.libs.gson.JsonParser;
import com.viaversion.viaversion.libs.gson.JsonPrimitive;
import net.raphimc.viabedrock.api.resourcepack.ui.ServerFormUi;
import net.raphimc.viabedrock.api.resourcepack.ui.FormText;
import net.raphimc.viabedrock.api.model.NativeFormMessage;
import net.raphimc.viabedrock.api.model.ServerSettingsFormMessage;
import net.raphimc.viabedrock.api.model.NativeContainerMessage;
import net.raphimc.viabedrock.api.resourcepack.ui.ContainerUi;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ByteArrayTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.Tag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.BlockPosition;
import com.viaversion.viaversion.api.minecraft.Holder;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.remapper.PacketHandlers;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.api.type.types.version.VersionedTypes;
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
import net.lenni0451.mcstructs_bedrock.forms.Form;
import net.lenni0451.mcstructs_bedrock.forms.elements.*;
import net.lenni0451.mcstructs_bedrock.forms.serializer.FormSerializer;
import net.lenni0451.mcstructs_bedrock.forms.types.ActionForm;
import net.lenni0451.mcstructs_bedrock.forms.types.CustomForm;
import net.lenni0451.mcstructs_bedrock.forms.types.ModalForm;
import net.lenni0451.mcstructs_bedrock.text.utils.BedrockTextUtils;
import net.raphimc.viabedrock.ViaBedrock;
import net.raphimc.viabedrock.api.model.CommandBlockOpen;
import net.raphimc.viabedrock.api.chunk.BedrockBlockEntity;
import net.raphimc.viabedrock.api.model.container.ChestContainer;
import net.raphimc.viabedrock.api.model.container.NativeStorageContainers;
import net.raphimc.viabedrock.api.model.container.block.HopperContainer;
import net.raphimc.viabedrock.api.model.container.block.Generic3x3Container;
import net.raphimc.viabedrock.protocol.data.generated.bedrock.CustomBlockTags;
import net.raphimc.viabedrock.api.model.container.Container;
import net.raphimc.viabedrock.api.model.container.player.InventoryContainer;
import net.raphimc.viabedrock.api.model.entity.Entity;
import net.raphimc.viabedrock.api.util.PacketFactory;
import net.raphimc.viabedrock.api.util.TextUtil;
import net.raphimc.viabedrock.protocol.BedrockProtocol;
import net.raphimc.viabedrock.protocol.ClientboundBedrockPackets;
import net.raphimc.viabedrock.protocol.ServerboundBedrockPackets;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.ActorDataIds;
import net.raphimc.viabedrock.protocol.data.enums.bedrock.generated.*;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.ContainerInput;
import net.raphimc.viabedrock.protocol.data.enums.java.generated.EquipmentSlot;
import net.raphimc.viabedrock.protocol.model.BedrockItem;
import net.raphimc.viabedrock.protocol.model.ItemCooldown;
import net.raphimc.viabedrock.protocol.model.FullContainerName;
import net.raphimc.viabedrock.protocol.rewriter.BlockStateRewriter;
import net.raphimc.viabedrock.protocol.rewriter.ItemRewriter;
import net.raphimc.viabedrock.protocol.storage.*;
import net.raphimc.viabedrock.protocol.types.entitydata.EntityDataTypesBedrock;
import net.raphimc.viabedrock.protocol.types.BedrockTypes;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

public final class InventoryPackets {

    static final int DIALOG_BUTTON_WIDTH = 200;
    private static final int DIALOG_FAKE_BUTTON_WIDTH = 300;
    private static final String DIALOG_FAKE_BUTTON_TEXT = "This is not actually a button, but has to be one because dialogs don't support adding text only elements. Clicking it has the same effect as closing the dialog.";

    static void handleContainerClose(final PacketWrapper wrapper) {
        final ContainerType containerType = ContainerType.getByValue(wrapper.read(Types.BYTE)); // type
        final boolean serverInitiated = wrapper.read(Types.BOOLEAN); // server initiated

        final CommandBlockSession command = wrapper.user().get(CommandBlockSession.class);
        if (command != null && command.matches((byte) (int) wrapper.get(Types.VAR_INT, 0))) {
            WorldPackets.sendNativeCommandScreen(wrapper.user(), new CommandBlockOpen(false, command.containerId(), null));
            wrapper.user().remove(CommandBlockSession.class);
            wrapper.cancel();
            return;
        }

        final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
        final Container container = serverInitiated ? inventoryTracker.getCurrentContainer() : inventoryTracker.getPendingCloseContainer();
        if (container == null) {
            wrapper.cancel();
            return;
        }

        if (serverInitiated && containerType != container.type()) {
            ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Server tried to close container, but container type was not correct");
            wrapper.cancel();
            return;
        }
        inventoryTracker.setCurrentContainerClosed(serverInitiated);
        if (!serverInitiated && inventoryTracker.getCurrentForm() != null) {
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
        protocol.registerClientbound(ClientboundBedrockPackets.PLAYER_START_ITEM_COOLDOWN,
                ClientboundPackets26_3.COOLDOWN, wrapper -> {
                    wrapper.write(Types.STRING, ItemCooldown.javaGroup(wrapper.read(BedrockTypes.STRING)));
                    wrapper.write(Types.VAR_INT, Math.max(0, wrapper.read(BedrockTypes.VAR_INT)));
                });
        protocol.registerClientbound(ClientboundBedrockPackets.CONTAINER_OPEN, ClientboundPackets26_3.OPEN_SCREEN, wrapper -> {
            final ChunkTracker chunkTracker = wrapper.user().get(ChunkTracker.class);
            final BlockStateRewriter blockStateRewriter = wrapper.user().get(BlockStateRewriter.class);
            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
            final byte containerId = wrapper.read(Types.BYTE); // container id
            final byte rawType = wrapper.read(Types.BYTE); // type
            final ContainerType type = ContainerType.getByValue(rawType);
            if (type == null) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown ContainerType: " + rawType);
                wrapper.cancel();
                return;
            }
            final BlockPosition position = wrapper.read(BedrockTypes.BLOCK_POSITION); // position
            final long actorId = wrapper.read(BedrockTypes.VAR_LONG); // entity unique id
            final Entity actor = actorId == -1 ? null : wrapper.user().get(EntityTracker.class).getEntityByUid(actorId);

            if (inventoryTracker.isAnyScreenOpen()) {
                ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Server tried to open container while another container is open");
                PacketFactory.sendBedrockContainerClose(wrapper.user(), (byte) -1, ContainerType.NONE);
                wrapper.cancel();
                return;
            }
            final BedrockBlockEntity blockEntity = actorId == -1 ? chunkTracker.getBlockEntity(position) : null;
            final ContainerTitle openingTitle = containerTitle(wrapper.user(), type, actor, blockEntity,
                    new TranslationComponent(switch (type) {
                        case HOPPER, MINECART_HOPPER -> "container.hopper";
                        case DISPENSER -> "container.dispenser";
                        case DROPPER -> "container.dropper";
                        default -> "container." + blockStateRewriter.tag(chunkTracker.getBlockState(position));
                    }));
            final TextComponent title = openingTitle.caption();

            final Container container;
            switch (type) {
                case INVENTORY -> {
                    inventoryTracker.setCurrentContainer(new InventoryContainer(wrapper.user(), containerId, position, inventoryTracker.getInventoryContainer()));
                    wrapper.cancel();
                    return;
                }
                case CONTAINER -> container = new ChestContainer(wrapper.user(), containerId, title, position, 27);
                case HOPPER, MINECART_HOPPER -> container = new HopperContainer(wrapper.user(), containerId, type, title,
                        actorId == -1 ? position : null);
                case DISPENSER, DROPPER -> container = new Generic3x3Container(wrapper.user(), containerId, type, title, position);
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
                case NONE, CAULDRON, JUKEBOX, ARMOR, HAND, HUD, DECORATED_POT -> { // Bedrock client can't open these containers
                    wrapper.cancel();
                    return;
                }
                default -> {
                    // throw new IllegalStateException("Unhandled ContainerType: " + type);
                    wrapper.cancel();
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Tried to open unimplemented container: " + type);
                    PacketFactory.sendBedrockContainerClose(wrapper.user(), containerId, ContainerType.NONE);
                    return;
                }
            }
            inventoryTracker.setCurrentContainer(container);

            wrapper.write(Types.VAR_INT, (int) containerId); // container id
            final int javaMenuId = BedrockProtocol.MAPPINGS.getBedrockToJavaContainers().get(type);
            wrapper.write(Types.VAR_INT, javaMenuId); // type
            wrapper.write(Types.TAG, TextUtil.textComponentToNbt(title)); // title
            sendNativeContainerPresentation(wrapper, nativeContainerKind(type, blockStateRewriter.tag(chunkTracker.getBlockState(position)), container.size()), openingTitle.presentation());
        });
        protocol.registerClientbound(ClientboundBedrockPackets.CONTAINER_CLOSE, ClientboundPackets26_3.CONTAINER_CLOSE, new PacketHandlers() {
            @Override
            protected void register() {
                map(Types.BYTE, Types.VAR_INT); // container id
                handler(InventoryPackets::handleContainerClose);
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.INVENTORY_CONTENT, ClientboundPackets26_3.CONTAINER_SET_CONTENT, wrapper -> {
            final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
            final int containerId = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // container id
            final BedrockItem[] items = wrapper.read(itemRewriter.newItemArrayType()); // items
            final FullContainerName containerName = wrapper.read(BedrockTypes.FULL_CONTAINER_NAME); // container name
            final BedrockItem storageItem = wrapper.read(itemRewriter.newItemType()); // storage item

            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
            final Container container = inventoryTracker.getContainerClientbound((byte) containerId, containerName, storageItem);
            if (container != null && container.setItems(items)) {
                PacketFactory.writeJavaContainerSetContent(wrapper, container);
            } else {
                wrapper.cancel();
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.INVENTORY_SLOT, ClientboundPackets26_3.CONTAINER_SET_SLOT, wrapper -> {
            final ItemRewriter itemRewriter = wrapper.user().get(ItemRewriter.class);
            final int containerId = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // container id
            final int slot = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // slot
            final FullContainerName containerName = wrapper.read(BedrockTypes.OPTIONAL_FULL_CONTAINER_NAME); // container name
            final BedrockItem storageItem = wrapper.read(itemRewriter.optionalNewItemType()); // storage item
            final BedrockItem item = wrapper.read(itemRewriter.newItemType()); // item

            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
            final Container container = inventoryTracker.getContainerClientbound((byte) containerId, containerName, storageItem);
            if (container != null && container.setItem(slot, item)) {
                if (container.type() == ContainerType.HUD && slot == 0) { // cursor item
                    wrapper.setPacketType(ClientboundPackets26_3.SET_CURSOR_ITEM);
                } else {
                    wrapper.write(Types.VAR_INT, (int) container.javaContainerId()); // container id
                    wrapper.write(Types.VAR_INT, 0); // revision
                    wrapper.write(Types.SHORT, (short) container.javaSlot(slot)); // slot
                }
                wrapper.write(VersionedTypes.V26_3.item, container.getJavaItem(slot)); // item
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
        protocol.registerClientbound(ClientboundBedrockPackets.CLOSE_FORM, ClientboundPackets26_3.CLEAR_DIALOG, wrapper -> {
            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
            if (inventoryTracker.getCurrentForm() != null) {
                inventoryTracker.closeCurrentForm();
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.PLAYER_HOTBAR, ClientboundPackets26_3.SET_HELD_SLOT, wrapper -> {
            final InventoryContainer inventoryContainer = wrapper.user().get(InventoryTracker.class).getInventoryContainer();
            final int slot = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // selected slot
            final byte containerId = wrapper.read(Types.BYTE); // container id
            final boolean shouldSelectSlot = wrapper.read(Types.BOOLEAN); // should select slot
            if (slot >= 0 && slot < 9 && containerId == inventoryContainer.containerId() && shouldSelectSlot) {
                wrapper.write(Types.VAR_INT, slot); // slot
            } else {
                wrapper.cancel();
                if (containerId != inventoryContainer.containerId()) { // Bedrock client doesn't render hotbar selection and held item anymore
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Tried to set hotbar slot with wrong container id: " + containerId);
                }
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.CONTAINER_REGISTRY_CLEANUP, null, wrapper -> {
            wrapper.cancel();
            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
            final FullContainerName[] removedContainers = wrapper.read(BedrockTypes.FULL_CONTAINER_NAME_ARRAY); // removed containers
            for (FullContainerName containerName : removedContainers) {
                inventoryTracker.removeDynamicContainer(containerName);
            }
        });
        protocol.registerClientbound(ClientboundBedrockPackets.PLAYER_ARMOR_DAMAGE, ClientboundPackets26_3.SET_EQUIPMENT, wrapper -> {
            if (!wrapper.user().get(GameSessionStorage.class).isInventoryServerAuthoritative()) {
                wrapper.cancel();
                return;
            }
            final int size = wrapper.read(BedrockTypes.UNSIGNED_VAR_INT); // size
            if (size <= 0) {
                wrapper.cancel();
                return;
            }
            final Container armorContainer = wrapper.user().get(InventoryTracker.class).getArmorContainer();

            wrapper.write(Types.VAR_INT, wrapper.user().get(EntityTracker.class).getClientPlayer().javaId()); // entity id
            for (int i = 0; i < size; i++) {
                final int rawArmorSlot = wrapper.read(BedrockTypes.VAR_INT); // armor slot
                final SharedTypes_Legacy_ArmorSlot armorSlot = SharedTypes_Legacy_ArmorSlot.getByValue(rawArmorSlot);
                if (armorSlot == null) { // Bedrock client ignores the whole packet if an unknown armor slot is sent
                    ViaBedrock.getPlatform().getLogger().log(Level.WARNING, "Unknown SharedTypes_Legacy_ArmorSlot: " + rawArmorSlot);
                    wrapper.cancel();
                    return;
                }
                final short damage = wrapper.read(BedrockTypes.SHORT_LE); // damage

                final BedrockItem item = armorSlot.getValue() < armorContainer.size() ? armorContainer.getItem(armorSlot.getValue()) : BedrockItem.empty();
                if (item.tag() == null) {
                    item.setTag(new CompoundTag());
                }
                item.tag().putInt("Damage", damage);

                final EquipmentSlot equipmentSlot = switch (armorSlot) {
                    case Head -> EquipmentSlot.HEAD;
                    case Torso -> EquipmentSlot.CHEST;
                    case Legs -> EquipmentSlot.LEGS;
                    case Feet -> EquipmentSlot.FEET;
                    case Body -> EquipmentSlot.BODY;
                };
                wrapper.write(Types.BYTE, (byte) (equipmentSlot.ordinal() | (i < (size - 1) ? Byte.MIN_VALUE : 0))); // slot
                wrapper.write(VersionedTypes.V26_3.item, wrapper.user().get(ItemRewriter.class).javaItem(item)); // item
            }
        });

        protocol.registerServerbound(ServerboundPackets26_3.CONTAINER_CLICK, null, wrapper -> {
            wrapper.cancel();
            final int containerId = wrapper.read(Types.VAR_INT); // container id
            final int revision = wrapper.read(Types.VAR_INT); // revision
            final short slot = wrapper.read(Types.SHORT); // slot
            final byte button = wrapper.read(Types.BYTE); // button
            final ContainerInput action = ContainerInput.values()[wrapper.read(Types.VAR_INT)]; // action

            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
            if (inventoryTracker.getPendingCloseContainer() != null) {
                wrapper.cancel();
                return;
            }
            final Container container = inventoryTracker.getContainerServerbound((byte) containerId);
            if (container == null) {
                if (containerId == ContainerID.CONTAINER_ID_INVENTORY.getValue()) {
                    // Bedrock client can send multiple OpenInventory requests if the server doesn't respond, so this is fine here
                    final PacketWrapper interact = PacketWrapper.create(ServerboundBedrockPackets.INTERACT, wrapper.user());
                    interact.write(Types.UNSIGNED_BYTE, (short) InteractPacketPayload_Action.OpenInventory.getValue()); // action
                    interact.write(BedrockTypes.UNSIGNED_VAR_LONG, wrapper.user().get(EntityTracker.class).getClientPlayer().runtimeId()); // target entity runtime id
                    interact.write(BedrockTypes.OPTIONAL_POSITION_3F, null); // position
                    interact.sendToServer(BedrockProtocol.class);
                    PacketFactory.sendJavaContainerSetContent(wrapper.user(), inventoryTracker.getInventoryContainer());
                }

                wrapper.cancel();
                return;
            }
            final var nativeContainer = wrapper.user().get(NativeContainerUiState.class);
            if (nativeContainer != null && nativeContainer.blocksVanillaClicks()) {
                PacketFactory.sendJavaContainerSetContent(wrapper.user(), container);
                return;
            }
            if (!container.handleClick(revision, slot, button, action)) {
                if (container.type() != ContainerType.INVENTORY) {
                    PacketFactory.sendJavaContainerSetContent(wrapper.user(), inventoryTracker.getInventoryContainer());
                }
                PacketFactory.sendJavaContainerSetContent(wrapper.user(), container);
            }
        });
        protocol.registerServerbound(ServerboundPackets26_3.SET_CREATIVE_MODE_SLOT, null, wrapper -> {
            wrapper.cancel();
            wrapper.read(Types.SHORT); // slot
            wrapper.read(VersionedTypes.V26_3.lengthPrefixedItem); // item

            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
            if (inventoryTracker.getPendingCloseContainer() != null) {
                wrapper.cancel();
                return;
            }
            PacketFactory.sendJavaContainerSetContent(wrapper.user(), inventoryTracker.getInventoryContainer());
        });
        protocol.registerServerbound(ServerboundPackets26_3.CUSTOM_CLICK_ACTION, ServerboundBedrockPackets.MODAL_FORM_RESPONSE, wrapper -> {
            final String id = wrapper.read(Types.STRING); // id
            final CompoundTag payload = (CompoundTag) wrapper.read(Types.CUSTOM_CLICK_ACTION_TAG); // payload
            if (NpcDialoguePackets.handleResponse(wrapper, id, payload)) {
                return;
            }
            if (DataDrivenUiPackets.handleResponse(wrapper, id, payload)) {
                return;
            }
            if (handleServerSettingsClick(wrapper, id, payload)) {
                return;
            }
            final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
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
                wrapper.write(Types.BYTE, (byte) ModalFormCancelReason.UserClosed.getValue()); // cancel reason
                return;
            }

            if (form instanceof ModalForm modalForm) {
                modalForm.setClickedButton(payload.getInt("button_id"));
            } else if (form instanceof ActionForm actionForm) {
                actionForm.setClickedButton(payload.getInt("button_id"));
            } else if (form instanceof CustomForm customForm) {
                applyCustomInputs(customForm, payload);
            } else {
                throw new IllegalArgumentException("Unhandled form type: " + form.getClass().getSimpleName());
            }

            wrapper.write(BedrockTypes.UNSIGNED_VAR_INT, formId); // id
            wrapper.write(Types.BOOLEAN, true); // has response
            wrapper.write(BedrockTypes.STRING, formResponse(form) + '\n'); // response
            wrapper.write(Types.BOOLEAN, false); // has cancel reason
        });
        protocol.registerServerbound(ServerboundPackets26_3.CONTAINER_CLOSE, ServerboundBedrockPackets.CONTAINER_CLOSE, new PacketHandlers() {
            @Override
            protected void register() {
                map(Types.VAR_INT, Types.BYTE); // container id
                create(Types.BYTE, (byte) ContainerType.NONE.getValue()); // type
                create(Types.BOOLEAN, false); // server initiated
                handler(wrapper -> {
                    final InventoryTracker inventoryTracker = wrapper.user().get(InventoryTracker.class);
                    final byte containerId = wrapper.get(Types.BYTE, 0);
                    final CommandBlockSession command = wrapper.user().get(CommandBlockSession.class);
                    if (command != null && command.matches(containerId)) {
                        command.beginClose();
                        return;
                    }
                    final Container container = inventoryTracker.getContainerServerbound(containerId);
                    if (container == null) {
                        wrapper.cancel();
                        return;
                    }

                    if (container.javaContainerId() != container.containerId()) {
                        wrapper.set(Types.BYTE, 0, container.containerId());
                    }
                    inventoryTracker.markPendingClose(container);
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
        protocol.registerServerbound(ServerboundPackets26_3.SET_CARRIED_ITEM, ServerboundBedrockPackets.MOB_EQUIPMENT, wrapper -> {
            final short slot = wrapper.read(Types.SHORT); // slot
            wrapper.user().get(InventoryTracker.class).getInventoryContainer().setSelectedHotbarSlot((byte) slot, wrapper); // slot
        });
        protocol.registerServerbound(ServerboundPackets26_3.PICK_ITEM_FROM_BLOCK, ServerboundBedrockPackets.BLOCK_PICK_REQUEST, wrapper -> {
            wrapper.passthroughAndMap(Types.BLOCK_POSITION1_14, BedrockTypes.BLOCK_POSITION); // position
            wrapper.passthrough(Types.BOOLEAN); // include data
            wrapper.write(Types.UNSIGNED_BYTE, (short) 9); // number of empty hotbar slots (vanilla client always sends 9)
        });
        protocol.registerServerbound(ServerboundPackets26_3.PICK_ITEM_FROM_ENTITY, ServerboundBedrockPackets.ENTITY_PICK_REQUEST, wrapper -> {
            final int entityId = wrapper.read(Types.VAR_INT); // entity id
            final boolean includeData = wrapper.read(Types.BOOLEAN); // include data

            final Entity entity = wrapper.user().get(EntityTracker.class).getEntityByJid(entityId);
            if (entity == null) {
                wrapper.cancel();
                return;
            }

            wrapper.write(BedrockTypes.LONG_LE, entity.uniqueId()); // entity unique id
            wrapper.write(Types.UNSIGNED_BYTE, (short) 9); // number of empty hotbar slots (vanilla client always sends 9)
            wrapper.write(Types.BOOLEAN, includeData); // include data
        });
    }

    private static ContainerTitle containerTitle(final UserConnection user, final ContainerType type, final Entity actor,
                                                final BedrockBlockEntity blockEntity, final TextComponent fallback) {
        if (type == ContainerType.CONTAINER && actor != null) {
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
        return new ContainerTitle(fallback, null, false);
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
            default -> null;
        };
    }

    static void sendNativeContainerPresentation(final PacketWrapper wrapper, final ContainerUi.Kind kind, final ContainerUi.Title title) {
        final var channels = wrapper.user().get(ChannelStorage.class);
        final boolean families = channels.hasChannel(NativeContainerMessage.FAMILIES_CHANNEL);
        if (kind == null || kind == ContainerUi.Kind.BREWING_STAND || !kind.legacy() && !families) {
            return;
        }
        final boolean nativeActions = channels.hasChannel(NativeContainerMessage.CURRENT_CHANNEL)
                && channels.hasChannel(net.raphimc.viabedrock.api.model.NativeContainerStatus.CHANNEL)
                && !wrapper.user().get(GameSessionStorage.class).isInventoryServerAuthoritative()
                && NativeStorageContainers.matches(wrapper.user().get(InventoryTracker.class).getCurrentContainer(), kind);
        if (!nativeActions && !families && !channels.hasChannel(NativeContainerMessage.CHANNEL)) {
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
        final var message = nativeActions ? state.prepareActions(context, wrapper.get(Types.VAR_INT, 0), kind, title, ui,
                value -> net.raphimc.viabedrock.api.model.container.NativeContainerLegacyActions.create(wrapper.user(), value))
                : state.prepare(context, wrapper.get(Types.VAR_INT, 0), kind, title, ui, List.of());
        if (message == null) {
            return;
        }
        wrapper.send(BedrockProtocol.class);
        wrapper.cancel();
        final PacketWrapper presentation = PacketWrapper.create(ClientboundPackets26_3.CUSTOM_PAYLOAD, wrapper.user());
        presentation.write(Types.STRING, families ? NativeContainerMessage.FAMILIES_CHANNEL
                : nativeActions ? NativeContainerMessage.CURRENT_CHANNEL : NativeContainerMessage.CHANNEL);
        presentation.write(families ? NativeContainerMessage.FAMILIES_TYPE
                : nativeActions ? NativeContainerMessage.CURRENT_TYPE : NativeContainerMessage.TYPE, message);
        presentation.send(BedrockProtocol.class);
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

    static void addTextToDialog(final UserConnection userConnection, final Dialog dialog, final String text) {
        if (dialog.getInputs().isEmpty()) {
            // Java pads each body message like a paragraph, but Bedrock spaces a line break like wrapped text.
            // One message keeps that spacing, and Java breaks its lines at each newline.
            dialog.getBody().add(new PlainMessageBody(TextUtil.stringToTextComponent(text)));
        } else {
            if (userConnection.getProtocolInfo().protocolVersion().newerThanOrEqualTo(ProtocolVersion.v1_21_6)) {
                for (String line : BedrockTextUtils.split(text, "\n")) {
                    final TextInput textInput = new TextInput(TextUtil.stringToTextComponent(line));
                    textInput.setMaxLength(Integer.MAX_VALUE);
                    textInput.setMultiline(new TextInput.MultilineOptions(null, 1));
                    dialog.getInputs().add(new Input("dummy", textInput));
                }
            } else { // VB compatibility
                dialog.getInputs().add(new Input("dummy", new BooleanInput(TextUtil.stringToTextComponent(text))));
            }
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

    private InventoryPackets() {
    }

    private record ContainerTitle(TextComponent caption, String source, boolean localize) {

        private ContainerUi.Title presentation() {
            final String raw = this.source == null ? this.caption.asLegacyFormatString() : this.source;
            return raw.length() <= 8192 ? new ContainerUi.Title(raw, this.localize) : null;
        }
    }

}
