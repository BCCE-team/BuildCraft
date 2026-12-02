package buildcraft.compat.jei;

import buildcraft.lib.balance.BalanceConfig;

import buildcraft.api.v2.energy.MjAmount;
import buildcraft.lib.internal.mj.MjFormatting;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraft.client.gui.GuiGraphics;

import buildcraft.api.v2.BuildCraftApi;
import buildcraft.api.v2.BuildCraftServices;
import buildcraft.api.v2.fuels.EnergyFluidService;
import buildcraft.api.v2.fuels.FuelProfile;
import buildcraft.api.v2.recipe.DistillationRecipeDefinition;
import buildcraft.api.v2.recipe.HeatExchangeRecipeDefinition;
import buildcraft.api.v2.recipe.MachineRecipeService;
import buildcraft.api.v2.recipe.RecipeDefinition;
import buildcraft.lib.recipe.ClientMachineRecipeCatalog;
import buildcraft.lib.recipe.ProgrammingRecipeAccess;
import buildcraft.api.v2.recipe.IntegrationRecipeDefinition;
import buildcraft.api.v2.recipe.StaticIntegrationRecipe;
import buildcraft.api.v2.recipe.CountedIngredient;
import buildcraft.lib.fluid.FuelApiBridge;
import buildcraft.lib.recipe.MachineRecipeApiBridge;
import buildcraft.lib.internal.recipes.IngredientStack;
import buildcraft.robotics.internal.legacy.robots.EntityRobotBase;
import buildcraft.energy.BCEnergyBlocks;
import buildcraft.factory.BCFactoryItems;
import buildcraft.lib.BCLibConfig;
import buildcraft.lib.gui.GuiBC8;
import buildcraft.lib.gui.IGuiElement;
import buildcraft.lib.gui.ledger.Ledger_Neptune;
import buildcraft.lib.fluid.FluidCompatRegistry;
import buildcraft.lib.misc.ItemStackKey;
import buildcraft.lib.misc.LocaleUtil;
import buildcraft.lib.misc.NBTUtilBC;
import buildcraft.lib.recipe.AssemblyRecipeBasic;
import buildcraft.lib.recipe.ApiAssemblyRecipeAdapter;
import buildcraft.lib.recipe.ChangingItemStack;
import buildcraft.robotics.BCRoboticsBoards;
import buildcraft.robotics.BCRoboticsBoards.BoardEntry;
import buildcraft.robotics.BCRoboticsItems;
import buildcraft.robotics.item.ItemRedstoneBoard;
import buildcraft.robotics.item.ItemRobot;
import buildcraft.silicon.BCSiliconGuis;
import buildcraft.silicon.BCSiliconItems;
import buildcraft.silicon.item.ItemPluggableLens;
import buildcraft.silicon.BCSiliconConfig;
import buildcraft.silicon.BCSiliconRecipes;
import buildcraft.silicon.container.ContainerAssemblyTable;
import buildcraft.silicon.gate.EnumGateMaterial;
import buildcraft.silicon.gate.EnumGateModifier;
import buildcraft.silicon.gate.GateVariant;
import buildcraft.silicon.item.ItemPluggableGate;
import buildcraft.silicon.recipe.FacadeAssemblyRecipes;
import buildcraft.silicon.tile.TileProgrammingTable_Neptune;
import buildcraft.silicon.plug.FacadeBlockStateInfo;
import buildcraft.silicon.plug.FacadeStateManager;
import buildcraft.transport.BCTransportItems;
import buildcraft.transport.recipe.PipeRecipe;
import buildcraft.silicon.gui.GuiAssemblyTable;
import buildcraft.silicon.gui.GuiProgrammingTable;
import buildcraft.silicon.gui.GuiIntegrationTable;
import buildcraft.silicon.gui.GuiAdvancedCraftingTable;
import buildcraft.factory.gui.GuiAutoCraftItems;
import buildcraft.factory.client.gui.ScreenHeatExchange;
import buildcraft.energy.client.gui.GuiEngineIron_BC8;
import buildcraft.energy.client.gui.GuiEngineStone_BC8;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.fabric.constants.FabricTypes;
import mezz.jei.api.fabric.ingredients.fluids.JeiFluidIngredient;
import mezz.jei.api.fabric.ingredients.fluids.IJeiFluidIngredient;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.IRecipeSlotBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.drawable.IDrawableAnimated;
import mezz.jei.api.gui.drawable.IDrawableStatic;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import com.mojang.datafixers.util.Either;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCatalystRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import mezz.jei.api.registration.ISubtypeRegistration;
import mezz.jei.api.registration.IVanillaCategoryExtensionRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import buildcraft.lib.fluid.FluidStack;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeInput;
import buildcraft.lib.compat.IngredientCompat;

@JeiPlugin
public class BuildCraftJeiPlugin implements IModPlugin {
    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath("buildcraftlib", "jei_plugin");

    private static RegistryAccess registryAccess() {
        Level level = Minecraft.getInstance().level;
        if (level != null) return level.registryAccess();
        // JEI can build recipe categories before a world is connected. Registered items
        // and facade previews must not crash client startup in that lifecycle phase.
        var connection = Minecraft.getInstance().getConnection();
        return connection == null ? RegistryAccess.EMPTY : connection.registryAccess();
    }

    public static final RecipeType<AssemblyJeiRecipe> ASSEMBLY = RecipeType.create("buildcraftsilicon", "assembly", AssemblyJeiRecipe.class);
    public static final RecipeType<ProgrammingRecipeView> PROGRAMMING = RecipeType.create("buildcraftsilicon", "programming", ProgrammingRecipeView.class);
    public static final RecipeType<IntegrationRecipeView> INTEGRATION = RecipeType.create("buildcraftsilicon", "integration", IntegrationRecipeView.class);
    public static final RecipeType<DistillationRecipeDefinition> DISTILLATION = RecipeType.create("buildcraftfactory", "distillation", DistillationRecipeDefinition.class);
    public static final RecipeType<HeatExchangeRecipeView> HEAT_EXCHANGE = RecipeType.create("buildcraftfactory", "heat_exchange", HeatExchangeRecipeView.class);
    public static final RecipeType<CombustionFuelRecipeView> COMBUSTION_FUEL = RecipeType.create("buildcraftenergy", "combustion_fuel", CombustionFuelRecipeView.class);

    private static final Map<ResourceLocation, GroupedAssemblyRecipe> GROUPED_ASSEMBLY_RECIPES = new LinkedHashMap<>();
    private static IJeiRuntime activeRuntime;
    private static List<RecipeHolder<AssemblyRecipeBasic>> publishedAssemblySource = List.of();
    private static List<AssemblyJeiRecipe> publishedAssemblyRecipes = List.of();
    private static long publishedAssemblyApiGeneration = -1;
    private static List<ProgrammingRecipeView> publishedProgramming = List.of();
    private static List<IntegrationRecipeView> publishedIntegration = List.of();
    private static List<DistillationRecipeDefinition> publishedDistillation = List.of();
    private static List<HeatExchangeRecipeView> publishedHeatExchange = List.of();
    private static List<CombustionFuelRecipeView> publishedFuels = List.of();

    public ResourceLocation getPluginUid() {
        return UID;
    }

    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        // These rectangles are relative to each GUI's top-left corner, not the screen.
        // Keep item slots, page selectors, and recipe-book controls outside the hit areas.
        // The vertical power gauges are only 4px wide: pad their hitboxes so JEI is usable.
        registration.addRecipeClickArea(GuiAssemblyTable.class, 83, 35, 10, 72, ASSEMBLY);
        registration.addRecipeClickArea(GuiProgrammingTable.class, 160, 35, 12, 72, PROGRAMMING);
        registration.addRecipeClickArea(GuiIntegrationTable.class, 160, 21, 12, 72, INTEGRATION);
        // The advanced crafting arrow is a clearer shortcut than its thin power bar.
        registration.addRecipeClickArea(GuiAdvancedCraftingTable.class, 93, 32, 23, 16, RecipeTypes.CRAFTING);
        registration.addRecipeClickArea(GuiAutoCraftItems.class, 90, 47, 23, 10, RecipeTypes.CRAFTING);
        // BCU progress/help rectangle; excludes fluid tanks and item slots.
        registration.addRecipeClickArea(ScreenHeatExchange.class, 73, 36, 30, 21, HEAT_EXCHANGE);
        registration.addRecipeClickArea(GuiEngineStone_BC8.class, 81, 25, 14, 14, RecipeTypes.FUELING);
        registration.addGenericGuiContainerHandler(GuiBC8.class, new IGuiContainerHandler<GuiBC8<?>>() {
            public List<Rect2i> getGuiExtraAreas(GuiBC8<?> screen) {
                List<Rect2i> areas = new ArrayList<>();
                for (IGuiElement element : screen.mainGui.shownElements) {
                    if (!(element instanceof Ledger_Neptune ledger)) {
                        continue;
                    }

                    int x = Mth.floor(ledger.getX()) - 1;
                    int y = Mth.floor(ledger.getY()) - 1;
                    int endX = Mth.ceil(ledger.getX() + ledger.getWidth()) + 1;
                    int endY = Mth.ceil(ledger.getY() + ledger.getHeight()) + 1;
                    int width = endX - x;
                    int height = endY - y;
                    if (width > 0 && height > 0) {
                        areas.add(new Rect2i(x, y, width, height));
                    }
                }
                return areas;
            }
        });
    }

    public void registerItemSubtypes(ISubtypeRegistration registration) {
        // Pipe dye changes appearance, not recipe identity. Keeping it out of subtype keys lets
        // R/U on dyed pipes find the same server recipe instead of an unindexed colour variant.
        registration.registerSubtypeInterpreter(BCRoboticsItems.REDSTONE_BOARD.get(),
                (stack, context) -> BCRoboticsBoards.getBoard(stack).key());
        // Battery charge does not define a different robot recipe.
        registration.registerSubtypeInterpreter(BCRoboticsItems.ROBOT.get(),
                (stack, context) -> BCRoboticsBoards.getRobotBoard(stack).key());
        registration.registerSubtypeInterpreter(BCSiliconItems.PLUG_FACADE_ITEM.get(),
                (stack, context) -> getFacadeSubtype(stack));

        // Gates share one item id. Grouping the subtype by material keeps JEI's use lookup useful:
        // pressing U on a gold gate shows only the gold base/modifier pages instead of every gate recipe.
        registration.registerSubtypeInterpreter(BCSiliconItems.PLUG_GATE_ITEM.get(),
                (stack, context) -> ItemPluggableGate.getVariant(stack).material.tag);

        // Lens colour/filter state is stored in Damage NBT on a single item. Expose it to JEI so focused
        // recipe lookups can select the matching variant inside the grouped lens pages.
        registration.registerSubtypeInterpreter(BCSiliconItems.PLUG_LENS_ITEM.get(),
                (stack, context) -> Integer.toString(ItemPluggableLens.getData(stack).getItemDamage()));
    }

    public void registerVanillaCategoryExtensions(IVanillaCategoryExtensionRegistration registration) {
        registration.getCraftingCategory().addExtension(PipeRecipe.class, PipeCraftingCategoryExtension.INSTANCE);
    }

    public void registerCategories(IRecipeCategoryRegistration registration) {
        IGuiHelper guiHelper = registration.getJeiHelpers().getGuiHelper();
        registration.addRecipeCategories(
                new AssemblyCategory(guiHelper),
                new ProgrammingCategory(guiHelper),
                new IntegrationCategory(guiHelper),
                new DistillationCategory(guiHelper),
                new HeatExchangeCategory(guiHelper),
                new CombustionFuelCategory(guiHelper)
        );
    }

    public void registerRecipes(IRecipeRegistration registration) {
        List<RecipeHolder<AssemblyRecipeBasic>> source = clientAssemblyRecipes();
        List<AssemblyJeiRecipe> assemblyRecipes = collectAssemblyRecipes(source);
        publishedAssemblySource = source;
        publishedAssemblyRecipes = assemblyRecipes;
        publishedAssemblyApiGeneration = BuildCraftApi.service(BuildCraftServices.MACHINE_RECIPES).snapshot().generation().id();
        registration.addRecipes(ASSEMBLY, assemblyRecipes);

        BCRoboticsBoards.init();
        List<ProgrammingRecipeView> programming = getSortedProgrammingRecipes();
        List<IntegrationRecipeView> integration = collectIntegrationRecipes();
        publishedProgramming = List.copyOf(programming);
        registration.addRecipes(PROGRAMMING, programming);
        publishedIntegration = List.copyOf(integration);
        registration.addRecipes(INTEGRATION, integration);

        MachineRecipeService machineRecipes = BuildCraftApi.service(BuildCraftServices.MACHINE_RECIPES);
        publishedDistillation = ClientMachineRecipeCatalog.visibleRecipes(DistillationRecipeDefinition.class);
        registration.addRecipes(DISTILLATION, publishedDistillation);

        List<HeatExchangeRecipeView> heatExchange = ClientMachineRecipeCatalog.visibleRecipes(HeatExchangeRecipeDefinition.class).stream()
                .filter(recipe -> !recipe.output().isEmpty())
                .map(HeatExchangeRecipeView::new)
                .toList();
        publishedHeatExchange = List.copyOf(heatExchange);
        registration.addRecipes(HEAT_EXCHANGE, heatExchange);

        EnergyFluidService energyFluids = BuildCraftApi.service(BuildCraftServices.ENERGY_FLUIDS);
        List<CombustionFuelRecipeView> fuels = energyFluids.fuels().stream()
                .map(match -> match.profile())
                .filter(fuel -> !fuelDisplayVariants(fuel).isEmpty())
                .map(CombustionFuelRecipeView::new)
                .toList();
        publishedFuels = List.copyOf(fuels);
        registration.addRecipes(COMBUSTION_FUEL, fuels);
    }

    public void registerRecipeCatalysts(IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(new ItemStack(BCSiliconItems.ASSEMBLY_TABLE_ITEM.get()), ASSEMBLY);
        registration.addRecipeCatalyst(new ItemStack(BCSiliconItems.PROGRAMMING_TABLE_ITEM.get()), PROGRAMMING);
        registration.addRecipeCatalyst(new ItemStack(BCSiliconItems.INTERGRATION_TABLE_ITEM.get()), INTEGRATION);
        registration.addRecipeCatalyst(new ItemStack(BCFactoryItems.DISTILLER_BLOCK_ITEM.get()), DISTILLATION);
        registration.addRecipeCatalyst(new ItemStack(BCFactoryItems.HEAT_EXCHANGE_BLOCK_ITEM.get()), HEAT_EXCHANGE);
        registration.addRecipeCatalyst(new ItemStack(BCEnergyBlocks.ENGINE_IRON_ITEM.get()), COMBUSTION_FUEL);

        // Original BuildCraftCompat behaviour: both automated crafting tables
        // expose vanilla crafting recipes, and the steam engine is a fuel catalyst.
        registration.addRecipeCatalyst(new ItemStack(BCFactoryItems.AUTO_BENCH_ITEM.get()), RecipeTypes.CRAFTING);
        registration.addRecipeCatalyst(new ItemStack(BCSiliconItems.ADVANCED_CRAFTING_TABLE_ITEM.get()), RecipeTypes.CRAFTING);
        registration.addRecipeCatalyst(new ItemStack(BCEnergyBlocks.ENGINE_STONE_ITEM.get()), RecipeTypes.FUELING);
    }

    public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        registration.addRecipeTransferHandler(new AutoWorkbenchRecipeTransferHandler(), RecipeTypes.CRAFTING);
        registration.addRecipeTransferHandler(new AdvancedCraftingRecipeTransferHandler(), RecipeTypes.CRAFTING);
        registration.addRecipeTransferHandler(
                ContainerAssemblyTable.class,
                BCSiliconGuis.MENU_ASSEMBLY_TABLE.get(),
                ASSEMBLY,
                36, 12,
                0, 36
        );
    }

    private static ItemStack assemblyResult(AssemblyRecipeBasic recipe) {
        if (recipe instanceof FacadeAssemblyRecipes facade) {
            return facade.getResultItem(registryAccess()).copy();
        }
        // Recipe#getResultItem no longer exists in the native Recipe interface.
        return recipe.getOutputPreviews().stream().filter(stack -> !stack.isEmpty())
                .findFirst().map(ItemStack::copy).orElse(ItemStack.EMPTY);
    }

    /** Reload the server-authoritative recipe list even if JEI registered before login sync. */
    private static List<AssemblyJeiRecipe> collectAssemblyRecipes(List<RecipeHolder<AssemblyRecipeBasic>> source) {
        List<AssemblyJeiRecipe> assemblyRecipes = source.stream()
                .filter(holder -> !ClientMachineRecipeCatalog.isDenied("assembly_table", holder.id()))
                .map(holder -> new AssemblyJeiRecipe(holder.id(), holder.value()))
                .collect(Collectors.toCollection(ArrayList::new));
        // Registered addon recipes are not Minecraft recipe holders; publish their previews as well.
        for (var entry : BuildCraftApi.service(BuildCraftServices.MACHINE_RECIPES).assemblyRecipes()) {
            ApiAssemblyRecipeAdapter adapter = ApiAssemblyRecipeAdapter.fromService(entry.id());
            if (!ClientMachineRecipeCatalog.isDenied("assembly_table", entry.id())
                && adapter != null && !adapter.getOutputPreviews().isEmpty()) {
                assemblyRecipes.add(new AssemblyJeiRecipe(entry.id(), adapter));
            }
        }
        boolean hadFacadeRecipe = assemblyRecipes.removeIf(view -> view.recipe() instanceof FacadeAssemblyRecipes);
        if (hadFacadeRecipe && BCSiliconConfig.enableFacades) {
            assemblyRecipes.add(new AssemblyJeiRecipe(
                    ResourceLocation.fromNamespaceAndPath("buildcraftsilicon", "jei/facades"),
                    FacadeAssemblyJeiRecipe.create()));
        }
        return List.copyOf(groupAssemblyRecipes(assemblyRecipes));
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        activeRuntime = runtime;
        // Immediately reconcile the snapshot registered before runtime startup, then
        // handle subsequent logins and /reloads using the same callback.
        if (!assemblyTickRegistered) {
            assemblyTickRegistered = true;
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> refreshAssemblyRecipes());
        }
        refreshAssemblyRecipes();
        ClientMachineRecipeCatalog.setListener(BuildCraftJeiPlugin::refreshAssemblyRecipes);
    }

    private static boolean assemblyTickRegistered;

    private static List<RecipeHolder<AssemblyRecipeBasic>> clientAssemblyRecipes() {
        var level = net.minecraft.client.Minecraft.getInstance().level;
        return level == null ? List.of() : level.getRecipeManager().getAllRecipesFor(buildcraft.silicon.BCSiliconRecipes.ASSEMBLY_TYPE.get());
    }

    private static void refreshAssemblyRecipes() {
        IJeiRuntime runtime = activeRuntime;
        if (runtime == null) return;
        List<RecipeHolder<AssemblyRecipeBasic>> source = clientAssemblyRecipes();
        long generation = BuildCraftApi.service(BuildCraftServices.MACHINE_RECIPES).snapshot().generation().id();
        if (!(source.equals(publishedAssemblySource) && publishedAssemblyApiGeneration == generation)) {
        List<AssemblyJeiRecipe> updated = collectAssemblyRecipes(source);
        // JEI has no removeRecipes API. Hide stale pages, then publish the new
        // set so a datapack reload (including an empty list) never shows old recipes.
        if (!publishedAssemblyRecipes.isEmpty()) {
            runtime.getRecipeManager().hideRecipes(ASSEMBLY, publishedAssemblyRecipes);
        }
        if (!updated.isEmpty()) {
            runtime.getRecipeManager().addRecipes(ASSEMBLY, updated);
        }
        publishedAssemblySource = source;
        publishedAssemblyRecipes = updated;
        publishedAssemblyApiGeneration = generation;
        }
        refreshOtherRecipes(runtime);
    }

    /** Reconcile every API-backed JEI category after recipe or datapack sync. */
    private static List<ItemStack> hiddenOilBuckets = List.of();
    private static List<IJeiFluidIngredient> hiddenOilFluids = List.of();
    private static boolean oilIngredientsHidden;

    private static void refreshOilIngredients(IJeiRuntime runtime) {
        boolean classic = buildcraft.energy.OilIndustry.classic();
        if (classic == oilIngredientsHidden) return;
        var manager = runtime.getIngredientManager();
        if (classic) {
            hiddenOilBuckets = manager.getAllIngredients(VanillaTypes.ITEM_STACK).stream().filter(stack -> {
                var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                return id != null && !buildcraft.energy.OilIndustry.bucketEnabled(id.getNamespace(), id.getPath());
            }).toList();
            List<FluidStack> hidden = new ArrayList<>();
            for (var fluid : buildcraft.energy.BCEnergyFluids.allFluids) {
                var id = BuiltInRegistries.FLUID.getKey(fluid);
                if (id != null && !buildcraft.energy.OilIndustry.fluidEnabled(id.getNamespace(), id.getPath())) {
                    hidden.add(new FluidStack(fluid, 1000));
                }
            }
            hiddenOilFluids = jeiFluids(hidden);
            if (!hiddenOilBuckets.isEmpty()) manager.removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK, hiddenOilBuckets);
            if (!hiddenOilFluids.isEmpty()) manager.removeIngredientsAtRuntime(FabricTypes.FLUID_STACK, hiddenOilFluids);
        } else {
            if (!hiddenOilBuckets.isEmpty()) manager.addIngredientsAtRuntime(VanillaTypes.ITEM_STACK, hiddenOilBuckets);
            if (!hiddenOilFluids.isEmpty()) manager.addIngredientsAtRuntime(FabricTypes.FLUID_STACK, hiddenOilFluids);
            hiddenOilBuckets = List.of();
            hiddenOilFluids = List.of();
        }
        oilIngredientsHidden = classic;
    }

    private static void refreshOtherRecipes(IJeiRuntime runtime) {
        refreshOilIngredients(runtime);
        BCRoboticsBoards.init();
        List<ProgrammingRecipeView> programming = getSortedProgrammingRecipes();
        List<IntegrationRecipeView> integration = collectIntegrationRecipes();
        reconcile(runtime, PROGRAMMING, publishedProgramming, programming);
        reconcile(runtime, INTEGRATION, publishedIntegration, integration);
        publishedProgramming = List.copyOf(programming);
        publishedIntegration = List.copyOf(integration);

        MachineRecipeService recipes = BuildCraftApi.service(BuildCraftServices.MACHINE_RECIPES);
        List<DistillationRecipeDefinition> distillation = ClientMachineRecipeCatalog.visibleRecipes(DistillationRecipeDefinition.class);
        List<HeatExchangeRecipeView> heat = ClientMachineRecipeCatalog.visibleRecipes(HeatExchangeRecipeDefinition.class).stream().filter(r -> !r.output().isEmpty())
            .map(HeatExchangeRecipeView::new).toList();
        List<CombustionFuelRecipeView> fuels = BuildCraftApi.service(BuildCraftServices.ENERGY_FLUIDS)
            .fuels().stream().map(match -> match.profile())
            .filter(f -> !fuelDisplayVariants(f).isEmpty())
            .map(CombustionFuelRecipeView::new).toList();
        reconcile(runtime, DISTILLATION, publishedDistillation, distillation);
        reconcile(runtime, HEAT_EXCHANGE, publishedHeatExchange, heat);
        reconcile(runtime, COMBUSTION_FUEL, publishedFuels, fuels);
        publishedDistillation = List.copyOf(distillation);
        publishedHeatExchange = List.copyOf(heat);
        publishedFuels = List.copyOf(fuels);
    }

    private static <T> void reconcile(IJeiRuntime runtime, RecipeType<T> type, List<T> previous, List<T> next) {
        if (previous.equals(next)) return;
        List<T> removed = previous.stream().filter(recipe -> !next.contains(recipe)).toList();
        List<T> introduced = next.stream().filter(recipe -> !previous.contains(recipe)).toList();
        if (!removed.isEmpty()) runtime.getRecipeManager().hideRecipes(type, removed);
        if (!introduced.isEmpty()) runtime.getRecipeManager().addRecipes(type, introduced);
        // A previously hidden recipe must be made visible again after a /reload.
        // addRecipes alone does not clear JEI's hidden-recipe state.
        if (!next.isEmpty()) runtime.getRecipeManager().unhideRecipes(type, next);
    }

    @Override
    public void onRuntimeUnavailable() {
        oilIngredientsHidden = false;
        hiddenOilBuckets = List.of();
        hiddenOilFluids = List.of();
        ClientMachineRecipeCatalog.setListener(null);
        activeRuntime = null;
        publishedAssemblySource = List.of();
        publishedAssemblyRecipes = List.of();
        publishedAssemblyApiGeneration = -1;
        publishedProgramming = List.of();
        publishedIntegration = List.of();
        publishedDistillation = List.of();
        publishedHeatExchange = List.of();
        publishedFuels = List.of();
        GROUPED_ASSEMBLY_RECIPES.clear();
    }

    private static List<AssemblyJeiRecipe> groupAssemblyRecipes(List<AssemblyJeiRecipe> recipes) {
        GROUPED_ASSEMBLY_RECIPES.clear();
        Map<GroupedAssemblyKey, List<AssemblyJeiRecipe>> grouped = new LinkedHashMap<>();
        List<AssemblyJeiRecipe> result = new ArrayList<>();

        for (AssemblyJeiRecipe recipe : recipes) {
            GroupedAssemblyKey key = getGroupedAssemblyKey(recipe);
            if (key == null) {
                result.add(recipe);
            } else {
                grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(recipe);
            }
        }

        for (Map.Entry<GroupedAssemblyKey, List<AssemblyJeiRecipe>> entry : grouped.entrySet()) {
            addGroupedAssemblyRecipe(result, entry.getKey(), entry.getValue());
        }
        return result;
    }

    private static GroupedAssemblyKey getGroupedAssemblyKey(AssemblyJeiRecipe view) {
        AssemblyRecipeBasic recipe = view.recipe();
        // Multi-output addon recipes must not be folded into a one-output classic group.
        if (recipe.getOutputPreviews().stream().filter(stack -> stack != null && !stack.isEmpty()).count() > 1) return null;
        ItemStack output = assemblyResult(recipe);
        if (output.getItem() == BCSiliconItems.PLUG_LENS_ITEM.get()) {
            boolean filter = recipe.getInputsFor(output).stream()
                    .anyMatch(input -> input.ingredient.test(new ItemStack(Items.IRON_BARS)));
            return new GroupedAssemblyKey(filter ? GroupedAssemblyKind.LENS_FILTER : GroupedAssemblyKind.LENS, null);
        }

        ResourceLocation outputId = BuiltInRegistries.ITEM.getKey(output.getItem());
        if (outputId != null
                && outputId.getNamespace().equals("buildcrafttransport")
                && outputId.getPath().startsWith("wire/")) {
            // Group only the original redstone + one dye recipe. Addon wire recipes
            // can have entirely different inputs; grouping them invents ingredients.
            Set<IngredientStack> wireInputs = recipe.getInputsFor(output);
            if (wireInputs.size() != 2) return null;
            int redstoneInputs = 0;
            int dyeInputs = 0;
            for (IngredientStack input : wireInputs) {
                if (input.count != 1) return null;
                if (input.ingredient.test(new ItemStack(Items.REDSTONE))) {
                    redstoneInputs++;
                } else {
                    List<ItemStack> choices = expandIngredient(input);
                    if (!choices.isEmpty() && choices.stream().allMatch(stack ->
                            stack.getItem() instanceof net.minecraft.world.item.DyeItem)) {
                        dyeInputs++;
                    }
                }
            }
            return redstoneInputs == 1 && dyeInputs == 1
                    ? new GroupedAssemblyKey(GroupedAssemblyKind.WIRE, null) : null;
        }

        if (output.getItem() == BCSiliconItems.PLUG_GATE_ITEM.get()) {
            GateVariant variant = ItemPluggableGate.getVariant(output);
            if (variant.material.canBeModified) {
                GroupedAssemblyKind kind = variant.modifier == EnumGateModifier.NO_MODIFIER
                        ? GroupedAssemblyKind.GATE_BASE
                        : GroupedAssemblyKind.GATE_MODIFIER;
                return new GroupedAssemblyKey(kind, variant.material);
            }
        }
        return null;
    }

    private static void addGroupedAssemblyRecipe(List<AssemblyJeiRecipe> target, GroupedAssemblyKey key,
            List<AssemblyJeiRecipe> variants) {
        if (variants.isEmpty()) {
            return;
        }
        variants.sort(groupedAssemblyComparator(key));
        AssemblyJeiRecipe representative = variants.get(0);
        GROUPED_ASSEMBLY_RECIPES.put(
                representative.id(),
                new GroupedAssemblyRecipe(key, List.copyOf(variants))
        );
        target.add(representative);
    }

    private static Comparator<AssemblyJeiRecipe> groupedAssemblyComparator(GroupedAssemblyKey key) {
        return switch (key.kind()) {
            case LENS, LENS_FILTER -> Comparator.comparingInt(view -> ItemPluggableLens.getData(assemblyResult(view.recipe())).getItemDamage());
            case WIRE -> Comparator.comparing(view -> String.valueOf(BuiltInRegistries.ITEM.getKey(assemblyResult(view.recipe()).getItem())));
            case GATE_BASE, GATE_MODIFIER -> Comparator
                    .comparingInt((AssemblyJeiRecipe view) -> ItemPluggableGate.getVariant(assemblyResult(view.recipe())).logic.ordinal())
                    .thenComparingInt(view -> ItemPluggableGate.getVariant(assemblyResult(view.recipe())).modifier.ordinal());
        };
    }

    /** JEI-side holder-aware identity for 1.21 recipes. */
    private record AssemblyJeiRecipe(ResourceLocation id, AssemblyRecipeBasic recipe) {
    }

    private enum GroupedAssemblyKind {
        LENS,
        LENS_FILTER,
        WIRE,
        GATE_BASE,
        GATE_MODIFIER
    }

    private record GroupedAssemblyKey(GroupedAssemblyKind kind, EnumGateMaterial gateMaterial) {
    }

    private record GroupedAssemblyRecipe(GroupedAssemblyKey key, List<AssemblyJeiRecipe> variants) {
    }

    private static List<AssemblyJeiRecipe> getFocusedAssemblyVariants(List<AssemblyJeiRecipe> variants, IFocusGroup focuses) {
        List<ItemStack> focused = new ArrayList<>();
        focuses.getFocuses(RecipeIngredientRole.INPUT)
                .map(BuildCraftJeiPlugin::getFocusedItemStack)
                .filter(stack -> !stack.isEmpty())
                .forEach(focused::add);
        focuses.getFocuses(RecipeIngredientRole.OUTPUT)
                .map(BuildCraftJeiPlugin::getFocusedItemStack)
                .filter(stack -> !stack.isEmpty())
                .forEach(focused::add);
        if (focused.isEmpty()) {
            return variants;
        }
        List<AssemblyJeiRecipe> matches = variants.stream().filter(view -> {
            AssemblyRecipeBasic recipe = view.recipe();
            ItemStack output = assemblyResult(recipe);
            for (ItemStack stack : focused) {
                if (ItemStack.isSameItemSameComponents(output, stack)) {
                    return true;
                }
                for (IngredientStack input : recipe.getInputsFor(output)) {
                    if (input.ingredient.test(stack)) {
                        return true;
                    }
                }
            }
            return false;
        }).toList();
        return matches.isEmpty() ? variants : matches;
    }

    private static List<ItemStack> expandIngredient(IngredientStack ingredientStack) {
        List<ItemStack> stacks = new ArrayList<>();
        for (ItemStack stack : IngredientCompat.getItems(ingredientStack.ingredient)) {
            ItemStack copy = stack.copy();
            copy.setCount(Math.max(1, ingredientStack.count));
            stacks.add(copy);
        }
        return stacks;
    }

    private static List<ItemStack> expandIngredient(Ingredient ingredient, int count) {
        List<ItemStack> stacks = new ArrayList<>();
        for (ItemStack stack : IngredientCompat.getItems(ingredient)) {
            ItemStack copy = stack.copy();
            copy.setCount(Math.max(1, count));
            stacks.add(copy);
        }
        return stacks;
    }

    private static List<ItemStack> expandChangingStack(ChangingItemStack changing) {
        List<ItemStack> stacks = new ArrayList<>();
        for (ItemStackKey key : changing.getOptions()) {
            ItemStack copy = key.baseStack.copy();
            if (!copy.isEmpty()) {
                stacks.add(copy);
            }
        }
        return stacks;
    }

    /** JEI displays the server's complete Integration Table catalog, not just robot boards. */
    private static List<IntegrationRecipeView> collectIntegrationRecipes() {
        List<IntegrationRecipeView> recipes = new ArrayList<>();
        // Installing a board is independent from whether the board is programmable.
        // The robot-board operation is defined by one JSON recipe but expands into
        // individual JEI previews for every board. A remote catalogue may not carry
        // a preview for a Java-backed handler, so use the local registered definition
        // as a display fallback only for this known built-in operation. The server's
        // blacklist still has absolute priority over both sources.
        var robotRecipeId = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
            "buildcraftrobotics", "integration_table/robot_board_integration");
        if (!ClientMachineRecipeCatalog.isDenied("integration_table", robotRecipeId)) {
            RecipeDefinition robotRecipe = ClientMachineRecipeCatalog.visibleDefinition("integration_table", robotRecipeId);
            if (!(robotRecipe instanceof IntegrationRecipeDefinition)) {
                robotRecipe = BuildCraftApi.service(BuildCraftServices.MACHINE_RECIPES)
                    .snapshot().resolved(robotRecipeId).map(defined -> defined.value()).orElse(null);
            }
            if (robotRecipe instanceof buildcraft.robotics.recipes.RobotIntegrationRecipe) {
                for (BoardEntry board : BCRoboticsBoards.robotEntries()) {
                    recipes.add(new IntegrationRecipeView(board));
                }
            }
        }
        for (StaticIntegrationRecipe recipe : ClientMachineRecipeCatalog.visibleRecipes(StaticIntegrationRecipe.class)) {
            recipes.add(new IntegrationRecipeView(recipe));
        }
        return List.copyOf(recipes);
    }

    /** Expand item and tag inputs into JEI-visible stacks without losing ingredient counts. */
    private static List<ItemStack> integrationIngredientStacks(CountedIngredient ingredient) {
        List<ItemStack> stacks = new ArrayList<>();
        for (ItemStack stack : IngredientCompat.getItems(ingredient.ingredient())) {
            if (stack == null || stack.isEmpty()) continue;
            ItemStack copy = stack.copy();
            copy.setCount(Math.min(ingredient.count(), copy.getMaxStackSize()));
            stacks.add(copy);
        }
        return List.copyOf(stacks);
    }

    private static List<ProgrammingRecipeView> getSortedProgrammingRecipes() {
        BCRoboticsBoards.init();
        List<ProgrammingRecipeView> recipes = new ArrayList<>();
        for (buildcraft.api.v2.recipe.ProgrammingRecipeDefinition definition : ProgrammingRecipeAccess.options(true)) {
            BoardEntry board = BCRoboticsBoards.getByKey(definition.boardKey());
            if (board != BCRoboticsBoards.EMPTY) {
                recipes.add(new ProgrammingRecipeView(board, definition.requiredMicroJoules()));
            }
        }
        return List.copyOf(recipes);
    }

    private static String formatMj(long microJoules) {
        if (BCLibConfig.hidePowerValues) {
            return sanitizeJeiText(LocaleUtil.localize("buildcraft.value.hidden"));
        }
        return sanitizeJeiText(MjFormatting.formatMicroMj(Math.max(0L, microJoules)) + " MJ");
    }

    private static String sanitizeJeiText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text
                .replace('\u00A0', ' ')
                .replace('\u202F', ' ')
                .replace('\u2009', ' ')
                .replace('\u2007', ' ')
                .replace("\u00B5", "u")
                .replace("\u03BC", "u")
                .replace("\u2192", "->")
                .replace("\u2013", "-")
                .replace("\u2014", "-");
    }

    private static Component sanitizeJeiComponent(Component component) {
        String original = component.getString();
        String sanitized = sanitizeJeiText(original);
        return original.equals(sanitized) ? component : Component.literal(sanitized).withStyle(component.getStyle());
    }

    private static void sanitizeFluidTooltip(ITooltipBuilder tooltip) {
        var lines = tooltip.getLines();
        if (BCLibConfig.hideFluidValues) {
            var name = lines.isEmpty() ? null : lines.getFirst();
            lines.clear();
            if (name != null) lines.add(name);
            tooltip.add(Component.translatable("buildcraft.value.hidden"));
            return;
        }
        // Keep custom graphical tooltip components intact.
        lines.replaceAll(line -> line.map(text -> Either.left(
                text instanceof Component component ? sanitizeJeiComponent(component)
                        : Component.literal(sanitizeJeiText(text.getString()))), Either::right));
    }

    /**
     * JEI Fabric expects IJeiFluidIngredient, not the mutable BCCE millibucket
     * FluidStack. Preserve fluid components and perform an exact mB-to-droplets
     * conversion. Never modify the server recipe value during presentation.
     */
    private static List<IJeiFluidIngredient> jeiFluids(List<FluidStack> source) {
        List<IJeiFluidIngredient> fluids = new ArrayList<>();
        for (FluidStack fluid : source) {
            if (fluid == null || fluid.isEmpty()) continue;
            long droplets = Math.multiplyExact((long) fluid.getAmount(), FluidConstants.BUCKET / 1_000L);
            fluids.add(new JeiFluidIngredient(
                net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant.of(
                    fluid.getFluid(), fluid.getComponentsPatch()), droplets));
        }
        return fluids;
    }

    private static ItemStack createFilledBucketStack(FluidStack fluidStack) {
        if (fluidStack == null || fluidStack.isEmpty()) {
            return ItemStack.EMPTY;
        }

        FluidStack bucketFluid = fluidStack.copy();
        bucketFluid.setAmount(1_000);
        var item = bucketFluid.getFluid().getBucket();
        ItemStack bucket = item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
        if (!bucket.isEmpty()) {
            bucket.setCount(1);
        }
        return bucket;
    }

    private static void addFilledBucketFocus(IRecipeLayoutBuilder builder, RecipeIngredientRole role,
            FluidStack fluidStack) {
        ItemStack bucket = createFilledBucketStack(fluidStack);
        if (!bucket.isEmpty()) {
            builder.addInvisibleIngredients(role).addItemStack(bucket);
        }
    }

    private static IRecipeSlotBuilder addFluidSlot(IRecipeLayoutBuilder builder, RecipeIngredientRole role, int x, int y,
            FluidStack fluidStack, IDrawable slotBackground) {
        FluidStack shownFluid = fluidStack.copy();
        List<FluidStack> equivalentFluids = FluidCompatRegistry.getEquivalentStacks(shownFluid, "buildcraftenergy");
        if (equivalentFluids.isEmpty()) {
            equivalentFluids = List.of(shownFluid);
        }

        IRecipeSlotBuilder slot = builder.addSlot(role, x, y);
        if (slotBackground != null) {
            slot.setBackground(slotBackground, -1, -1);
        }
        slot.setFluidRenderer(Math.max(1L, (long) shownFluid.getAmount() * (FluidConstants.BUCKET / 1_000L)), false, 16, 16)
                .addIngredients(FabricTypes.FLUID_STACK, jeiFluids(equivalentFluids))
                .addRichTooltipCallback((recipeSlotView, tooltip) -> sanitizeFluidTooltip(tooltip));

        for (FluidStack equivalentFluid : equivalentFluids) {
            addFilledBucketFocus(builder, role, equivalentFluid);
        }
        return slot;
    }

    public record ProgrammingRecipeView(BoardEntry board, long requiredMicroJoules) {
        public ItemStack input() {
            return new ItemStack(BCRoboticsItems.REDSTONE_BOARD.get());
        }

        public ItemStack output() {
            return ItemRedstoneBoard.createStack(board);
        }

    }

    /** Robot-board transformations and arbitrary fixed datapack recipes share the JEI category. */
    public record IntegrationRecipeView(BoardEntry board, StaticIntegrationRecipe fixed) {
        public IntegrationRecipeView(BoardEntry board) { this(board, null); }
        public IntegrationRecipeView(StaticIntegrationRecipe fixed) { this(null, fixed); }

        public ItemStack robotInput() {
            return new ItemStack(BCRoboticsItems.ROBOT.get());
        }

        public ItemStack boardInput() {
            return ItemRedstoneBoard.createStack(board);
        }

        public ItemStack output() {
            return fixed != null ? fixed.result()
                : ItemRobot.createRobotStack(board, BalanceConfig.robotSafetyEnergy());
        }

        public long requiredMicroJoules() {
            if (fixed != null) return fixed.requiredMicroJoules(fixed.result());
            RecipeDefinition definition = ClientMachineRecipeCatalog.visibleDefinition("integration_table",
                ResourceLocation.fromNamespaceAndPath("buildcraftrobotics", "integration_table/robot_board_integration"));
            if (!(definition instanceof IntegrationRecipeDefinition)) {
                var id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                    "buildcraftrobotics", "integration_table/robot_board_integration");
                definition = BuildCraftApi.service(BuildCraftServices.MACHINE_RECIPES)
                    .snapshot().resolved(id).map(entry -> entry.value()).orElse(null);
            }
            return definition instanceof IntegrationRecipeDefinition recipe ? recipe.requiredMicroJoules(output()) : 0L;
        }
    }

    public record HeatExchangeRecipeView(HeatExchangeRecipeDefinition recipe) {
        public boolean heating() {
            return recipe.kind() == RecipeDefinition.Kind.HEATING;
        }
    }

    private static List<FluidStack> fuelDisplayVariants(FuelProfile fuel) {
        List<FluidStack> variants = new ArrayList<>();
        if (fuel.representativeVariant().isPresent()) {
            FluidStack shown = FuelApiBridge.stackOfVariant(fuel.representativeVariant().get(), 1_000);
            if (shown != null && !shown.isEmpty()) variants.add(shown);
        } else {
            // Tag-backed profiles have no single representative. Publish all known
            // matching source fluids (bounded so addon tags cannot flood JEI).
            for (var fluid : BuiltInRegistries.FLUID) {
                if (variants.size() >= 64) break;
                if (fluid == net.minecraft.world.level.material.Fluids.EMPTY) continue;
                var id = BuiltInRegistries.FLUID.getKey(fluid);
                if (id == null) continue;
                var candidate = buildcraft.api.v2.fluid.FluidVariant.of(id);
                boolean matches;
                try {
                    matches = fuel.matcher().matches(candidate, FuelApiBridge.MATCH_CONTEXT);
                } catch (RuntimeException brokenMatcher) {
                    continue;
                }
                if (!matches) continue;
                FluidStack shown = FuelApiBridge.stackOfVariant(candidate, 1_000);
                if (shown != null && !shown.isEmpty()) variants.add(shown);
            }
        }
        return List.copyOf(variants);
    }

    public record CombustionFuelRecipeView(FuelProfile fuel) {
        public List<FluidStack> inputs() {
            return fuelDisplayVariants(fuel);
        }
        public FluidStack input() {
            List<FluidStack> inputs = inputs();
            return inputs.isEmpty() ? FluidStack.EMPTY : inputs.get(0);
        }

        public FluidStack residue() {
            return FuelApiBridge.stackOf(fuel.residuePerBucket());
        }
    }

    private static ItemStack createFacadeBaseRequirementStack() {
        if (!BCTransportItems.PIPE_STRUCTURE.isBound()) {
            return new ItemStack(Blocks.COBBLESTONE_WALL);
        }
        return new ItemStack(BCTransportItems.PIPE_STRUCTURE.get(), 3);
    }

    private static String getFacadeSubtype(ItemStack stack) {
        // Keep the wrapped block state in JEI's subtype identity. Collapsing every solid/hollow facade
        // into four coarse keys breaks R/U lookup because JEI can no longer distinguish facade materials.
        // Read the serialized facade envelope directly: this avoids resolving BlockStates/FacadeInstance here.
        var data = NBTUtilBC.getItemData(stack);
        if (!data.contains("facade")) {
            return null;
        }
        return data.getCompound("facade").toString();
    }

    private static ItemStack getFocusedItemStack(IFocus<?> focus) {
        return focus.getTypedValue().getIngredient(VanillaTypes.ITEM_STACK).orElse(ItemStack.EMPTY);
    }

    /**
     * Builds the facade recipe index once, deduplicated by the source ItemStack rather than by BlockState.
     * A furnace, stairs, etc. can expose many facade states for one inventory item; JEI only needs one
     * representative per unique input stack for U lookup. The sorted validFacadeStates map gives stable order.
     */
    private static List<FacadeBlockStateInfo> collectJeiFacadeInfos() {
        LinkedHashMap<ItemStackKey, FacadeBlockStateInfo> unique = new LinkedHashMap<>();
        for (FacadeBlockStateInfo info : FacadeStateManager.getIndexedStates()) {
            if (!info.isVisible || info.requiredStack.isEmpty()) {
                continue;
            }
            ItemStack required = info.requiredStack.copy();
            required.setCount(1);
            unique.putIfAbsent(new ItemStackKey(required), info);
        }
        return List.copyOf(unique.values());
    }

    private static List<ItemStack> createFacadeRequirementStacks(List<FacadeBlockStateInfo> infos) {
        List<ItemStack> stacks = new ArrayList<>(infos.size());
        for (FacadeBlockStateInfo info : infos) {
            stacks.add(info.requiredStack.copy());
        }
        return List.copyOf(stacks);
    }

    private static List<ItemStack> createFacadeOutputStacks(List<FacadeBlockStateInfo> infos, boolean hollow) {
        List<ItemStack> stacks = new ArrayList<>(infos.size());
        for (FacadeBlockStateInfo info : infos) {
            stacks.add(FacadeAssemblyRecipes.createFacadeStack(info, hollow));
        }
        return List.copyOf(stacks);
    }

    private static NonNullList<ItemStack> asNonNullList(List<ItemStack> stacks) {
        NonNullList<ItemStack> copy = NonNullList.create();
        copy.addAll(stacks);
        return copy;
    }

    private static class FacadeAssemblyJeiRecipe extends FacadeAssemblyRecipes {
        private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("buildcraftsilicon", "jei/facades");

        private final List<ItemStack> inputStacks;
        private final List<ItemStack> solidOutputs;
        private final List<ItemStack> hollowOutputs;

        private FacadeAssemblyJeiRecipe() {
            super(ID);
            List<FacadeBlockStateInfo> infos = collectJeiFacadeInfos();
            inputStacks = createFacadeRequirementStacks(infos);
            solidOutputs = createFacadeOutputStacks(infos, false);
            hollowOutputs = createFacadeOutputStacks(infos, true);
        }

        static FacadeAssemblyJeiRecipe create() {
            return new FacadeAssemblyJeiRecipe();
        }

        List<ItemStack> inputStacks() {
            return inputStacks;
        }

        List<ItemStack> solidOutputs() {
            return solidOutputs;
        }

        List<ItemStack> hollowOutputs() {
            return hollowOutputs;
        }

        public ChangingItemStack[] getRecipeInputs() {
            ChangingItemStack[] inputs = new ChangingItemStack[2];
            inputs[0] = new ChangingItemStack(createFacadeBaseRequirementStack());
            inputs[1] = inputStacks.isEmpty()
                    ? new ChangingItemStack(ItemStack.EMPTY)
                    : new ChangingItemStack(asNonNullList(inputStacks));
            return inputs;
        }

        public ChangingItemStack getRecipeOutputs() {
            if (solidOutputs.isEmpty()) {
                return new ChangingItemStack(ItemStack.EMPTY);
            }
            NonNullList<ItemStack> outputs = NonNullList.create();
            for (int i = 0; i < solidOutputs.size(); i++) {
                outputs.add(solidOutputs.get(i));
                outputs.add(hollowOutputs.get(i));
            }
            ChangingItemStack changing = new ChangingItemStack(outputs);
            changing.setTimeGap(500);
            return changing;
        }

        public ItemStack getResultItem(HolderLookup.Provider registryAccess) {
            if (solidOutputs.isEmpty()) {
                return super.getResultItem(registryAccess);
            }
            return solidOutputs.get(0);
        }

        public RecipeSerializer<? extends Recipe<RecipeInput>> getSerializer() {
            return BCSiliconRecipes.FACADE_SERIALIZER.get();
        }
    }

    private static class AssemblyCategory implements IRecipeCategory<AssemblyJeiRecipe> {
        private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
                "buildcraftsilicon", "textures/gui/assembly_table.png");
        private static final ResourceLocation JEI_BACKGROUND = ResourceLocation.fromNamespaceAndPath(
                "buildcraftsilicon", "textures/gui/jei/assembly_table_bc8.png");
        private final IGuiHelper guiHelper;
        private final IDrawable background;
        private final IDrawable icon;
        private final IDrawableStatic progressDrawable;
        private final Map<Integer, IDrawableAnimated> progressBars = new HashMap<>();

        AssemblyCategory(IGuiHelper guiHelper) {
            this.guiHelper = guiHelper;
            // BuildCraft 8's JEI category had 10 transparent pixels above the machine crop for the MJ label.
            // Baking that padding into a dedicated texture keeps the modern JEI layout pixel-identical.
            background = guiHelper.createDrawable(JEI_BACKGROUND, 0, 0, 166, 86);
            icon = guiHelper.createDrawableItemStack(new ItemStack(BCSiliconItems.ASSEMBLY_TABLE_ITEM.get()));
            progressDrawable = guiHelper.createDrawable(TEXTURE, 176, 48, 4, 70);
        }

        public RecipeType<AssemblyJeiRecipe> getRecipeType() {
            return ASSEMBLY;
        }

        public Component getTitle() {
            return Component.translatable("block.buildcraftsilicon.assembly_table");
        }

        @Override
        public int getWidth() {
            return background.getWidth();
        }

        @Override
        public int getHeight() {
            return background.getHeight();
        }

        public IDrawable getIcon() {
            return icon;
        }

        public void setRecipe(IRecipeLayoutBuilder builder, AssemblyJeiRecipe view, IFocusGroup focuses) {
            AssemblyRecipeBasic recipe = view.recipe();
            GroupedAssemblyRecipe grouped = GROUPED_ASSEMBLY_RECIPES.get(view.id());
            if (grouped != null) {
                setGroupedAssemblyRecipe(builder, grouped, focuses);
                return;
            }
            if (recipe instanceof FacadeAssemblyJeiRecipe facadeRecipe) {
                setFacadeRecipe(builder, facadeRecipe, focuses);
                return;
            }

            ItemStack result = assemblyResult(recipe);
            Set<IngredientStack> inputs = recipe.getInputsFor(result);
            int index = 0;
            for (IngredientStack input : inputs) {
                int x = 3 + (index % 3) * 18;
                int y = 12 + (index / 3) * 18;
                builder.addSlot(RecipeIngredientRole.INPUT, x, y)
                        .addItemStacks(expandIngredient(input));
                index++;
            }
            if (inputs.isEmpty()) {
                for (Ingredient input : recipe.getIngredients()) {
                    int x = 3 + (index % 3) * 18;
                    int y = 12 + (index / 3) * 18;
                    builder.addSlot(RecipeIngredientRole.INPUT, x, y)
                            .addItemStacks(expandIngredient(input, 1));
                    index++;
                }
            }
            List<ItemStack> outputs = recipe.getOutputPreviews().stream()
                    .filter(stack -> stack != null && !stack.isEmpty())
                    .map(ItemStack::copy).toList();
            if (outputs.isEmpty() && !result.isEmpty()) outputs = List.of(result);
            // Index component-sensitive ingredient variants as well as every output.
            for (ItemStack otherOutput : outputs) {
                if (ItemStack.isSameItemSameComponents(otherOutput, result)) continue;
                for (IngredientStack additionalInput : recipe.getInputsFor(otherOutput)) {
                    builder.addInvisibleIngredients(RecipeIngredientRole.INPUT)
                            .addItemStacks(expandIngredient(additionalInput));
                }
            }
            builder.addSlot(RecipeIngredientRole.OUTPUT, 111, 12)
                    .addItemStacks(outputs);
        }

        private void setGroupedAssemblyRecipe(IRecipeLayoutBuilder builder, GroupedAssemblyRecipe grouped,
                IFocusGroup focuses) {
            List<AssemblyJeiRecipe> variants = getFocusedAssemblyVariants(grouped.variants(), focuses);
            switch (grouped.key().kind()) {
                case LENS, LENS_FILTER -> setGroupedLensRecipe(builder, variants, grouped.key().kind() == GroupedAssemblyKind.LENS_FILTER);
                case WIRE -> setGroupedWireRecipe(builder, variants);
                case GATE_BASE -> setGroupedGateBaseRecipe(builder, variants);
                case GATE_MODIFIER -> setGroupedGateModifierRecipe(builder, variants);
            }
        }

        private void setGroupedLensRecipe(IRecipeLayoutBuilder builder, List<AssemblyJeiRecipe> variants, boolean filter) {
            List<ItemStack> glassInputs = new ArrayList<>();
            List<ItemStack> outputs = new ArrayList<>();
            for (AssemblyJeiRecipe view : variants) {
                AssemblyRecipeBasic variant = view.recipe();
                ItemStack output = assemblyResult(variant);
                outputs.add(output);
                for (IngredientStack input : variant.getInputsFor(output)) {
                    if (!input.ingredient.test(new ItemStack(Items.IRON_BARS))) {
                        List<ItemStack> expanded = expandIngredient(input);
                        if (!expanded.isEmpty()) {
                            glassInputs.add(expanded.get(0));
                            builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).addItemStacks(expanded);
                        }
                    }
                }
            }

            IRecipeSlotBuilder glassSlot = builder.addSlot(RecipeIngredientRole.INPUT, 3, 12)
                    .addItemStacks(glassInputs);
            if (filter) {
                builder.addSlot(RecipeIngredientRole.INPUT, 21, 12)
                        .addItemStack(new ItemStack(Items.IRON_BARS));
            }
            IRecipeSlotBuilder outputSlot = builder.addSlot(RecipeIngredientRole.OUTPUT, 111, 12)
                    .addItemStacks(outputs);
            builder.createFocusLink(glassSlot, outputSlot);
        }

        private void setGroupedWireRecipe(IRecipeLayoutBuilder builder, List<AssemblyJeiRecipe> variants) {
            List<ItemStack> dyes = new ArrayList<>();
            List<ItemStack> outputs = new ArrayList<>();
            for (AssemblyJeiRecipe view : variants) {
                AssemblyRecipeBasic variant = view.recipe();
                ItemStack output = assemblyResult(variant);
                outputs.add(output);
                for (IngredientStack input : variant.getInputsFor(output)) {
                    List<ItemStack> expanded = expandIngredient(input);
                    if (input.ingredient.test(new ItemStack(Items.REDSTONE))) {
                        continue;
                    }
                    if (!expanded.isEmpty()) {
                        dyes.add(expanded.get(0));
                        builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).addItemStacks(expanded);
                    }
                }
            }

            builder.addSlot(RecipeIngredientRole.INPUT, 3, 12)
                    .addItemStack(new ItemStack(Items.REDSTONE));
            IRecipeSlotBuilder dyeSlot = builder.addSlot(RecipeIngredientRole.INPUT, 21, 12)
                    .addItemStacks(dyes);
            IRecipeSlotBuilder outputSlot = builder.addSlot(RecipeIngredientRole.OUTPUT, 111, 12)
                    .addItemStacks(outputs);
            builder.createFocusLink(dyeSlot, outputSlot);
        }

        private void setGroupedGateBaseRecipe(IRecipeLayoutBuilder builder, List<AssemblyJeiRecipe> variants) {
            List<List<ItemStack>> inputsBySlot = new ArrayList<>();
            List<ItemStack> outputs = new ArrayList<>();

            for (AssemblyJeiRecipe view : variants) {
                AssemblyRecipeBasic variant = view.recipe();
                ItemStack output = assemblyResult(variant);
                outputs.add(output);

                List<IngredientStack> orderedInputs = new ArrayList<>(variant.getInputsFor(output));
                orderedInputs.sort(Comparator.comparing(AssemblyCategory::getGateBaseInputSortKey));
                for (int inputIndex = 0; inputIndex < orderedInputs.size(); inputIndex++) {
                    while (inputsBySlot.size() <= inputIndex) {
                        inputsBySlot.add(new ArrayList<>());
                    }

                    List<ItemStack> expanded = expandIngredient(orderedInputs.get(inputIndex));
                    if (!expanded.isEmpty()) {
                        // One visible stack per recipe variant keeps JEI's focus-link columns aligned.
                        // All accepted alternatives remain searchable through the invisible ingredient list.
                        inputsBySlot.get(inputIndex).add(expanded.get(0));
                        builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).addItemStacks(expanded);
                    }
                }
            }

            List<IRecipeSlotBuilder> linkedSlots = new ArrayList<>();
            for (int inputIndex = 0; inputIndex < inputsBySlot.size(); inputIndex++) {
                List<ItemStack> inputStacks = inputsBySlot.get(inputIndex);
                IRecipeSlotBuilder inputSlot = builder.addSlot(RecipeIngredientRole.INPUT, 3 + inputIndex * 18, 12)
                        .addItemStacks(inputStacks);
                if (inputStacks.size() == outputs.size()) {
                    linkedSlots.add(inputSlot);
                }
            }

            IRecipeSlotBuilder outputSlot = builder.addSlot(RecipeIngredientRole.OUTPUT, 111, 12)
                    .addItemStacks(outputs);
            if (!outputs.isEmpty() && !inputsBySlot.isEmpty() && linkedSlots.size() == inputsBySlot.size()) {
                linkedSlots.add(outputSlot);
                builder.createFocusLink(linkedSlots.toArray(IRecipeSlotBuilder[]::new));
            }
        }

        private static String getGateBaseInputSortKey(IngredientStack input) {
            ItemStack[] stacks = IngredientCompat.getItems(input.ingredient);
            if (stacks.length == 0) {
                return "";
            }
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stacks[0].getItem());
            String id = itemId == null ? stacks[0].getItem().getDescriptionId() : itemId.toString();
            return id + "#" + input.count;
        }

        private void setGroupedGateModifierRecipe(IRecipeLayoutBuilder builder, List<AssemblyJeiRecipe> variants) {
            List<ItemStack> gates = new ArrayList<>();
            List<ItemStack> modifiers = new ArrayList<>();
            List<ItemStack> outputs = new ArrayList<>();
            for (AssemblyJeiRecipe view : variants) {
                AssemblyRecipeBasic variant = view.recipe();
                ItemStack output = assemblyResult(variant);
                outputs.add(output);
                for (IngredientStack input : variant.getInputsFor(output)) {
                    List<ItemStack> expanded = expandIngredient(input);
                    if (expanded.isEmpty()) {
                        continue;
                    }
                    ItemStack visible = expanded.get(0);
                    if (visible.getItem() == BCSiliconItems.PLUG_GATE_ITEM.get()) {
                        gates.add(visible);
                    } else {
                        modifiers.add(visible);
                    }
                    builder.addInvisibleIngredients(RecipeIngredientRole.INPUT).addItemStacks(expanded);
                }
            }
            IRecipeSlotBuilder gateSlot = builder.addSlot(RecipeIngredientRole.INPUT, 3, 12)
                    .addItemStacks(gates);
            IRecipeSlotBuilder modifierSlot = builder.addSlot(RecipeIngredientRole.INPUT, 21, 12)
                    .addItemStacks(modifiers);
            IRecipeSlotBuilder outputSlot = builder.addSlot(RecipeIngredientRole.OUTPUT, 111, 12)
                    .addItemStacks(outputs);
            builder.createFocusLink(gateSlot, modifierSlot, outputSlot);
        }

        private void setFacadeRecipe(IRecipeLayoutBuilder builder, FacadeAssemblyJeiRecipe recipe, IFocusGroup focuses) {
            if (recipe.inputStacks().isEmpty()) {
                return;
            }

            List<ItemStack> inputStacks = recipe.inputStacks();
            List<ItemStack> solidOutputs = recipe.solidOutputs();
            List<ItemStack> hollowOutputs = recipe.hollowOutputs();

            // Facades intentionally stay hidden from JEI's global ingredient list. A JEI focus link
            // that includes those hidden outputs makes the whole synthetic facade recipe invisible.
            // Narrow the three aligned cycling lists ourselves when R/U supplies a focus instead.
            List<ItemStack> focused = new ArrayList<>();
            focuses.getFocuses(RecipeIngredientRole.INPUT)
                    .map(BuildCraftJeiPlugin::getFocusedItemStack)
                    .filter(stack -> !stack.isEmpty())
                    .forEach(focused::add);
            focuses.getFocuses(RecipeIngredientRole.OUTPUT)
                    .map(BuildCraftJeiPlugin::getFocusedItemStack)
                    .filter(stack -> !stack.isEmpty())
                    .forEach(focused::add);

            if (!focused.isEmpty()) {
                List<ItemStack> matchedInputs = new ArrayList<>();
                List<ItemStack> matchedSolidOutputs = new ArrayList<>();
                List<ItemStack> matchedHollowOutputs = new ArrayList<>();
                for (int i = 0; i < inputStacks.size(); i++) {
                    ItemStack input = inputStacks.get(i);
                    ItemStack solid = solidOutputs.get(i);
                    ItemStack hollow = hollowOutputs.get(i);
                    boolean matches = focused.stream().anyMatch(stack ->
                            ItemStack.isSameItemSameComponents(input, stack)
                                    || ItemStack.isSameItemSameComponents(solid, stack)
                                    || ItemStack.isSameItemSameComponents(hollow, stack));
                    if (matches) {
                        matchedInputs.add(input);
                        matchedSolidOutputs.add(solid);
                        matchedHollowOutputs.add(hollow);
                    }
                }
                if (!matchedInputs.isEmpty()) {
                    inputStacks = matchedInputs;
                    solidOutputs = matchedSolidOutputs;
                    hollowOutputs = matchedHollowOutputs;
                }
            }

            builder.addSlot(RecipeIngredientRole.INPUT, 3, 12)
                    .addItemStack(createFacadeBaseRequirementStack());
            builder.addSlot(RecipeIngredientRole.INPUT, 21, 12)
                    .addItemStacks(inputStacks);
            builder.addSlot(RecipeIngredientRole.OUTPUT, 111, 12)
                    .addItemStacks(solidOutputs);
            builder.addSlot(RecipeIngredientRole.OUTPUT, 129, 12)
                    .addItemStacks(hollowOutputs);
        }

        public void draw(AssemblyJeiRecipe view, IRecipeSlotsView recipeSlotsView, GuiGraphics guiGraphics, double mouseX, double mouseY) {
            background.draw(guiGraphics, 0, 0);
            AssemblyRecipeBasic recipe = view.recipe();
            GroupedAssemblyRecipe grouped = GROUPED_ASSEMBLY_RECIPES.get(view.id());
            String energyText;
            long animationEnergy;
            if (grouped == null) {
                ItemStack output = assemblyResult(recipe);
                animationEnergy = recipe.getRequiredMicroJoulesFor(output);
                energyText = formatMj(animationEnergy);
            } else {
                long min = Long.MAX_VALUE;
                long max = Long.MIN_VALUE;
                for (AssemblyJeiRecipe variantView : grouped.variants()) {
                    AssemblyRecipeBasic variant = variantView.recipe();
                    ItemStack output = assemblyResult(variant);
                    long value = variant.getRequiredMicroJoulesFor(output);
                    min = Math.min(min, value);
                    max = Math.max(max, value);
                }
                animationEnergy = max;
                energyText = min == max ? formatMj(min) : formatMj(min) + " - " + formatMj(max);
            }
            getProgressBar(animationEnergy).draw(guiGraphics, 81, 12);
            guiGraphics.drawString(Minecraft.getInstance().font, energyText, 4, 0, 0xFF707070, false);
        }

        private IDrawableAnimated getProgressBar(long microJoules) {
            int ticks = getProgressTicks(microJoules);
            return progressBars.computeIfAbsent(ticks, value -> guiHelper.createAnimatedDrawable(
                    progressDrawable, value, IDrawableAnimated.StartDirection.BOTTOM, false));
        }
    }

    private static class ProgrammingCategory implements IRecipeCategory<ProgrammingRecipeView> {
        private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
                "buildcraftsilicon", "textures/gui/programming_table.png");
        private static final ResourceLocation JEI_BACKGROUND = ResourceLocation.fromNamespaceAndPath(
                "buildcraftsilicon", "textures/gui/jei/programming_table_bc7.png");
        private final IGuiHelper guiHelper;
        private final IDrawable background;
        private final IDrawable icon;
        private final IDrawableStatic progressDrawable;
        private final IDrawable selectedDrawable;
        private final Map<Integer, IDrawableAnimated> progressBars = new HashMap<>();

        ProgrammingCategory(IGuiHelper guiHelper) {
            this.guiHelper = guiHelper;
            // Classic programming-table work area. The first ten pixels are intentionally transparent,
            // matching the original recipe-view layout and leaving room for the MJ label in the grid.
            background = guiHelper.createDrawable(JEI_BACKGROUND, 0, 0, 176, 100);
            icon = guiHelper.createDrawableItemStack(new ItemStack(BCSiliconItems.PROGRAMMING_TABLE_ITEM.get()));
            progressDrawable = guiHelper.createDrawable(TEXTURE, 176, 18, 4, 70);
            selectedDrawable = guiHelper.createDrawable(TEXTURE, 196, 1, 16, 16);
        }

        public RecipeType<ProgrammingRecipeView> getRecipeType() {
            return PROGRAMMING;
        }

        public Component getTitle() {
            return Component.translatable("block.buildcraftsilicon.programming_table");
        }

        @Override
        public int getWidth() {
            return background.getWidth();
        }

        @Override
        public int getHeight() {
            return background.getHeight();
        }

        public IDrawable getIcon() {
            return icon;
        }

        public void setRecipe(IRecipeLayoutBuilder builder, ProgrammingRecipeView recipe, IFocusGroup focuses) {
            builder.addSlot(RecipeIngredientRole.INPUT, 8, 28)
                    .addItemStack(recipe.input());
            builder.addSlot(RecipeIngredientRole.OUTPUT, 8, 82)
                    .addItemStack(recipe.output());

            List<ProgrammingRecipeView> optionRecipes = getSortedProgrammingRecipes();
            int count = Math.min(optionRecipes.size(), TileProgrammingTable_Neptune.OPTION_COUNT);
            for (int index = 0; index < count; index++) {
                int x = 43 + (index % TileProgrammingTable_Neptune.WIDTH) * 18;
                int y = 28 + (index / TileProgrammingTable_Neptune.WIDTH) * 18;
                builder.addSlot(RecipeIngredientRole.RENDER_ONLY, x, y)
                        .addItemStack(optionRecipes.get(index).output());
            }
        }

        public void draw(ProgrammingRecipeView recipe, IRecipeSlotsView recipeSlotsView, GuiGraphics guiGraphics, double mouseX, double mouseY) {
            background.draw(guiGraphics, 0, 0);
            int selected = getSortedProgrammingRecipes().indexOf(recipe);
            if (selected >= 0 && selected < TileProgrammingTable_Neptune.OPTION_COUNT) {
                int x = 43 + (selected % TileProgrammingTable_Neptune.WIDTH) * 18;
                int y = 28 + (selected / TileProgrammingTable_Neptune.WIDTH) * 18;
                selectedDrawable.draw(guiGraphics, x, y);
            }
            getProgressBar(recipe.requiredMicroJoules()).draw(guiGraphics, 164, 28);
            guiGraphics.drawString(Minecraft.getInstance().font, formatMj(recipe.requiredMicroJoules()), 10, 17, 0xFF707070, false);
        }

        private IDrawableAnimated getProgressBar(long microJoules) {
            int ticks = getProgressTicks(microJoules);
            return progressBars.computeIfAbsent(ticks, value -> guiHelper.createAnimatedDrawable(
                    progressDrawable, value, IDrawableAnimated.StartDirection.BOTTOM, false));
        }
    }

    private static class IntegrationCategory implements IRecipeCategory<IntegrationRecipeView> {
        private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
                "buildcraftsilicon", "textures/gui/jei/integration_table_bc7.png");
        private final IGuiHelper guiHelper;
        private final IDrawable background;
        private final IDrawable icon;
        private final IDrawableStatic progressDrawable;
        private final Map<Integer, IDrawableAnimated> progressBars = new HashMap<>();

        IntegrationCategory(IGuiHelper guiHelper) {
            this.guiHelper = guiHelper;
            // Use the exact BuildCraft 7 integration-table JEI crop for the classic layout.
            background = guiHelper.createDrawable(TEXTURE, 17, 22, 153, 71);
            icon = guiHelper.createDrawableItemStack(new ItemStack(BCSiliconItems.INTERGRATION_TABLE_ITEM.get()));
            progressDrawable = guiHelper.createDrawable(TEXTURE, 176, 17, 4, 69);
        }

        public RecipeType<IntegrationRecipeView> getRecipeType() {
            return INTEGRATION;
        }

        public Component getTitle() {
            return Component.translatable("block.buildcraftsilicon.integration_table");
        }

        @Override
        public int getWidth() {
            return background.getWidth();
        }

        @Override
        public int getHeight() {
            return background.getHeight();
        }

        public IDrawable getIcon() {
            return icon;
        }

        public void setRecipe(IRecipeLayoutBuilder builder, IntegrationRecipeView recipe, IFocusGroup focuses) {
            if (recipe.fixed() != null) {
                StaticIntegrationRecipe fixed = recipe.fixed();
                builder.addSlot(RecipeIngredientRole.INPUT, 27, 27)
                    .addItemStacks(integrationIngredientStacks(fixed.centerIngredient()));
                List<CountedIngredient> additional = fixed.requirements(fixed.result());
                // Eight secondary slots surround the larger centre slot. The original
                // BuildCraft 7 background uses irregular spacing, not an 18px grid.
                for (int index = 0; index < additional.size(); index++) {
                    // Positions measured from the JEI background crop (17,22,153,71).
                    // Its central 26x26 slot is intentionally larger than the other eight.
                    int cell = index < 4 ? index : index + 1;
                    int[] columns = {2, 28, 53};
                    int[] rows = {2, 27, 52};
                    int x = columns[cell % 3];
                    int y = rows[cell / 3];
                    builder.addSlot(RecipeIngredientRole.INPUT, x, y)
                        .addItemStacks(integrationIngredientStacks(additional.get(index)));
                }
                builder.addSlot(RecipeIngredientRole.OUTPUT, 121, 27)
                    .addItemStack(fixed.result());
                return;
            }
            builder.addSlot(RecipeIngredientRole.INPUT, 27, 27)
                    .addItemStack(recipe.robotInput());
            builder.addSlot(RecipeIngredientRole.INPUT, 52, 27)
                    .addItemStack(recipe.boardInput());
            builder.addSlot(RecipeIngredientRole.OUTPUT, 121, 27)
                    .addItemStack(recipe.output());
        }

        public void draw(IntegrationRecipeView recipe, IRecipeSlotsView recipeSlotsView, GuiGraphics guiGraphics, double mouseX, double mouseY) {
            background.draw(guiGraphics, 0, 0);
            getProgressBar(recipe.requiredMicroJoules()).draw(guiGraphics, 147, 1);
            guiGraphics.drawString(Minecraft.getInstance().font, formatMj(recipe.requiredMicroJoules()), 80, 52, 0xFF707070, false);
        }

        private IDrawableAnimated getProgressBar(long microJoules) {
            int ticks = getProgressTicks(microJoules);
            return progressBars.computeIfAbsent(ticks, value -> guiHelper.createAnimatedDrawable(
                    progressDrawable, value, IDrawableAnimated.StartDirection.BOTTOM, false));
        }
    }

    private static class DistillationCategory implements IRecipeCategory<DistillationRecipeDefinition> {
        private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
                "buildcraftfactory", "textures/gui/distiller.png");
        private final IDrawable background;
        private final IDrawable icon;
        private final IDrawable machineBody;
        private final IDrawableAnimated processAnimation;
        private final IDrawable slot;

        DistillationCategory(IGuiHelper guiHelper) {
            background = guiHelper.createBlankDrawable(118, 65);
            icon = guiHelper.createDrawableItemStack(new ItemStack(BCFactoryItems.DISTILLER_BLOCK_ITEM.get()));
            machineBody = guiHelper.createDrawable(TEXTURE, 61, 12, 36, 57);
            IDrawableStatic processOverlay = guiHelper.createDrawable(TEXTURE, 212, 0, 36, 57);
            processAnimation = guiHelper.createAnimatedDrawable(
                    processOverlay, 40, IDrawableAnimated.StartDirection.LEFT, false);
            slot = guiHelper.createDrawable(TEXTURE, 7, 34, 18, 18);
        }

        public RecipeType<DistillationRecipeDefinition> getRecipeType() {
            return DISTILLATION;
        }

        public Component getTitle() {
            return Component.translatable("block.buildcraftfactory.distiller");
        }

        @Override
        public int getWidth() {
            return background.getWidth();
        }

        @Override
        public int getHeight() {
            return background.getHeight();
        }

        public IDrawable getIcon() {
            return icon;
        }

        public void setRecipe(IRecipeLayoutBuilder builder, DistillationRecipeDefinition recipe, IFocusGroup focuses) {
            addFluidSlot(builder, RecipeIngredientRole.INPUT, 1, 26, MachineRecipeApiBridge.representativeInput(recipe.input()), null);
            addFluidSlot(builder, RecipeIngredientRole.OUTPUT, 57, 1, MachineRecipeApiBridge.outputStack(recipe.gasOutput()), null);
            addFluidSlot(builder, RecipeIngredientRole.OUTPUT, 57, 46, MachineRecipeApiBridge.outputStack(recipe.liquidOutput()), null);
        }

        public void draw(DistillationRecipeDefinition recipe, IRecipeSlotsView recipeSlotsView, GuiGraphics guiGraphics, double mouseX, double mouseY) {
            background.draw(guiGraphics, 0, 0);
            machineBody.draw(guiGraphics, 20, 4);
            processAnimation.draw(guiGraphics, 20, 4);
            slot.draw(guiGraphics, 0, 25);
            slot.draw(guiGraphics, 56, 0);
            slot.draw(guiGraphics, 56, 45);
            guiGraphics.drawString(Minecraft.getInstance().font, formatMj(recipe.powerRequiredMicroMj()), 78, 28, 0xFF55FFFF, false);
        }
    }

    private static class HeatExchangeCategory implements IRecipeCategory<HeatExchangeRecipeView> {
        private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
                "buildcraftfactory", "textures/gui/heat_exchanger.png");
        private final IDrawable background;
        private final IDrawable icon;
        private final IDrawable exchanger;
        private final IDrawable slot;

        HeatExchangeCategory(IGuiHelper guiHelper) {
            background = guiHelper.createBlankDrawable(90, 32);
            icon = guiHelper.createDrawableItemStack(new ItemStack(BCFactoryItems.HEAT_EXCHANGE_BLOCK_ITEM.get()));
            exchanger = guiHelper.createDrawable(TEXTURE, 61, 38, 54, 17);
            slot = guiHelper.createDrawable(TEXTURE, 7, 22, 18, 18);
        }

        public RecipeType<HeatExchangeRecipeView> getRecipeType() {
            return HEAT_EXCHANGE;
        }

        public Component getTitle() {
            return Component.translatable("block.buildcraftfactory.heat_exchange");
        }

        @Override
        public int getWidth() {
            return background.getWidth();
        }

        @Override
        public int getHeight() {
            return background.getHeight();
        }

        public IDrawable getIcon() {
            return icon;
        }

        public void setRecipe(IRecipeLayoutBuilder builder, HeatExchangeRecipeView view, IFocusGroup focuses) {
            addFluidSlot(builder, RecipeIngredientRole.INPUT, 1, 1, MachineRecipeApiBridge.representativeInput(view.recipe().input()), null);
            FluidStack out = MachineRecipeApiBridge.outputStack(view.recipe().output());
            if (out != null && !out.isEmpty()) {
                addFluidSlot(builder, RecipeIngredientRole.OUTPUT, 73, 1, out.copy(), null);
            }
        }

        public void draw(HeatExchangeRecipeView recipe, IRecipeSlotsView recipeSlotsView, GuiGraphics guiGraphics, double mouseX, double mouseY) {
            background.draw(guiGraphics, 0, 0);
            slot.draw(guiGraphics, 0, 0);
            exchanger.draw(guiGraphics, 18, 0);
            slot.draw(guiGraphics, 72, 0);
            String mode = LocaleUtil.localize(recipe.heating()
                    ? "buildcraft.jei.heat_exchange.mode.heat"
                    : "buildcraft.jei.heat_exchange.mode.cool");
            guiGraphics.drawString(Minecraft.getInstance().font,
                    sanitizeJeiText(LocaleUtil.localize("buildcraft.jei.heat_exchange.range",
                            mode, recipe.recipe().heatFrom(), recipe.recipe().heatTo())),
                    1, 21, 0xFF707070, false);
        }
    }

    private static class CombustionFuelCategory implements IRecipeCategory<CombustionFuelRecipeView> {
        private static final ResourceLocation FURNACE_TEXTURE = ResourceLocation.fromNamespaceAndPath("minecraft", "textures/gui/container/furnace.png");
        private final IDrawable background;
        private final IDrawable icon;
        private final IDrawable furnace;

        CombustionFuelCategory(IGuiHelper guiHelper) {
            background = guiHelper.createBlankDrawable(116, 76);
            icon = guiHelper.createDrawableItemStack(new ItemStack(BCEnergyBlocks.ENGINE_IRON_ITEM.get()));
            furnace = guiHelper.createDrawable(FURNACE_TEXTURE, 55, 38, 18, 32);
        }

        public RecipeType<CombustionFuelRecipeView> getRecipeType() {
            return COMBUSTION_FUEL;
        }

        public Component getTitle() {
            return Component.translatable("jei.buildcraftenergy.combustion_fuels");
        }

        @Override
        public int getWidth() {
            return background.getWidth();
        }

        @Override
        public int getHeight() {
            return background.getHeight();
        }

        public IDrawable getIcon() {
            return icon;
        }

        public void setRecipe(IRecipeLayoutBuilder builder, CombustionFuelRecipeView recipe, IFocusGroup focuses) {
            IRecipeSlotBuilder inputSlot = addFluidSlot(builder, RecipeIngredientRole.INPUT, 1, 15, recipe.input(), null);
            inputSlot.addIngredients(FabricTypes.FLUID_STACK, jeiFluids(recipe.inputs()));
            for (FluidStack variant : recipe.inputs()) {
                addFilledBucketFocus(builder, RecipeIngredientRole.INPUT, variant);
            }
            FluidStack residue = recipe.residue();
            if (!residue.isEmpty()) {
                addFluidSlot(builder, RecipeIngredientRole.OUTPUT, 95, 15, residue, null);
            }
        }

        public void draw(CombustionFuelRecipeView recipe, IRecipeSlotsView recipeSlotsView, GuiGraphics guiGraphics, double mouseX, double mouseY) {
            background.draw(guiGraphics, 0, 0);
            furnace.draw(guiGraphics, 0, 0);
            FuelProfile fuel = recipe.fuel();
            long total = fuel.powerPerTickMicroMj() * (long) fuel.burnTicksPerBucket();
            int seconds = fuel.burnTicksPerBucket() / 20;
            drawSanitizedComponent(guiGraphics, Component.translatable("jei.buildcraftenergy.burn_time", seconds), 24, 8, 0xFF404040);
            drawSanitizedComponent(guiGraphics, Component.translatable("jei.buildcraftenergy.power_output", LocaleUtil.localizeMjFlow(fuel.powerPerTickMicroMj())), 24, 20, 0xFF404040);
            drawSanitizedComponent(guiGraphics, Component.translatable("jei.buildcraftenergy.total_energy", formatMj(total)), 24, 32, 0xFF707070);
        }
    }

    private static int getProgressTicks(long microJoules) {
        long ticks = Math.max(10L, microJoules / MjAmount.MICRO_MJ_PER_MJ / 50L);
        return (int) Math.min(Integer.MAX_VALUE, ticks);
    }

    private static void drawSanitizedComponent(GuiGraphics guiGraphics, Component component, int x, int y, int colour) {
        guiGraphics.drawString(Minecraft.getInstance().font, sanitizeJeiComponent(component), x, y, colour, false);
    }

}
