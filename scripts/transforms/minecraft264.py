"""Forward-only Minecraft 26.4 API migration, shared by both loaders.

The 26.3 family remains canonical. Keep the 26.4 adaptations separate from
26.3 and from the legacy NeoForge-to-Fabric compatibility transforms.
Reference: https://github.com/neoforged/.github/tree/main/primers/26.4
"""
from __future__ import annotations

import re
from source_preprocessor import version_tuple
from .minecraft264_fluids import migrate_fluid_calls
from .minecraft264_compile import migrate_compile_calls, migrate_sounds_and_textures
from .minecraft264_neoforge import migrate_neoforge_264
from .minecraft264_gametest import migrate_gametest_calls

_GUI_METHOD = r"extractRenderState|extractContents|extractLabels|extractBackground|extractWidgetRenderState"
_GUI_DECL = re.compile(
    rf"(\bvoid\s+({_GUI_METHOD})\s*\((?:net\.minecraft\.client\.gui\.)?GuiGraphicsExtractor\s+(\w+))"
    r"\s*,\s*int\s+(\w+)\s*,\s*int\s+(\w+)(?:\s*,\s*float\s+(\w+))?\s*\)\s*\{"
)


def _gui(text: str, relative: str) -> str:
    # Every old GUI pipeline use in this family is the vanilla textured pipeline.
    text = text.replace("net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED",
                        "net.minecraft.client.gui.GuiPipeline.TEXTURED")
    text = text.replace("RenderPipelines.GUI_TEXTURED", "GuiPipeline.TEXTURED")
    text = text.replace("import net.minecraft.client.renderer.RenderPipelines;", "import net.minecraft.client.gui.GuiPipeline;")
    text = text.replace("com.mojang.renderpearl.api.pipeline.RenderPipeline", "net.minecraft.client.gui.GuiPipeline")
    if relative.endswith("GuiSpriteRender2612.java"):
        text = text.replace("import net.minecraft.client.gui.GuiPipeline;\n", "", 1) if text.count("import net.minecraft.client.gui.GuiPipeline;") > 1 else text
        text = text.replace("public RenderPipeline pipeline()", "public GuiPipeline pipeline()")
        text = text.replace("AbstractTexture", "TextureHandle")
    if "GuiGraphicsExtractor" in text:
        def declaration(m: re.Match[str]) -> str:
            prefix, _, g, mx, my, tick = m.groups()
            variables = f"\n        int {mx} = {g}.mouseX();\n        int {my} = {g}.mouseY();"
            if tick:
                variables += f"\n        float {tick} = {g}.partialTicks();"
            return prefix + ") {" + variables
        text = _GUI_DECL.sub(declaration, text)
        # Only known GUI receivers, never entity/block-entity state extraction.
        text = re.sub(rf"\b(super|searchBox|filterButton)\.({_GUI_METHOD})\(\s*(graphics|guiGraphics|g)\s*,\s*\w+\s*,\s*\w+(?:\s*,\s*(?:\w+|0))?\s*\)",
                      r"\1.\2(\3)", text)
        if relative.endswith(("GuiAutoCraftItems.java", "GuiAdvancedCraftingTable.java")):
            text = re.sub(r"protected void slotClicked\(Slot slot, int slotId, int mouseButton, ContainerInput type\)\s*\{",
                          "protected void slotClicked(net.minecraft.client.gui.components.inventory.SlotWidget widget, int slotId, int mouseButton, ContainerInput type) {\n        Slot slot = widget == null ? null : widget.slot();", text)
            text = text.replace("super.slotClicked(slot, slotId, mouseButton, type)", "super.slotClicked(widget, slotId, mouseButton, type)")
            text = re.sub(r"(protected boolean hasClickedOutside\(double mouseX, double mouseY), int (\w+), int (\w+)\)\s*\{",
                          r"\1) {\n        int \2 = leftPos, \3 = topPos;", text)
        # Vanilla moved tooltips to SlotWidget. Keep the BCCE-specific hook and
        # run it once, after vanilla extraction, through the common GUI boundary.
        if relative.endswith("BCContainerScreen.java"):
            insertion = """
    @Override
    public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
        super.extractRenderState(graphics);
        extractTooltip(graphics, graphics.mouseX(), graphics.mouseY());
    }

    /** BuildCraft's additional tooltips; vanilla slot tooltips belong to SlotWidget. */
    protected void extractTooltip(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY) {}
"""
            text = text.replace("    /** Expose native container bounds", insertion + "\n    /** Expose native container bounds")
    # Player slots retain their inventory section; machines use the container section.
    # These are simple four-argument calls, with no nested expressions, in BCCE.
    def slot(m: re.Match[str]) -> str:
        args = m.group(1)
        section = "INVENTORY" if args.split(",")[0].strip() in ("playerInventory", "inventory") else "CONTAINER"
        return f"new Slot({args}, Slot.Section.{section})"
    text = re.sub(r"new Slot\(([^(),\n]+,[^(),\n]+,[^(),\n]+,[^(),\n]+)\)", slot, text)
    if relative.endswith("/SlotItemHandler.java"):
        text = text.replace("super(new SimpleContainer(1),0,x,y)", "super(new SimpleContainer(1),0,x,y,Slot.Section.CONTAINER)")
    return text


def _fluid_calls(text: str, relative: str) -> str:
    # Water and lava are single instances now. Do not remove mod fluid IDs here;
    # old mod IDs require an explicit registry/save migration, not string replacement.
    text = text.replace("Fluids.WATER.getSource(false)", "Fluids.WATER.getSource()")
    text = text.replace("Fluids.LAVA.getSource(false)", "Fluids.LAVA.getSource()")
    text = re.sub(r"\s*\|\|\s*fluid\s*==\s*Fluids\.FLOWING_WATER", "", text)
    text = re.sub(r"\s*\|\|\s*fluid\s*==\s*Fluids\.FLOWING_LAVA", "", text)
    if relative.endswith("/RisingGasRenderer.java"):
        text = text.replace("fluid.isSame(level.getFluidState(pos).getType())", "fluid == level.getFluidState(pos).getType()")
        text = text.replace("fluid.isSame(state.getType())", "fluid == state.getType()")
    if relative.endswith("/FluidCompatRegistry.java"):
        text = text.replace("first.isSame(second)", "first == second")
    if relative.endswith("/FabricFluidProperties.java"):
        text = text.replace("fluid instanceof FlowingFluid flowing ? flowing.getSource() : fluid", "fluid")
        text = text.replace("fluid.isSame(Fluids.LAVA)", "fluid == Fluids.LAVA")
    if relative.endswith("/FabricFactoryFluidPlacement.java"):
        text = text.replace("!before.getFluidState().getType().isSame(fluid)", "before.getFluidState().getType() != fluid")
    if relative.endswith("/TilePump.java"):
        text = text.replace("!fluid.isSame(candidate.fluid)", "fluid != candidate.fluid")
        text = text.replace("!fluidState.getType().isSame(scanFluid)", "fluidState.getType() != scanFluid")
        text = text.replace("!current.isSame(scanFluid)", "current != scanFluid")
    # getBucket is a resource key in 26.4. Resolve only at Item-valued call sites.
    if relative.endswith("/BuildCraftReiPlugin.java"):
        text = text.replace("fluid.getFluid().getBucket() == item.getItem()", "fluid.getFluid().getBucket().equals(item.getItem().builtInRegistryHolder().key())")
    for suffix, expression in (("/BuildCraftJeiPlugin.java", "bucketFluid.getFluid().getBucket()"),
                               ("/FluidUtil.java", "fluid.getFluid().getBucket()"),
                               ("/BlueprintPipRenderer.java", "state.getFluidState().getType().getBucket()"),
                               ("/BlueprintBuilder.java", "t.getFluid().getBucket()")):
        if relative.endswith(suffix):
            text = text.replace(expression, f"net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue({expression})")
    return text


def _sounds(text: str, relative: str) -> str:
    # Most blocks only select a built-in sound set. Gel and SoundUtil have a
    # separate semantic conversion, because they depend on pitch and volume.
    if not relative.endswith(("/BlockWaterGel.java", "/SoundUtil.java")):
        text = text.replace("import net.minecraft.world.level.block.SoundType;", "import net.minecraft.world.level.block.sounds.BlockSoundSets;")
        text = re.sub(r"\.sound\(SoundType\.(\w+)\)", r".sound(BlockSoundSets.\1)", text)
    return text


def _client_registries(text: str, relative: str, platform: str) -> str:
    if platform != "fabric" or not relative.endswith("/PlatformClientRegistration.java"):
        return text
    text = text.replace("BlockEntityRenderers.register(type, factory)",
        "net.minecraft.core.Registry.register(net.minecraft.client.core.registries.BuiltInClientRegistries.BLOCK_ENTITY_RENDERER, net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type), factory)")
    text = text.replace("EntityRenderers.register(type, factory)",
        "net.minecraft.core.Registry.register(net.minecraft.client.core.registries.BuiltInClientRegistries.ENTITY_RENDERER, net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(type), factory)")
    text = text.replace("MenuScreens.register(type, factory::create)",
        "net.minecraft.core.Registry.register(net.minecraft.client.core.registries.BuiltInClientRegistries.MENU_SCREEN, net.minecraft.core.registries.BuiltInRegistries.MENU.getKey(type), (MenuScreens.ScreenConstructor<M, S>) factory::create)")
    text = text.replace("RangeSelectItemModelProperties.ID_MAPPER::put", "(id, codec) -> net.minecraft.core.Registry.register(net.minecraft.client.core.registries.BuiltInClientRegistries.RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE, id, codec)")
    text = text.replace("ItemTintSources.ID_MAPPER::put", "(id, codec) -> net.minecraft.core.Registry.register(net.minecraft.client.core.registries.BuiltInClientRegistries.ITEM_TINT_SOURCE_TYPE, id, codec)")
    return text


def _rendering_runtime(text: str, relative: str, platform: str) -> str:
    # Vanilla 26.4 stores U in the low 32 bits and V in the high 32 bits.
    # Decode through the native API so atlas coordinates stay consistent with
    # UVPair.pack when importing a vanilla quad into a BuildCraft model.
    if relative.endswith(("/PlugBakerFacade.java", "/ModelHolderStatic.java")):
        text = text.replace("Float.intBitsToFloat((int) (packedUv >>> 32))",
                            "net.minecraft.client.model.geom.builders.UVPair.unpackU(packedUv)")
        text = text.replace("Float.intBitsToFloat((int) packedUv)",
                            "net.minecraft.client.model.geom.builders.UVPair.unpackV(packedUv)")
    # setupFog gained a boss-fog flag. Capture it without altering vanilla's
    # boss-fog decision or weakening the required injection.
    if platform == "fabric" and relative.endswith("/fabric/mixin/FluidFogMixin.java"):
        text = text.replace("ClientLevel level, CallbackInfoReturnable<FogData> result)",
                            "ClientLevel level, boolean shouldCreateBossFog, CallbackInfoReturnable<FogData> result)")
    return text


def upgrade_minecraft_264_apis(text: str, *, minecraft: str, relative: str, platform: str) -> str:
    if version_tuple(minecraft) < version_tuple("26.4") or not relative.endswith(".java"):
        return text
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    text = _gui(text, relative)
    text = _fluid_calls(text, relative)
    text = migrate_fluid_calls(text, relative=relative, platform=platform)
    text = _sounds(text, relative)
    text = _client_registries(text, relative, platform)
    text = migrate_compile_calls(text, relative=relative, platform=platform)
    text = migrate_sounds_and_textures(text, relative=relative, platform=platform)
    text = _rendering_runtime(text, relative, platform)
    if platform == "neoforge":
        text = migrate_neoforge_264(text, relative=relative)
    return migrate_gametest_calls(text, relative=relative, platform=platform)
