/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft.builders.snapshot;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.annotation.Nonnull;

import org.apache.commons.lang3.tuple.Pair;

import buildcraft.lib.internal.core.InvalidInputDataException;
import buildcraft.builders.internal.schematic.legacy.ISchematicEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import buildcraft.builders.internal.schematic.legacy.SchematicEntityContext;
import buildcraft.lib.misc.NBTUtilBC;
import buildcraft.lib.misc.RotationUtil;
import buildcraft.builders.BuildersNbtUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import buildcraft.lib.fluid.FluidStack;

public class SchematicEntityDefault implements ISchematicEntity {
    private CompoundTag entityNbt;
    private Vec3 pos;
    private BlockPos hangingPos;
    private Direction hangingFacing;
    private Rotation entityRotation = Rotation.NONE;

    private static CompoundTag saveEntity(Entity entity) {
        CompoundTag nbt = new CompoundTag();
        entity.save(nbt);
        return nbt;
    }

    public static boolean predicate(SchematicEntityContext context) {
        ResourceLocation registryName = EntityType.getKey(context.entity.getType());
        return registryName != null &&
            RulesLoader.READ_DOMAINS.contains(registryName.getNamespace()) &&
            RulesLoader.getRules(
            		EntityType.getKey(context.entity.getType()),
                saveEntity(context.entity)
            )
                .stream()
                .anyMatch(rule -> rule.capture);
    }

    @Override
    public void init(SchematicEntityContext context) {
        entityNbt = saveEntity(context.entity);
        ResourceLocation entityId = EntityType.getKey(context.entity.getType());
        if (entityId != null) {
            InventoryContentPolicy.stripDisallowedEntityContent(
                entityId,
                entityNbt,
                RulesLoader.getRules(entityId, entityNbt)
            );
        }
        pos = context.entity.position().subtract(Vec3.atLowerCornerOf(context.basePos));
        if (context.entity instanceof HangingEntity) {
        	HangingEntity entityHanging = (HangingEntity) context.entity;
            hangingPos = entityHanging.getPos().subtract(context.basePos);
            hangingFacing = entityHanging.getDirection();
        } else {
            hangingPos = BlockPos.containing(pos);
            hangingFacing = Direction.NORTH;
        }
    }

    /** An unrelated entity at the same coordinates cannot satisfy this Blueprint element. */
    public boolean matchesEntityType(Entity entity) {
        return entity != null && entityNbt != null
            && EntityType.getKey(entity.getType()).toString().equals(entityNbt.getString("id"));
    }

    /** Match a placed vanilla decoration by anchor and facing, not only by its
     * moving entity centre. Item-frame content is part of the schematic state.
     * ItemStack comparison includes NBT in legacy Forge versions. */
    public boolean matchesPlacedEntity(Entity entity, BlockPos basePos, double maxDistanceSq) {
        if (!matchesEntityType(entity)) return false;
        if (entity instanceof HangingEntity hanging) {
            if (hangingPos == null || hangingFacing == null
                || !hanging.getPos().equals(basePos.offset(hangingPos))
                || hanging.getDirection() != hangingFacing) return false;
        } else if (pos == null || entity.distanceToSqr(
            Vec3.atLowerCornerOf(basePos).add(pos)) >= maxDistanceSq) {
            return false;
        }
        if (entity instanceof net.minecraft.world.entity.decoration.ItemFrame frame) {
            ItemStack stored = entityNbt.contains("Item", Tag.TAG_COMPOUND)
                ? ItemStack.of(entityNbt.getCompound("Item")) : ItemStack.EMPTY;
            ItemStack installed = frame.getItem();
            if (stored.isEmpty() != installed.isEmpty()) return false;
            if (!stored.isEmpty() && (!ItemStack.isSameItemSameTags(stored, installed)
                || stored.getCount() != installed.getCount())) return false;
            if (entityNbt.contains("ItemRotation", Tag.TAG_ANY_NUMERIC)
                && frame.getRotation() != entityNbt.getByte("ItemRotation")) return false;
        }
        return true;
    }

    @Override
    public Vec3 getPos() {
        return pos;
    }

    @Nonnull
    @Override
    public List<ItemStack> computeRequiredItems(Level level) {
        ResourceLocation entityId = new ResourceLocation(entityNbt.getString("id"));
        Set<JsonRule> rules = RulesLoader.getRules(
            entityId,
            entityNbt
        );
        if (rules.isEmpty()) {
            throw new IllegalArgumentException("Rules are empty");
        }
        return rules.stream()
            .map(rule -> rule.requiredExtractors)
            .filter(Objects::nonNull)
            .flatMap(Collection::stream)
            .filter(requiredExtractor -> InventoryContentPolicy.isItemListExtractorAllowedForEntity(entityId, requiredExtractor))
            .flatMap(requiredExtractor -> requiredExtractor.extractItemsFromEntity(entityNbt, level).stream())
            .filter(((Predicate<ItemStack>) ItemStack::isEmpty).negate())
            .collect(Collectors.toList());
    }

    @Nonnull
    @Override
    public List<FluidStack> computeRequiredFluids(Level level) {
        Set<JsonRule> rules = RulesLoader.getRules(
            new ResourceLocation(entityNbt.getString("id")),
            entityNbt
        );
        return rules.stream()
            .map(rule -> rule.requiredExtractors)
            .filter(Objects::nonNull)
            .flatMap(Collection::stream)
            .flatMap(requiredExtractor -> requiredExtractor.extractFluidsFromEntity(entityNbt, level).stream())
            .filter(Objects::nonNull)
            .collect(Collectors.toList());
    }

    @Override
    public SchematicEntityDefault getRotated(Rotation rotation) {
        SchematicEntityDefault schematicEntity = SchematicEntityManager.createCleanCopy(this);
        schematicEntity.entityNbt = entityNbt;
        schematicEntity.pos = RotationUtil.rotateVec3(pos, rotation);
        schematicEntity.hangingPos = hangingPos.rotate(rotation);
        schematicEntity.hangingFacing = rotation.rotate(hangingFacing);
        schematicEntity.entityRotation = entityRotation.getRotated(rotation);
        return schematicEntity;
    }

    @Override
    public Entity build(BlockAndTintGetter world, BlockPos basePos) {
        ResourceLocation entityId = new ResourceLocation(entityNbt.getString("id"));
        Set<JsonRule> rules = RulesLoader.getRules(
            entityId,
            entityNbt
        );
        CompoundTag replaceNbt = rules.stream()
            .map(rule -> rule.replaceNbt)
            .filter(Objects::nonNull)
            .map(Tag.class::cast)
            .reduce(NBTUtilBC::merge)
            .map(CompoundTag.class::cast)
            .orElse(null);
        Vec3 placePos = Vec3.atLowerCornerOf(basePos).add(pos);
        BlockPos placeHangingPos = basePos.offset(hangingPos);
        CompoundTag newEntityNbt = new CompoundTag();
        entityNbt.getAllKeys().stream()
            .map(key -> Pair.of(key, entityNbt.get(key)))
            .forEach(kv -> newEntityNbt.put(kv.getKey(), kv.getValue()));
        BlueprintSecurity.stripUnsafeEntityState(newEntityNbt);
        newEntityNbt.put("Pos", NBTUtilBC.writeVec3(placePos));
        newEntityNbt.putUUID("UUID", UUID.randomUUID());
        boolean rotate = false;
        if (Stream.of("TileX", "TileY", "TileZ", "Facing").allMatch(newEntityNbt::contains)) {
            newEntityNbt.putInt("TileX", placeHangingPos.getX());
            newEntityNbt.putInt("TileY", placeHangingPos.getY());
            newEntityNbt.putInt("TileZ", placeHangingPos.getZ());
            newEntityNbt.putByte("Facing", (byte) hangingFacing.get3DDataValue());
        } else {
            rotate = true;
        }
        CompoundTag nbt = replaceNbt != null
                ? (CompoundTag) NBTUtilBC.merge(newEntityNbt, replaceNbt)
                : newEntityNbt;
        InventoryContentPolicy.stripDisallowedEntityContent(entityId, nbt, rules);
        Entity entity = null;
        if (world instanceof Level level) {
            entity = EntityType.create(nbt, level).orElse(null);
            if (entity != null) {
                if (rotate) {
                    entity.absMoveTo(
                        placePos.x,
                        placePos.y,
                        placePos.z,
                        2 * entity.getYRot() + (/*entity.getYRot()*/ - entity.rotate(entityRotation)),
                        entity.getXRot()
                    );
                }
                if (level instanceof ServerLevel serverLevel) {
                    serverLevel.addFreshEntity(entity);
                } else if (level instanceof FakeWorld fakeWorld) {
                    fakeWorld.addEntity(entity);
                }
            }
        }
        return entity;
    }

    @Override
    public Entity buildWithoutChecks(BlockAndTintGetter world, BlockPos basePos) {
        return build(world, basePos);
    }

    @Override
    public CompoundTag serializeNBT() {
        CompoundTag nbt = new CompoundTag();
        nbt.put("entityNbt", entityNbt);
        nbt.put("pos", NBTUtilBC.writeVec3(pos));
        nbt.put("hangingPos", NbtUtils.writeBlockPos(hangingPos));
        nbt.put("hangingFacing", NBTUtilBC.writeEnum(hangingFacing));
        nbt.put("entityRotation", NBTUtilBC.writeEnum(entityRotation));
        return nbt;
    }

    @Override
    public void deserializeNBT(CompoundTag nbt) throws InvalidInputDataException {
        entityNbt = nbt.getCompound("entityNbt");
        pos = NBTUtilBC.readVec3(nbt.get("pos"));
        hangingPos = BuildersNbtUtil.readBlockPos(nbt, "hangingPos");
        hangingFacing = NBTUtilBC.readEnum(nbt.get("hangingFacing"), Direction.class);
        entityRotation = NBTUtilBC.readEnum(nbt.get("entityRotation"), Rotation.class);

        // An editable blueprint must never bypass the normal capture rules by
        // supplying an arbitrary entity id (or an empty-cost entity).
        try {
            var requestedType = new ResourceLocation(entityNbt.getString("id"));
            if (requestedType == null || BuiltInRegistries.ENTITY_TYPE.getOptional(requestedType).isEmpty()
                || !RulesLoader.READ_DOMAINS.contains(requestedType.getNamespace())
                || RulesLoader.getRules(requestedType, entityNbt).stream().noneMatch(rule -> rule.capture)) {
                throw new InvalidInputDataException("Blueprint contains a non-capturable entity type");
            }
        } catch (IllegalArgumentException malformedId) {
            throw new InvalidInputDataException("Invalid blueprint entity identifier", malformedId);
        }
        if (pos == null || hangingPos == null || hangingFacing == null || entityRotation == null
            || !Double.isFinite(pos.x) || !Double.isFinite(pos.y) || !Double.isFinite(pos.z)) {
            throw new InvalidInputDataException("Invalid blueprint entity coordinates");
        }
    }

    /** Validate local coordinates before a blueprint can spawn this entity. */
    public boolean isInside(BlockPos size) {
        if (pos == null || hangingPos == null || size == null) return false;
        return Double.isFinite(pos.x) && Double.isFinite(pos.y) && Double.isFinite(pos.z)
            && pos.x >= 0 && pos.y >= 0 && pos.z >= 0
            && pos.x < size.getX() && pos.y < size.getY() && pos.z < size.getZ()
            && hangingPos.getX() >= 0 && hangingPos.getX() < size.getX()
            && hangingPos.getY() >= 0 && hangingPos.getY() < size.getY()
            && hangingPos.getZ() >= 0 && hangingPos.getZ() < size.getZ();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }

        SchematicEntityDefault that = (SchematicEntityDefault) o;

        return entityNbt.equals(that.entityNbt) &&
            pos.equals(that.pos) &&
            hangingPos.equals(that.hangingPos) &&
            hangingFacing == that.hangingFacing &&
            entityRotation == that.entityRotation;
    }

    @Override
    public int hashCode() {
        int result = entityNbt.hashCode();
        result = 31 * result + pos.hashCode();
        result = 31 * result + hangingPos.hashCode();
        result = 31 * result + hangingFacing.hashCode();
        result = 31 * result + entityRotation.hashCode();
        return result;
    }
}
