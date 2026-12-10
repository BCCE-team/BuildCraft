"""Target text-transform pipeline used by the generic source materializer."""
from __future__ import annotations

from pathlib import Path

from .java_compat import upgrade_symbols
from .neoforge263 import (bridge_internal_power_actions, relocate_removed_neoforge_apis,
                          upgrade_minecraft_263_apis, uses_internal_storage_contracts)
from source_preprocessor import version_tuple
from .minecraft264 import upgrade_minecraft_264_apis
from .gametest import generate_gametest_registry, transform_gametest_source
from .java_symbols import downport_symbols
from .lib_symbols import upgrade_lib_symbols
from .resources import apply_resource_transforms, generate_target_resources
from .projecte import generate_projecte_resources


def apply_text_transforms(
    text: str, *, minecraft: str, relative: str, native_source: bool = False,
    platform: str = "neoforge"
) -> str:
    # Whole-file source variants are maintained directly against the selected
    # Minecraft API and therefore bypass mechanical upgrade transforms.
    # Resource-format transforms remain deterministic and also apply to
    # source-selected resource files.
    if not native_source:
        text = upgrade_symbols(text, minecraft=minecraft, relative=relative)
    else:
        text = downport_symbols(text, minecraft=minecraft, relative=relative)
    text = upgrade_lib_symbols(text, minecraft=minecraft, relative=relative)
    text = relocate_removed_neoforge_apis(text, minecraft=minecraft, relative=relative, platform=platform)
    text = upgrade_minecraft_263_apis(text, minecraft=minecraft, relative=relative)
    # Fabric 26.2 needs the internal storage/MJ contracts, not the 26.3 vanilla rewrites.
    if uses_internal_storage_contracts(minecraft, platform) and version_tuple(minecraft) < version_tuple("26.3"):
        text = bridge_internal_power_actions(text, relative=relative)
    text = transform_gametest_source(text, minecraft=minecraft, relative=relative)
    text = upgrade_minecraft_264_apis(text, minecraft=minecraft, relative=relative, platform=platform)
    return apply_resource_transforms(text, minecraft=minecraft, relative=relative)


def generate_target_files(
    destination_root: Path, *, minecraft: str, family: str, platform: str
) -> int:
    generated = generate_target_resources(
        destination_root, minecraft=minecraft, family=family, platform=platform
    )
    generated += generate_projecte_resources(destination_root, minecraft=minecraft)
    generated += generate_gametest_registry(
        destination_root, minecraft=minecraft, family=family, platform=platform
    )
    return generated


__all__ = ["apply_text_transforms", "generate_target_files"]
