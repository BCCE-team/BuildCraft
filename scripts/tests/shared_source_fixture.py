"""Include production shared helpers when compiling isolated Java fixtures.

Fixtures often compile only a small, explicit source list. Follow imports of the
shared helpers rather than duplicating their implementations in fixture stubs.
"""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
from source_lookup import read_materialized_java

HELPERS = (
    'buildcraft.lib.inventory.RequirementStacks',
    'buildcraft.lib.net.PacketPayloads',
    'buildcraft.lib.client.model.QuadRenderValues',
    'buildcraft.robotics.internal.RobotWorldAccess',
    'buildcraft.robotics.internal.RobotBlockTarget',
)


ADDITIONAL_HELPERS = (
    'buildcraft.lib.misc.SaturatingAmounts',
    'buildcraft.builders.snapshot.SnapshotRegistryIds',
    'buildcraft.lib.nbt.LegacyGameProfileNbt',
    'buildcraft.robotics.internal.RobotPathChecks',
    'buildcraft.robotics.internal.RobotBlockTargetReader',
    'buildcraft.robotics.item.RobotItemData',
    'buildcraft.lib.fluid.FabricTankVolumes',
)


def include_shared_sources(sources, directory: Path, target: str) -> None:
    """Append exactly the required materialized sources to a javac input list."""
    texts = [Path(path).read_text(encoding='utf-8') for path in sources]
    for name in HELPERS + ADDITIONAL_HELPERS:
        if not any(re.search(r'^import (?:static )?' + re.escape(name) + r'(?:\.|;)', text, re.M)
                   for text in texts):
            continue
        relative = name.replace('.', '/') + '.java'
        if any(Path(path).as_posix().endswith('/' + relative) for path in sources):
            continue
        path = directory / 'shared-helpers' / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(read_materialized_java(target, 'src/main/java/' + relative), encoding='utf-8')
        sources.append(str(path))
