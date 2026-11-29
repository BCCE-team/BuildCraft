# Minecraft 1.20.1 Fabric port (experimental)

The old Fabric family-platform layer adapts the existing 1.20.1 Forge gameplay sources and the 1.21.1 Fabric platform implementation. The target uses Java 17, Gradle 8.8, Fabric Loom 1.6.12, official mappings and remapped distribution jars.

## Scope

- Registry, inventory, fluid and energy adapters; NBT item data and legacy FriendlyByteBuf networking.
- Legacy baked models, texture sprites, world rendering, fuel bucket models and converter upgrade limits.
- Version-specific recipe and tag resources, NBT crafting and optional JEI/Jade/REI/EMI/Mod Menu configuration.
- Stonecutter target and IDE/client launch configuration.

## Verification and limitations

Static port tests, Java 17 syntax parsing, resource checks and Stonecutter validation passed. Dependency-backed compilation was attempted but blocked by DNS resolution of services.gradle.org. Compilation, remapping, game launch, dedicated server and actual gameplay remain unverified. Optional integrations require runtime testing. Forge-only integrations (Forestry, IC2 and Create) are not enabled in the Fabric port. The target uses a separate network protocol; cross-loader interoperability is not claimed. Only an initial GameTest smoke fixture is provided, not the complete newer target suite. Release publishing and mandatory CI world-join coverage are not enabled for this experimental target.

Launch locally with `./run-client.ps1 1.20.1 -Loader fabric` under PowerShell, with Java 17 installed. Resolve compile and runtime diagnostics before release.
