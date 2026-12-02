/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.silicon.tile;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.lib.platform.registry.FabricMenuOpening;

import buildcraft.lib.compat.minecraft.persistence.BCValueOutput;
import buildcraft.lib.compat.minecraft.persistence.BCValueInput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

import javax.annotation.Nullable;

import buildcraft.lib.internal.core.EnumPipePart;
import buildcraft.lib.gui.ItemProvider;
import buildcraft.lib.misc.AdvancementUtil;
import buildcraft.lib.misc.InventoryUtil;
import buildcraft.lib.misc.LocaleUtil;
import buildcraft.lib.misc.ItemStackUtil;
import buildcraft.lib.misc.data.IdAllocator;
import buildcraft.lib.net.MessageManager;
import buildcraft.lib.net.NetworkSecurity;
import buildcraft.lib.net.MessageUpdateTile;
import buildcraft.lib.recipe.AssemblyRecipeBasic;
import buildcraft.lib.recipe.ApiAssemblyRecipeAdapter;
import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftServices;
import buildcraft.api.v2.recipe.MachineRecipeService;
import buildcraft.lib.recipe.RecipeBlacklist;
import net.minecraft.core.NonNullList;
import buildcraft.lib.tile.TileBC_Neptune;
import buildcraft.lib.tile.item.ItemHandlerManager;
import buildcraft.lib.tile.item.ItemHandlerSimple;
import buildcraft.silicon.BCSiliconBlocks;
import buildcraft.silicon.BCSiliconRecipes;
import buildcraft.silicon.EnumAssemblyRecipeState;
import buildcraft.silicon.container.ContainerAssemblyTable;
import buildcraft.silicon.recipe.FacadeAssemblyRecipes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import buildcraft.lib.net.BCNetworkSide;
import buildcraft.lib.net.BCPacketContext;
import buildcraft.lib.compat.GameProfileCompat;
import buildcraft.lib.compat.NbtCompat;
import net.minecraft.resources.ResourceKey;

public class TileAssemblyTable extends TileLaserTableBase implements MenuProvider{
    public static final IdAllocator IDS = TileBC_Neptune.IDS.makeChild("assembly_table");
    public static final int NET_RECIPE_STATE = IDS.allocId("RECIPE_STATE");
    private static final int MAX_RECIPE_ID_LENGTH = 256;
    private static final int MAX_RECIPE_STATES = 4096;

    public final ItemHandlerSimple inv = itemManager.addInvHandler(
        "inv",
        3 * 4,
        ItemHandlerManager.EnumAccess.BOTH,
        EnumPipePart.VALUES
    );
    public SortedMap<AssemblyInstruction, EnumAssemblyRecipeState> recipesStates = new TreeMap<>();
    /** Client-side only; the server continues validating recipe changes by instruction identity. */
    private int displayPage;
    private static final int DISPLAY_PAGE_SIZE = 12;

    public int getDisplayPage() {
        displayPage = Math.max(0, Math.min(displayPage, getDisplayPageCount() - 1));
        return displayPage;
    }

    public int getDisplayPageCount() {
        return Math.max(1, (recipesStates.size() + DISPLAY_PAGE_SIZE - 1) / DISPLAY_PAGE_SIZE);
    }

    public void setDisplayPage(int page) {
        displayPage = Math.max(0, Math.min(page, getDisplayPageCount() - 1));
    }

    public final ItemProvider display = new ItemProvider((index) -> {
        int offset = getDisplayPage() * DISPLAY_PAGE_SIZE + index;
        return index >= 0 && index < DISPLAY_PAGE_SIZE && offset < recipesStates.size()
                ? new ArrayList<>(recipesStates.keySet()).get(offset).output : ItemStack.EMPTY;
    }, DISPLAY_PAGE_SIZE);

    private final List<PendingRecipeState> pendingRecipeStates = new ArrayList<>();

    private static final Identifier ADVANCEMENT = Identifier.parse("buildcraftsilicon:precision_crafting");

    protected boolean isDirty = true;
    private static final long STATE_RECHECK_INTERVAL = 20L;
    private boolean statesDirty = true;
    private boolean hasDynamicRecipes;
    private com.mojang.authlib.GameProfile advancementAwardedFor;
    private long lastApiRecipeGeneration = -1;
    private long lastBlacklistGeneration = -1;
    /** Last advertised work target; progress packets are rate-limited while the recipe is unchanged. */
    private long lastGuiTarget = Long.MIN_VALUE;
    private Object lastVanillaRecipeManager;
    private Object lastVanillaRecipeMap;

    private static MachineRecipeService machineRecipes() {
        return BuildCraftApi.service(BuildCraftServices.MACHINE_RECIPES);
    }

    private boolean canConsume(AssemblyInstruction instruction, boolean simulate) {
        if (instruction.recipe instanceof ApiAssemblyRecipeAdapter adapter) {
            return adapter.consume(inv, instruction.output, simulate);
        }
        return extract(inv, instruction.recipe.getInputsFor(instruction.output), simulate, false);
    }


    public TileAssemblyTable(BlockPos pos, BlockState state) {
        super(BCSiliconBlocks.ASSEMBLY_TABLE_TILE.get(), pos, state);
        inv.setCallback((a,b,c,d) -> {
            isDirty = true;
            statesDirty = true;
        });
    }

    public IdAllocator getIdAllocator() {
        return IDS;
    }

    private void updateRecipes() {
        boolean changed = false;
        // RecipeManager is replaced during /reload; client/server caches must discard obsolete instructions.
        // On 1.21.11+ the recipe-map identity is the reload generation.
        Object manager = ((net.minecraft.server.level.ServerLevel) level).recipeAccess();
        Object recipeMap = manager;
        if (lastVanillaRecipeManager != manager || lastVanillaRecipeMap != recipeMap) {
            advancementAwardedFor = null; // A reload can replace the advancement definition.
            lastVanillaRecipeManager = manager;
            lastVanillaRecipeMap = recipeMap;
            changed |= recipesStates.entrySet().removeIf(entry ->
                !(entry.getKey().recipe instanceof ApiAssemblyRecipeAdapter));
            isDirty = true;
        }
        long blacklistGeneration = RecipeBlacklist.generation();
        if (lastBlacklistGeneration != blacklistGeneration) {
            lastBlacklistGeneration = blacklistGeneration;
            isDirty = true;
            changed |= recipesStates.entrySet().removeIf(entry ->
                RecipeBlacklist.isDenied("assembly_table", entry.getKey().recipeId));
        }
        long generation = machineRecipes().snapshot().generation().id();
        if (lastApiRecipeGeneration != generation) {
            lastApiRecipeGeneration = generation;
            isDirty = true;
            // On datapack reload, stale cached instructions must not outlive their recipe.
            changed |= recipesStates.entrySet().removeIf(entry ->
                entry.getKey().recipe instanceof ApiAssemblyRecipeAdapter adapter && !adapter.registered());
        }
        if (isDirty) {
            statesDirty = true;
            int previousSize = recipesStates.size();
            for (net.minecraft.world.item.crafting.RecipeHolder<?> rawHolder :
                ((net.minecraft.server.level.ServerLevel) level).recipeAccess().getRecipes()) {
                if (rawHolder.value().getType() != BCSiliconRecipes.ASSEMBLY_TYPE.get()) continue;
                @SuppressWarnings("unchecked")
                RecipeHolder<AssemblyRecipeBasic> holder = (RecipeHolder<AssemblyRecipeBasic>) rawHolder;
                Identifier recipeId = holder.id().identifier();
                if (RecipeBlacklist.isDenied("assembly_table", recipeId)) continue;
                AssemblyRecipeBasic recipe = holder.value();
                Set<ItemStack> outputs = recipe.getOutputs(inv);
                for (ItemStack out : outputs) {
                    if (out.isEmpty()) {
                        continue;
                    }
                    boolean found = false;
                    for (AssemblyInstruction instruction : recipesStates.keySet()) {
                        if (instruction.recipeId.equals(recipeId) && ItemStack.matches(out, instruction.output)) {
                            found = true;
                            break;
                        }
                    }
                    AssemblyInstruction instruction = new AssemblyInstruction(recipeId, recipe, out.copy());
                    if (!found && !recipesStates.containsKey(instruction)) {
                        recipesStates.put(instruction, EnumAssemblyRecipeState.POSSIBLE);
                    }
                }
            }
            // API v2 recipes are not Minecraft recipe-manager entries. Feed their outputs
            // through the same instruction, energy, persistence and GUI pipeline.
            NonNullList<ItemStack> apiInputs = NonNullList.create();
            for (int slot = 0; slot < inv.getSlots(); slot++) apiInputs.add(inv.getStackInSlot(slot).copy());
            for (var match : machineRecipes().findAssembly(apiInputs)) {
                ApiAssemblyRecipeAdapter recipe = ApiAssemblyRecipeAdapter.fromService(match.id());
                if (recipe == null) continue;
                for (ItemStack output : recipe.getOutputs(inv)) {
                    if (output == null || output.isEmpty()) continue;
                    AssemblyInstruction instruction = new AssemblyInstruction(match.id(), recipe, output.copy());
                    if (!recipesStates.containsKey(instruction)) {
                        recipesStates.put(instruction, EnumAssemblyRecipeState.POSSIBLE);
                    }
                }
            }
            changed |= previousSize != recipesStates.size();
            isDirty = false;
        }

        boolean checkAll = statesDirty || changed
            || (level.getGameTime() + worldPosition.asLong()) % STATE_RECHECK_INTERVAL == 0L;
        if (!checkAll && !hasDynamicRecipes) return;
        // Clear before callbacks so changes made during a recipe check survive to the next tick.
        statesDirty = false;
        hasDynamicRecipes = false;
        boolean findActive = false;
        for (Iterator<Map.Entry<AssemblyInstruction, EnumAssemblyRecipeState>> iterator = recipesStates.entrySet().iterator(); iterator.hasNext();) {
            Map.Entry<AssemblyInstruction, EnumAssemblyRecipeState> entry = iterator.next();
            AssemblyInstruction instruction = entry.getKey();
            EnumAssemblyRecipeState previousState = entry.getValue();
            EnumAssemblyRecipeState state = previousState;
            if (instruction.recipe == null) {
                // Client-only synced instructions never enter the server update loop. If an invalid
                // persisted entry somehow does, discard it instead of crashing recipe discovery.
                iterator.remove();
                changed = true;
                continue;
            }
            boolean dynamic = instruction.recipe instanceof ApiAssemblyRecipeAdapter;
            hasDynamicRecipes |= dynamic;
            // Addon recipes may consult changing external state; never cache their match results.
            boolean enough = checkAll || dynamic ? canConsume(instruction, true)
                : state != EnumAssemblyRecipeState.SAVED;
            if (state == EnumAssemblyRecipeState.POSSIBLE) {
                if (!enough) {
                    iterator.remove();
                    changed = true;
                    continue;
                }
            } else {
                if (enough) {
                    if (state == EnumAssemblyRecipeState.SAVED) {
                        state = EnumAssemblyRecipeState.SAVED_ENOUGH;
                    }
                } else {
                    if (state != EnumAssemblyRecipeState.SAVED) {
                        state = EnumAssemblyRecipeState.SAVED;
                    }
                }
            }
            if (state == EnumAssemblyRecipeState.SAVED_ENOUGH_ACTIVE) {
                findActive = true;
            }
            if (state != previousState) {
                entry.setValue(state);
                changed = true;
            }
        }
        if (!findActive) {
            for (Map.Entry<AssemblyInstruction, EnumAssemblyRecipeState> entry : recipesStates.entrySet()) {
                EnumAssemblyRecipeState state = entry.getValue();
                if (state == EnumAssemblyRecipeState.SAVED_ENOUGH) {
                    state = EnumAssemblyRecipeState.SAVED_ENOUGH_ACTIVE;
                    entry.setValue(state);
                    changed = true;
                    break;
                }
            }
        }
        if (changed) {
            // State-only transitions (SAVED <-> SAVED_ENOUGH/ACTIVE) are visible in the GUI too.
            // Sync them even when the number of discovered recipes did not change.
            sendNetworkGuiUpdate(NET_GUI_DATA);
        }
    }

    private AssemblyInstruction getActiveRecipe() {
        for (Map.Entry<AssemblyInstruction, EnumAssemblyRecipeState> entry : recipesStates.entrySet()) {
            if (entry.getValue() == EnumAssemblyRecipeState.SAVED_ENOUGH_ACTIVE) return entry.getKey();
        }
        return null;
    }

    private void activateNextRecipe() {
        statesDirty = true;
        List<Map.Entry<AssemblyInstruction, EnumAssemblyRecipeState>> available = new ArrayList<>();
        for (Map.Entry<AssemblyInstruction, EnumAssemblyRecipeState> entry : recipesStates.entrySet()) {
            if (entry.getValue() == EnumAssemblyRecipeState.SAVED_ENOUGH
                || entry.getValue() == EnumAssemblyRecipeState.SAVED_ENOUGH_ACTIVE) {
                available.add(entry);
            }
        }
        if (available.size() <= 1) {
            return;
        }
        int activeIndex = -1;
        for (int i = 0; i < available.size(); i++) {
            Map.Entry<AssemblyInstruction, EnumAssemblyRecipeState> entry = available.get(i);
            if (entry.getValue() == EnumAssemblyRecipeState.SAVED_ENOUGH_ACTIVE) {
                activeIndex = i;
                entry.setValue(EnumAssemblyRecipeState.SAVED_ENOUGH);
                break;
            }
        }
        if (activeIndex >= 0) {
            available.get((activeIndex + 1) % available.size()).setValue(EnumAssemblyRecipeState.SAVED_ENOUGH_ACTIVE);
        }
    }

    public long getTarget() {
        AssemblyInstruction instruction = getActiveRecipe();
        return instruction == null || instruction.recipe == null
            ? 0L
            : BalanceConfig.scaleEnergy("buildcraftsilicon:assembly_table", "energy_cost_multiplier", instruction.recipe.getRequiredMicroJoulesFor(instruction.output));
    }

    private void awardPrecisionCrafting() {
        com.mojang.authlib.GameProfile owner = getOwner();
        if (owner == advancementAwardedFor) return;
        // Only latch a successful award (or an already completed advancement). Offline owners retry.
        if (AdvancementUtil.tryUnlockAdvancement(GameProfileCompat.id(owner), ADVANCEMENT)) {
            advancementAwardedFor = owner;
        }
    }

    public void update() {
        super.update();

        if (level.isClientSide()) {

            return;
        }

 //        if(isDirty)
        updateRecipes();


        long target = getTarget();
        boolean completed = false;
        if (target > 0) {
            awardPrecisionCrafting();
            if (power >= target) {
                AssemblyInstruction instruction = getActiveRecipe();
                if (instruction != null && canConsume(instruction, false)) {
                    InventoryUtil.addToBestAcceptor(getLevel(), getBlockPos(), null, instruction.output.copy());
                    power -= target;
                    activateNextRecipe();
                    completed = true;
                } else {
                    isDirty = true;
                }
            }

        }
        // Recipe discovery already sends an immediate packet on a change. During steady laser work only
        // publish progress five times a second; always publish completed crafts and a changed/cleared target.
        if (completed || target != lastGuiTarget || (target > 0 && level.getGameTime() % 4 == 0)) {
            sendNetworkGuiUpdate(NET_GUI_DATA);
            lastGuiTarget = target;
        }
    }

    protected void writeData(BCValueOutput bcData) {
        CompoundTag nbt = bcData.tag();
        HolderLookup.Provider registries = bcData.registries();
        super.writeData(bcData);
        ListTag recipesStatesTag = new ListTag();
        recipesStates.forEach((instruction, state) -> {
            CompoundTag entryTag = new CompoundTag();
            entryTag.putString("recipe", instruction.recipeId.toString());
            entryTag.put("output", ItemStackUtil.saveOptional(instruction.output, registries));
            entryTag.putInt("state", state.ordinal());
            recipesStatesTag.add(entryTag);
        });
        nbt.put("recipes_states", recipesStatesTag);
    }

    protected void readData(BCValueInput bcData) {
        CompoundTag nbt = bcData.tag();
        HolderLookup.Provider registries = bcData.registries();
        super.readData(bcData);
        recipesStates.clear();
        statesDirty = true;
        isDirty = true;
        advancementAwardedFor = null;
        pendingRecipeStates.clear();
        ListTag recipesStatesTag = NbtCompat.getList(nbt, "recipes_states");
        for (int i = 0; i < recipesStatesTag.size(); i++) {
            CompoundTag entryTag = NbtCompat.getCompound(recipesStatesTag, i);
            String name = NbtCompat.getString(entryTag, "recipe");
            if (entryTag.contains("output")) {
                int stateIndex = NbtCompat.getInt(entryTag, "state");
                if (stateIndex >= 0 && stateIndex < EnumAssemblyRecipeState.values().length) {
                    pendingRecipeStates.add(new PendingRecipeState(
                        name,
                        ItemStackUtil.parseOptional(registries, NbtCompat.getCompound(entryTag, "output")),
                        EnumAssemblyRecipeState.values()[stateIndex]
                    ));
                }
            }
        }
    }

    public void onLoad() {
        super.onLoad();
        for (PendingRecipeState pending : pendingRecipeStates) {
            AssemblyInstruction instruction = level != null && level.isClientSide()
                ? createSyncedInstruction(pending.recipeName(), pending.output())
                : lookupServerRecipe(pending.recipeName(), pending.output());
            if (instruction != null) {
                recipesStates.put(instruction, pending.state());
                statesDirty = true;
            }
        }
        pendingRecipeStates.clear();
    }

    public void writePayload(int id, FriendlyByteBuf buffer, BCNetworkSide side) {
        super.writePayload(id, buffer, side);

        if (id == NET_GUI_DATA) {
            buffer.writeInt(recipesStates.size());
            recipesStates.forEach((instruction, state) -> {
                buffer.writeUtf(instruction.recipeId.toString(), MAX_RECIPE_ID_LENGTH);
                ItemStackUtil.writeOptional(buffer, instruction.output);
                buffer.writeInt(state.ordinal());
            });
        }
    }

    public void readPayload(int id, FriendlyByteBuf buffer, BCNetworkSide side, BCPacketContext ctx) throws IOException {
        super.readPayload(id, buffer, side, ctx);

        if (id == NET_GUI_DATA) {
            // Full GUI state is server-authoritative. A client may only send the
            // narrowly validated NET_RECIPE_STATE command.
            if (side == BCNetworkSide.SERVER) {
                throw new IOException("Client cannot replace Assembly Table recipe state");
            }
            recipesStates.clear();
            int count = NetworkSecurity.requireCount(buffer.readInt(), MAX_RECIPE_STATES, "assembly recipe states");
            for (int i = 0; i < count; i++) {
                String recipeName = buffer.readUtf(MAX_RECIPE_ID_LENGTH);
                ItemStack output = ItemStackUtil.readOptional(buffer);
                int stateIndex = NetworkSecurity.requireRange(
                    buffer.readInt(), 0, EnumAssemblyRecipeState.values().length - 1, "assembly recipe state"
                );
                AssemblyInstruction instruction = side == BCNetworkSide.CLIENT
                    ? createSyncedInstruction(recipeName, output)
                    : lookupServerRecipe(recipeName, output);
                if (instruction != null && stateIndex >= 0 && stateIndex < EnumAssemblyRecipeState.values().length) {
                    recipesStates.put(instruction, EnumAssemblyRecipeState.values()[stateIndex]);
                }
            }
        }

        if (id == NET_RECIPE_STATE) {
            String recipeName = buffer.readUtf(MAX_RECIPE_ID_LENGTH);
            ItemStack output = ItemStackUtil.readOptional(buffer);
            int stateIndex = NetworkSecurity.requireRange(
                buffer.readInt(), 0, EnumAssemblyRecipeState.values().length - 1, "assembly recipe state"
            );
            AssemblyInstruction recipe = side == BCNetworkSide.SERVER
                ? lookupServerRecipe(recipeName, output)
                : null;
            boolean knownOutput = recipe != null && recipesStates.keySet().stream().anyMatch(known ->
                known.recipeId.equals(recipe.recipeId) && ItemStack.matches(known.output, output));
            if (knownOutput && stateIndex >= 0 && stateIndex < EnumAssemblyRecipeState.values().length
                && recipesStates.containsKey(recipe)) {
                recipesStates.put(recipe, EnumAssemblyRecipeState.values()[stateIndex]);
                statesDirty = true;
                // Echo the authoritative state immediately instead of waiting for a later laser-table tick.
                sendNetworkGuiUpdate(NET_GUI_DATA);
            }
        }
    }

    public void sendRecipeStateToServer(AssemblyInstruction instruction, EnumAssemblyRecipeState state) {
        MessageUpdateTile message = createMessage(NET_RECIPE_STATE, (buffer) -> {
            buffer.writeUtf(instruction.recipeId.toString(), MAX_RECIPE_ID_LENGTH);
            ItemStackUtil.writeOptional(buffer, instruction.output);
            buffer.writeInt(state.ordinal());
        });
        MessageManager.sendToServer(message);
    }

    public InteractionResult onActivated(Player player, InteractionHand hand, BlockHitResult hit) {
        if(player instanceof ServerPlayer splayer&&!player.level().isClientSide()) {
            FabricMenuOpening.open(splayer, this, buffer -> buffer.writeBlockPos(worldPosition));
        }
        return super.onActivated(player, hand, hit);
    }

    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player p_39956_) {
        return new ContainerAssemblyTable(id, inventory, inv, display, ContainerLevelAccess.create(level, worldPosition));
    }

    public Component getDisplayName() {
        return Component.translatable(this.getBlockState().getBlock().getDescriptionId());
    }

    public void getDebugInfo(List<String> left, List<String> right, Direction side) {
        super.getDebugInfo(left, right, side);
        left.add("recipes - " + recipesStates.size());
        left.add("target - " + LocaleUtil.localizeMj(getTarget()));
    }

    @Nullable
    private AssemblyInstruction createSyncedInstruction(String name, ItemStack output) {
        Identifier recipeId = normalizeRecipeId(name);
        return recipeId == null ? null : new AssemblyInstruction(recipeId, null, output.copy());
    }

    @Nullable
    private AssemblyInstruction lookupServerRecipe(String name, ItemStack output) {
        Identifier recipeId = normalizeRecipeId(name);
        if (RecipeBlacklist.isDenied("assembly_table", recipeId)) return null;
        if (recipeId == null || !(level instanceof net.minecraft.server.level.ServerLevel serverLevel)) {
            return null;
        }
        Optional<? extends RecipeHolder<?>> recipe = serverLevel.getServer().getRecipeManager().byKey(
            ResourceKey.create(net.minecraft.core.registries.Registries.RECIPE, recipeId)
        );
        if (recipe.isPresent() && recipe.get().value() instanceof AssemblyRecipeBasic original) {
            return new AssemblyInstruction(recipeId, original, output.copy());
        }
        ApiAssemblyRecipeAdapter addon = ApiAssemblyRecipeAdapter.fromService(recipeId);
        return addon == null ? null : new AssemblyInstruction(recipeId, addon, output.copy());
    }

    @Nullable
    private static Identifier normalizeRecipeId(String name) {
        Identifier recipeId = Identifier.tryParse(name);
        if (FacadeAssemblyRecipes.LEGACY_ID.equals(recipeId)) {
            return FacadeAssemblyRecipes.ID;
        }
        return recipeId;
    }

    private record PendingRecipeState(String recipeName, ItemStack output, EnumAssemblyRecipeState state) {
    }

    public class AssemblyInstruction implements Comparable<AssemblyInstruction> {
        public final Identifier recipeId;
        /** Null only for client-side GUI state reconstructed from NET_GUI_DATA. */
        @Nullable
        public final AssemblyRecipeBasic recipe;
        public final ItemStack output;

        private AssemblyInstruction(Identifier recipeId, AssemblyRecipeBasic recipe, ItemStack output) {
            this.recipeId = recipeId;
            this.recipe = recipe;
            this.output = output;
        }

        public int compareTo(AssemblyInstruction o) {
            int recipeOrder = recipeId.compareTo(o.recipeId);
            if (recipeOrder != 0) {
                return recipeOrder;
            }
            if (ItemStack.matches(output, o.output)) {
                return 0;
            }
            int itemOrder = BuiltInRegistries.ITEM.getKey(output.getItem())
                .compareTo(BuiltInRegistries.ITEM.getKey(o.output.getItem()));
            if (itemOrder != 0) {
                return itemOrder;
            }
            int countOrder = Integer.compare(output.getCount(), o.output.getCount());
            if (countOrder != 0) {
                return countOrder;
            }
            int componentOrder = Integer.compare(
                ItemStack.hashItemAndComponents(output),
                ItemStack.hashItemAndComponents(o.output)
            );
            if (componentOrder != 0) {
                return componentOrder;
            }
            // Deterministic collision fallback without serializing through a registry codec.
            return output.getComponentsPatch().toString().compareTo(o.output.getComponentsPatch().toString());
        }

        public boolean equals(Object obj) {
            if (!(obj instanceof AssemblyInstruction)) return false;
            AssemblyInstruction instruction = (AssemblyInstruction) obj;
            return recipeId.equals(instruction.recipeId) && ItemStack.matches(output, instruction.output);
        }

        public int hashCode() {
            return 31 * recipeId.hashCode() + 31 * ItemStack.hashItemAndComponents(output) + output.getCount();
        }
    }

}
