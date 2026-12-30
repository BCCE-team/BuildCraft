#!/usr/bin/env python3
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[3]
SCRIPT_DIR = ROOT / "scripts"
if str(SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPT_DIR))
from source_lookup import read_materialized_java, resolve_source_path
from source_config import target_ids
errors = []


def text(rel):
    path = resolve_source_path(rel)
    if not path.is_file():
        errors.append(f"missing {rel}")
        return ""
    return path.read_text(encoding="utf-8", errors="ignore")


def require(rel, *tokens):
    source = text(rel)
    for token in tokens:
        if token not in source:
            errors.append(f"{rel}: missing performance regression guard {token!r}")


def forbid(rel, *tokens):
    source = text(rel)
    for token in tokens:
        if token in source:
            errors.append(f"{rel}: forbidden performance regression token {token!r}")


def forbid_code(rel, *tokens):
    """Reject identifiers used in Java code, not identifiers mentioned in comments."""
    source = re.sub(r"/\*.*?\*/|//[^\r\n]*", "", text(rel), flags=re.DOTALL)
    for token in tokens:
        if token in source:
            errors.append(f"{rel}: forbidden performance regression token {token!r}")


def require_pattern(rel, *patterns):
    """Check call structure while allowing harmless Java whitespace changes."""
    source = text(rel)
    for pattern in patterns:
        if not re.search(pattern, source, re.MULTILINE):
            errors.append(f"{rel}: missing performance regression pattern {pattern!r}")


# Legacy Forge: BufferBuilder owns native memory; endBatch releases ranges,
# not its backing allocation. Only one reusable buffer may be constructed.
LEGACY_PIPE_ALPHA = "src/main/java/buildcraft/transport/client/render/LegacyPipeAlphaRenderer.java"
for target in ("1.19.2-forge", "1.20.1-forge"):
    source = read_materialized_java(target, LEGACY_PIPE_ALPHA)
    if source.count("new BufferBuilder(") != 1:
        errors.append(f"{target}: legacy pipe alpha must own exactly one backing buffer")
    if not re.search(r"private static final MultiBufferSource\.BufferSource WORLD_BATCH\s*=\s*"
                     r"MultiBufferSource\.immediate\(new BufferBuilder\(8192\)\);", source):
        errors.append(f"{target}: legacy pipe alpha backing buffer is not shared between frames")
    flush = source.split("public static void flush(", 1)[1].split("private static void renderLitQuads(", 1)[0]
    if ("new BufferBuilder(" in flush or "MultiBufferSource.immediate(" in flush
            or "MultiBufferSource.BufferSource batch = WORLD_BATCH;" not in flush
            or not re.search(r"finally\s*\{[^{}]*pose\.popPose\(\);[^{}]*batch\.endBatch\(\);", flush)):
        errors.append(f"{target}: legacy alpha flush must reuse and finish its backing batch")


# Legacy GUI scale.
require(
    "version-src/1.19.2-forge/src/main/java/buildcraft/lib/gui/elem/GuiElementText.java",
    "double rawScale = scale.getAsDouble();",
    "pose.scale(s, s, 1.0F);",
)

# Idle Builder and engine lookup caches.
for rel in (
    "version-src/1.19.2-forge/src/main/java/buildcraft/builders/tile/TileBuilder.java",
    "version-src/1.20.1-forge/src/main/java/buildcraft/builders/tile/TileBuilder.java",
    "source-platforms/neoforge/src/main/java/buildcraft/builders/tile/TileBuilder.java",
):
    require(rel, "if (builder == null)", "return;")
for platform in ("forge", "neoforge"):
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/engine/TileEngineBase_BC8.java",
        "cachedBiome",
        "getNeighbourTile(side)",
    )

# Compile-level compatibility guards for rendering and cache contracts. Syntax-only materialization does not catch
# these API differences, so keep the known cross-version contracts explicit here.
for platform in ("forge", "neoforge"):
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/engine/TileEngineBase_BC8.java",
        "import net.minecraft.world.level.Level;",
        "private Level cachedBiomeLevel;",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/client/model/MutableVertex.java",
        "1.0D / Math.sqrt(lenSq)",
    )
    forbid(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/client/model/MutableVertex.java",
        "Mth.invSqrt(lenSq)",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/client/render/laser/LaserBoxRenderer.java",
        "Arrays.asList(box.laserData)",
    )
forbid(
    "version-src/1.19.2-forge/src/main/java/buildcraft/lib/client/render/fluid/FluidRenderer.java",
    "spriteW = sprite.getWidth()",
    "spriteH = sprite.getHeight()",
)
require(
    "source-platforms/neoforge/src/main/java/buildcraft/factory/tile/TileHeatExchange.java",
    "sourceFluid.copyWithAmount(accepted)",
)
forbid(
    "source-platforms/neoforge/src/main/java/buildcraft/factory/tile/TileHeatExchange.java",
    "new FluidStack(sourceFluid, accepted)",
)

# Forge old: queue individual cargo events in causal order across chunk borders.
# Re-grouping announcements by chunk via WeakHashMap can reverse two successive
# movements of a fast item and cause mid-line gold-pipe jitter.
require(
    'source-platforms/forge/src/main/java/buildcraft/transport/net/OrderedForgeItemPacketQueue.java',
    'last.chunk != chunk',
    'message.items.containsKey(pos)',
    'MessageManager.sendToAllWatching(batch.message, batch.chunk);',
    'event.phase == TickEvent.Phase.END',
)
# Modern packets enqueue complete cargo records; check both inline-stack and
# legacy cache-ID entry points instead of requiring the retired 8-arg queue API.
require_pattern(
    'source-platforms/forge/src/main/java/buildcraft/transport/net/MessageMultiPipeItem.java',
    r'OrderedForgeItemPacketQueue\.append\(world,\s*pos,\s*new TravellingItemData\(-1,\s*stack,\s*stackCount,',
    r'OrderedForgeItemPacketQueue\.append\(world,\s*pos,\s*new TravellingItemData\(stackId,\s*stackCount,',
)

# Fluid-pipe throughput, round-robin and rendering contracts.
for platform in ("forge", "neoforge"):
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/transport/internal/pipe/PipeApi.java",
        "public final int bufferCapacity",
        "this.transferPerTick * transferDelay",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/transport/pipe/flow/PipeFlowFluids.java",
        "fluidTransferInfo.bufferCapacity",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/transport/pipe/behaviour/PipeBehaviourWoodDiamond.java",
        "case ROUND_ROBIN:",
        "int filterIndex = (currentFilter + offset) % slots;",
        "if (simulate.execute())",
        "advanceFluidFilter();",
    )

for rel in (
    "version-src/1.19.2-forge/src/main/java/buildcraft/lib/client/render/fluid/FluidRenderer.java",
    "version-src/1.20.1-forge/src/main/java/buildcraft/lib/client/render/fluid/FluidRenderer.java",
    "source-platforms/neoforge/src/main/java/buildcraft/lib/client/render/fluid/FluidRenderer.java",
):
    require(
        rel,
        "int packedLight",
        "vertex.lighti(packedLight)",
        "setTexMap(TexMap.XZ, false, false)",
        "setTexMap(TexMap.XY, false, true)",
    )

# A broken third-party fluid client extension must degrade to the missing texture instead of aborting resource reload.
# Keep the same guard on the 1.21.11 family owner because it is materialized independently of 1.21.1.
for rel in (
    "version-src/1.19.2-forge/src/main/java/buildcraft/lib/client/render/fluid/FluidRenderer.java",
    "version-src/1.20.1-forge/src/main/java/buildcraft/lib/client/render/fluid/FluidRenderer.java",
    "source-platforms/neoforge/src/main/java/buildcraft/lib/client/render/fluid/FluidRenderer.java",
    "source-family-platforms/1.21.X/neoforge/src/main/java/buildcraft/lib/client/render/fluid/FluidRenderer.java",
):
    require(
        rel,
        "getStillTextureSafe(",
        "getFlowingTextureSafe(",
        "catch (RuntimeException exception)",
        "MissingTextureAtlasSprite.getLocation()",
        "[lib.fluid.render] Failed to resolve {} texture for fluid {}; using fallback",
    )

# Machine and inventory correctness/perf helpers.
for platform in ("forge", "neoforge"):
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/factory/tile/TileHeatExchange.java",
        "middleCount",
        "getRenderBoundingBox",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/tile/item/ItemHandlerManager.java",
        "CAP_ITEM_TRANSACTOR",
        "new ItemHandlerWrapper(combined)",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/misc/StackUtil.java",
        'remove("display")',
    )
    if platform == "forge":
        # The old family keeps BCU's inline ItemStacks and stable cargo IDs,
        # and adds 26.3-style bounded continuation for late successor packets.
        require(
            "source-platforms/forge/src/main/java/buildcraft/transport/pipe/flow/PipeFlowItems.java",
            "getConnectedDist(side)",
            "CLIENT_INTERPOLATION_DELAY_TICKS = ClientItemSegmentTimeline.PLAYOUT_BUFFER_TICKS",
            "buffer.writeItem(item.stack)",
            "ItemStack stack = buffer.readItem()",
            "MessageMultiPipeItem.appendTracked(",
            "scheduleClientItem(item)",
            "lastItemsAdvanceTick",
            "clientRetained",
            "if (world.isClientSide()) {",
            "return new ArrayList<>(clientRetained);",
            "clientRetained.add(item);",
            "CLIENT_SEGMENTS",
            "ClientItemSegmentTimeline.TAIL_TICKS",
            "timeline.startFor(item.visualTransitId, now, serverStartTick, serverSentTick)",
            "scheduleClientItem(item, data.serverStartTick, data.serverSentTick)",
            "buffer.writeVarLong(serverSentTick)",
            "long serverSentTick = buffer.readVarLong()",
            "scheduleTravellingItem(item)",
            "getQueueDelay(item.tickFinished, now)",
            "if (lastItemsAdvanceTick == now && remaining > 0L)",
        )
        forbid(
            "source-platforms/forge/src/main/java/buildcraft/transport/pipe/flow/PipeFlowItems.java",
            "claimClientPredecessor", "clientBoundaryPrediction", "clientCenterPrediction",
            "CLIENT_PREDICTION_TICKS", "storeItemStack(item.stack)",
            "clientAtDestination", "tickFinished = currentTime + 1",
            "items.add(1, item)", "getGameTime() + 1", "item.timeToDest + 1",
        )
        require(
            "source-platforms/forge/src/main/java/buildcraft/transport/net/MessageMultiPipeItem.java",
            "serverStartTick", "serverSentTick", "buf.writeItem(stack)", "stack = buf.readItem()",
            "buf.writeVarLong(serverSentTick)", "buf.readVarLong()",
            "items = new LinkedHashMap<>()",
        )
        require(
            "source-families/old/src/main/java/buildcraft/transport/client/render/PipeFlowRendererItems.java",
            "item.getStack()", "flow.getVisualTick()",
            "flow.shouldRenderClientItem(item, partialTicks)",
        )
        require(
            "source-platforms/forge/src/main/java/buildcraft/transport/client/ClientItemSegmentTimeline.java",
            "PLAYOUT_BUFFER_TICKS = 3", "TAIL_TICKS = 6",
            "MAX_LATE_BACKFILL_TICKS = 1",
            "now - MAX_LATE_BACKFILL_TICKS",
            "track.serverToClientOffset += start - desiredStart",
            "return previous.finish;",
            "startFor(long visualId, long now, long serverStart, long serverSent)",
            "track.serverToClientOffset", "minimumArrivalOffset",
            "record(long visualId, T item", "visible(long visualId, T item",
            "MAX_TRACKED_CARGO = 8192", "MAX_SEGMENTS_PER_CARGO = 24",
            "TRACK_CLOCK_RETENTION_TICKS = 40",
            "ArrayDeque<Segment<T>>", "active = segment", "prune(long now)",
        )
        forbid(
            "source-families/old/src/main/java/buildcraft/transport/client/render/PipeFlowRendererItems.java",
            "item.shouldRender(now, partialTicks)",
        )
        require("build-config/targets.properties",
            "target.1.19.2-forge.network.protocol=BC8.0.x-1.19.2-net8",
            "target.1.20.1-forge.network.protocol=BC8.0.x-1.20.1-net8")
    else:
        require(
            f"source-platforms/{platform}/src/main/java/buildcraft/transport/pipe/flow/PipeFlowItems.java",
            "getConnectedDist(side)",
            "clientBoundaryPrediction",
            "clientCenterPrediction",
            "CLIENT_INTERPOLATION_DELAY_TICKS = 1",
            "CLIENT_PREDICTION_TICKS = 4",
            "clientSuccessorLinked",
            "predecessor == null ? now + CLIENT_INTERPOLATION_DELAY_TICKS : predecessor.tickFinished",
            "scheduleClientItem(item, stackId)",
            "claimClientPredecessor(item)",
            "previousFlow.claimClientPredecessorInThisFlow",
            "TravellingItem localBounce = claimClientPredecessorInThisFlow",
            "items.add(CLIENT_PREDICTION_TICKS - 1, item)",
            "inherits its finish tick",
            "lastItemsAdvanceTick",
            "scheduleTravellingItem(item)",
            "getQueueDelay(item.tickFinished, now)",
            "if (lastItemsAdvanceTick == now && remaining > 0L)",
            "remaining--",
        )
        forbid(
            f"source-platforms/{platform}/src/main/java/buildcraft/transport/pipe/flow/PipeFlowItems.java",
            "clientAtDestination",
            "tickFinished = currentTime + 1",
            "items.add(1, item)",
            "getGameTime() + 1",
            "item.timeToDest + 1",
        )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/transport/pipe/flow/PipeFlowPower.java",
        "getCapabilityFromPipe(from",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/factory/tile/TilePump.java",
        "getFluidStackForRender",
        "getFluidCapacityForRender",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/client/model/MutableVertex.java",
        "Math.sqrt",
        "normal_x / x",
        "normal_y / y",
        "normal_z / z",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/misc/StringUtilBC.java",
        "FORMAT_SOURCES",
        "source = FORMAT_SOURCES.getOrDefault(string, string)",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/transport/internal/pluggable/PipePluggable.java",
        "writeSyncState",
        "readSyncState",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/transport/pipe/PluggableHolder.java",
        "ID_SYNC_STATE",
        "writeSyncState",
        "readSyncState",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/transport/wire/WireManager.java",
        "hasExternalSignalPort",
        "SignalPortProvider",
    )


require(
    "source-platforms/forge/src/gametest/java/buildcraft/transport/pipe/flow/PipeFluidPowerGameTests.java",
    "passiveProviderExtractionUsesDryRunAndNeverOverfillsSection",
    ".exposeCapability(Direction.WEST, MjCapabilities.CAP_PASSIVE_PROVIDER, provider)",
)

require(
    "source-platforms/forge/src/main/java/buildcraft/lib/misc/JsonUtil.java",
    "JsonUtils.readNBT",
    "stack.setTag(data)",
)
require(
    "source-platforms/neoforge/src/main/java/buildcraft/lib/misc/JsonUtil.java",
    'obj.has("components")',
    '"minecraft:custom_data"',
    "FluidStackUtil.parseOptional",
)

# Rendering/model caches.
# Marker connections remain cached across client chunk unloads so reloads are lossless, but cached-only positions
# must not be rendered beyond the current client render distance.
require(
    "version-src/1.19.2-forge/src/main/java/buildcraft/lib/client/render/MarkerRenderer.java",
    "isClientChunkLoaded(player.level, pos)",
    "getChunkSource().getChunkNow",
    "without reintroducing destructive cache pruning",
)
require(
    "source-shared/src/main/java/buildcraft/lib/client/render/MarkerRenderer.java",
    "isClientChunkLoaded(player.level(), pos)",
    "getChunkSource().getChunkNow",
    "without reintroducing destructive cache pruning",
)
for platform in ("forge", "neoforge"):
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/core/client/RenderTickListener.java",
        "renderMarkerCache(poseStack, matrix, world, player",
        "isClientChunkLoaded(world, a)",
        "getChunkSource().getChunkNow",
        "visible beyond render distance",
    )

for platform in ("forge", "neoforge"):
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/marker/MarkerSubCache.java",
        "if (!isServer)",
        "authoritative mirror of server marker messages",
        "Client removal is driven by MessageMarker",
    )
    require(
        f"source-platforms/{platform}/src/main/java/buildcraft/lib/client/render/laser/LaserRenderer_BC8.java",
        "COMPILED_DYNAMIC_BOXES",
        "makeDynamicLaserBox",
        "renderLaserBoxDynamic",
        "getShaderFogStart",
        "getShaderFogEnd",
        "setShaderFogStart(Float.MAX_VALUE / 2.0F)",
        "setShaderFogEnd(Float.MAX_VALUE)",
        "setShaderFogStart(fogStart)",
        "setShaderFogEnd(fogEnd)",
    )
# Particle material lookup moved out of the model into a shared atlas resolver.
# Guard the live selection and fallbacks, not the retired ModelPipe method.
particle_root = "src/main/java/buildcraft/transport/client/model/"
particle_helper = "source-shared/" + particle_root + "PipeParticleSprites.java"
require_pattern(
    particle_helper,
    r"fromFace\(definition,\s*pipe\.behaviour\.getTextureData\(null\)\);\s*if\s*\(usable\(sprite\)\)\s*return sprite;\s*sprite\s*=\s*fromFace\(definition,\s*definition\.itemModelCenter\)",
    r"int index\s*=\s*face\.getTexture\(i\);\s*if\s*\(index >= 0 && index < definition\.textures\.length",
    r"TextureAtlasSprite sprite\s*=\s*atlasSprite\(dust\);\s*if\s*\(usable\(sprite\)\)\s*return sprite;\s*}\s*return atlasSprite\(id\);",
)
require(particle_helper, "getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(id)",
        "RenderCompat.blockSprites().apply(id)", "return fallback();")
forbid_code(particle_helper, "PipeModelCache", "getQuads(", ".bake(", "static final TextureAtlasSprite ")

# Check the actual model selected for each target, including native renderer
# families and their downports. All should use the same material resolver.
for target in target_ids():
    if target.startswith("26.") or target == "1.21.11-fabric":
        model = "ModelPipeNative2612.java"
    elif target == "1.21.11-neoforge":
        model = "ModelPipeNative121111.java"
    else:
        model = "ModelPipe.java"
    try:
        source = read_materialized_java(target, particle_root + model)
    except (OSError, ValueError) as exc:
        errors.append(f"{target}: could not resolve active pipe model: {exc}")
        continue
    for token in ("PipeParticleSprites.body(", "PipeParticleSprites.fallback()"):
        if token not in source:
            errors.append(f"{target}/{model}: missing particle resolver delegation {token!r}")

for family in ("old", "1.21.X"):
    require(
        f"source-families/{family}/src/main/java/buildcraft/lib/client/model/ModelUtil.java",
        "case WEST:", "case EAST:", "case DOWN:", "case UP:", "case NORTH:", "case SOUTH:",
    )
    require(
        f"source-families/{family}/src/main/java/buildcraft/factory/client/render/RenderPump.java",
        "getFluidStackForRender",
        "FluidRenderer.renderFluid",
    )
    if family == "old":
        require(
            "source-families/old/src/main/java/buildcraft/transport/pipe/flow/TravellingItem.java",
            "public boolean shouldRender(long tick, float partialTicks)",
            "return true;",
            "public ItemStack getStack()",
            "Math.max(0.0, Math.min(1.0,",
            "getConnectedType(side) == ConnectedType.PIPE",
            "double elapsed = Math.min(4.0, renderTime - tickFinished)",
            "if (forward != null) return position;",
            "visualTransitId <= 0L || isPhantom",
        )
        forbid_code(
            "source-families/old/src/main/java/buildcraft/transport/pipe/flow/TravellingItem.java",
            "clientBoundaryPrediction", "clientCenterPrediction", "clientSuccessorLinked",
            "clientStackId", "clientCenterPredictionSide",
        )
    else:
        # 1.21.11 uses a timestamped, bounded, one-tick render continuation.
        # The four old tick-wheel interpolation tokens belong to 26.X now.
        require(
            f"source-families/{family}/src/main/java/buildcraft/transport/pipe/flow/TravellingItem.java",
            "clientBoundaryPrediction",
            "clientCenterPrediction",
            "clientCenterPredictionSide",
            "int clientStackId = -1",
            "clientSuccessorLinked",
            "public boolean shouldRender(long tick, float partialTicks)",
            "double renderTime = tick + Math.max(0.0f, Math.min(1.0f, partialTicks));",
            "Math.min(MAX_CLIENT_PREDICTION_TICKS, renderTime - tickFinished)",
            "renderTime <= tickFinished || visualTransitId <= 0L || isPhantom",
            "getConnectedType(side) == ConnectedType.PIPE",
        )
        # 1.21.1 has its own downport and a separate four-tick fallback.
        require(
            "source-downports/1.21.X/1.21.1/family/src/main/java/buildcraft/transport/pipe/flow/TravellingItem.java",
            "public boolean shouldRender(long tick, float partialTicks)",
            "double elapsed = Math.min(4.0, renderTime - tickFinished)",
            "renderTime <= tickFinished || visualTransitId <= 0L || isPhantom",
            "getConnectedType(side) == ConnectedType.PIPE",
        )
    forbid(
        f"source-families/{family}/src/main/java/buildcraft/transport/pipe/flow/TravellingItem.java",
        "clientAtDestination",
    )

# The old prediction-wheel interpolation is still maintained for 26.X.
require(
    "source-families/26.X/src/main/java/buildcraft/transport/pipe/flow/TravellingItem.java",
    "tick + partialTicks - tickFinished",
    "float maxInterp = clientBoundaryPrediction ? 2.0f : 1.0f",
    "renderTime >= tickFinished",
    "clientSuccessorLinked && !clientBoundaryPrediction && !clientCenterPrediction",
)

# 1.21.11 uses the legacy partial-tick spatial path with a longer network
# grace period. The server still owns the routes, speeds and item lifecycle;
# modern packet arrival jitter must not turn into visual disappearances.
require(
    "version-src/1.21.11-neoforge/src/main/java/buildcraft/transport/client/ClientItemSegmentTimeline.java",
    "PLAYOUT_BUFFER_TICKS = 3",
    "MAX_LATE_BACKFILL_TICKS = 1",
    "TAIL_TICKS = 24",
    "TRACK_CLOCK_RETENTION_TICKS = 64",
    "track.lastFinish == Long.MIN_VALUE",
    "now - MAX_LATE_BACKFILL_TICKS",
    "track.serverToClientOffset += start - desiredStart",
    "isStale(long visualId, long serverStart)",
    "serverStart < track.lastServerStart",
)
require(
    "version-src/1.21.11-neoforge/src/main/java/buildcraft/transport/pipe/flow/PipeFlowItems.java",
    "mayContinueClientItem(TravellingItem item)",
    "clientRenderEnd(TravellingItem item)",
    "currentTime > clientRenderEnd(item)",
    "timeline.isStale(item.visualTransitId, serverStartTick)",
    "timeline.record(item.visualTransitId, item, item.tickStarted, item.tickFinished, now, serverStartTick)",
)
require(
    "version-src/1.21.11-neoforge/src/main/java/buildcraft/transport/pipe/flow/TravellingItem.java",
    "MAX_CLIENT_PREDICTION_TICKS = 1.0",
    "Math.min(MAX_CLIENT_PREDICTION_TICKS, renderTime - tickFinished)",
    "double fraction = Math.max(0.0, Math.min(1.0,",
)
forbid(
    "version-src/1.21.11-neoforge/src/main/java/buildcraft/transport/client/ClientItemSegmentTimeline.java",
    "TAIL_TICKS = 6",
    "track.segments.isEmpty() && !track.hasServerOffset",
)

require(
    "version-src/1.21.11-neoforge/src/main/java/buildcraft/transport/client/render/PipeFlowRendererItems.java",
    "flow.getVisualTick()",
    "flow.shouldRenderClientItem(item, partialTicks)",
    "item.getRenderPosition(BlockPos.ZERO, now, partialTicks, flow)",
    "itemState.submit(matrix, collector, light, overlay, 0)",
)

# Legacy/1.21.1 still build the pipe item body from cached quads. 1.21.11 instead keeps the
# already-baked JSON item body and composes only the colour overlay, avoiding an empty/stale custom body after reload.
require(
    "source-families/old/src/main/java/buildcraft/transport/client/model/ModelPipeItem.java",
    "QUADS_TOP", "QUADS_CENTER", "QUADS_BOTTOM", "createSectionQuads",
)
require(
    "source-families/1.21.X/src/main/java/buildcraft/transport/client/model/ModelPipeItem.java",
    "private final ItemModel baseModel",
    "this.colours[0] = baseModel",
    "new CompositeModel(List.of(baseModel",
)

require(
    "source-shared/src/main/java/buildcraft/lib/client/model/AdvModelCache.java",
    "class CacheHybrid",
    "indexedVariables",
    "dynamicVariables",
    "MAX_VALUES_PER_BUCKET",
)
require(
    "source-shared/src/main/java/buildcraft/transport/pipe/PipeEventBus.java",
    "Map<Class<?>, LocalHandler[]> eventHandlers",
    "eventHandlers.get(eventClass)",
    "if (handlers.length == 0) return false",
    "handler.invokeMatchingEvent(event)",
    "eventHandlers.clear()",
)
for rel in (
    "version-src/1.19.2-forge/src/main/java/buildcraft/transport/block/BlockPipeHolder.java",
    "version-src/1.20.1-forge/src/main/java/buildcraft/transport/block/BlockPipeHolder.java",
    "source-platforms/neoforge/src/main/java/buildcraft/transport/block/BlockPipeHolder.java",
):
    require(rel, "getCachedConnectionShapes(pipe).combined()")

# Adjacent-block signal bridge is a public API2 extension point, not a render-only special case.
require(
    "source-shared/src/main/java/buildcraft/api/v2/signal/SignalPortProvider.java",
    "interface SignalPortProvider",
    "signalPort(Direction side, ResourceLocation channelId)",
)
require(
    "source-shared/src/main/java/buildcraft/api/v2/signal/SignalPort.java",
    "publishedValue()",
    "receive(T value, OperationMode mode)",
)
require(
    "source-shared/src/main/java/buildcraft/transport/api2/SignalServiceImpl.java",
    "ExternalSignalPort",
    "SignalPortProvider",
    "gatesChanged = true",
)
for family in ("old", "1.21.X"):
    require(
        f"source-families/{family}/src/main/java/buildcraft/transport/wire/WorldSavedDataWireSystems.java",
        "getExternalPort",
        "publishedValue()",
        "receive(powered, OperationMode.EXECUTE)",
    )

# Every audited performance marker must be resolved instead of simply surviving under a different backend copy.
obsolete = (
    "Apply the scale supplier during 1.19.2 text rendering",
    "Avoid ticking Builder every server tick when it has no pending work",
    "Cache the biome lookup until the engine changes position/world",
    "Replace direct neighbour lookup with a reusable tile/capability buffer",
    "Implement round-robin extraction for fluid Diamond Wooden Pipes before exposing this mode",
    "Revisit the fluid-pipe buffer capacity formula",
    "Correctly control UV inversion per rendered fluid face",
    "Let callers provide the fluid-render light level instead of forcing full-bright",
    "Make fluid UV tiling independent of assumed texture resolution",
    "Derive the render bounds from the connected Heat Exchanger section instead of a fixed radius",
    "Expose the combined item wrapper through IItemTransactor as well",
    "Strip non-functional display metadata when normalizing ItemStacks",
    "Derive insertion travel distance from the actual connected geometry",
    "Support NBT/components in FluidStack JSON deserialization",
    "Restore/use the static laser-box path instead of rendering every segment dynamically",
    "Verify and correct per-face UV orientation/mirroring",
    "Render distinct item-pipe quads when center/top/bottom sprites differ",
    "Derive the particle sprite from the active pipe model instead of textures[0]",
    "Initialize and reuse a neighbour/tile cache for power-pipe lookups",
    "Render the pumped fluid in the pump renderer",
    "Transform/renormalize normals when vertices are non-uniformly scaled",
    "Add a fallback cache for models that cannot be represented by the indexed cache",
    "Add a cache that will split up the model based on dependencies to variables",
    "Add client-side item advancement/interpolation between network updates",
    "Give pluggables a structured state-sync contract instead of ad-hoc networking",
    "Add a cheap handler-presence mask to avoid dispatch work for unused PipeEvent types",
    "Cache variable-length pipe ray-trace connection shapes",
    "Support wire connections from pipes to adjacent blocks where applicable",
)
for path in ROOT.rglob("*.java"):
    if any(part in {"build", ".gradle"} for part in path.parts):
        continue
    source = path.read_text(encoding="utf-8", errors="ignore")
    for marker in obsolete:
        if marker in source:
            errors.append(f"{path.relative_to(ROOT)}: unresolved audited performance marker {marker!r}")

if errors:
    for error in errors:
        print("ERROR:", error)
    sys.exit(1)

print("Performance regression guards OK")
print(" - idle machine/pipe lookup hot paths use bounded or neighbour caches")
print(" - fluid routing/rendering contracts cover RR, capacity, UV and caller light")
print(" - item/fluid JSON, matching and transactor compatibility are preserved")
print(" - laser/model/pipe render caches avoid the audited rebuild paths")
print(" - transport interpolation, event dispatch and pluggable sync are structured")
print(" - classic wires expose a bidirectional API2 adjacent-block endpoint")
