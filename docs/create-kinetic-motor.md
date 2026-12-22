# BuildCraft → Create kinetic MJ motor

| Minecraft / loader | Pinned Create build in the development runtime |
|---|---|
| 1.19.2 Forge | 0.5.1i |
| 1.20.1 Forge | 6.0.8 |
| 1.21.1 NeoForge | 6.0.10 |

As of BCCE 8.0.35, the motor is registered only on the three targets above. The existing BuildCraft fluid-item adapter for Create potion bottles is enabled on these targets when supported Create is present.

The motor block is `buildcraftenergy:engine_create`. Craft it from an MJ dynamo, a precision mechanism, a piston, a shaft, and a gold gear. It accepts actual BuildCraft MJ via the five non-output faces; the sixth face is a native Create shaft connection. It does not expose FE or an MJ output.

- Place against a shaft or point the motor using either wrench.
- Supply a redstone signal to enable it (same activation convention as BuildCraft engines).
- Right-click with an empty hand to cycle **16 → 32 → 64 → 128 RPM**. Sneak-right-click with an empty hand reverses direction.
- Use Create goggles to inspect the generator stats, set speed, MJ cost, and buffer. With Jade installed, normal BuildCraft tooltip settings apply to the MJ buffer, temperature, and selected versus generated RPM.
- Capacity is 16 SU/RPM. The motor consumes the selected setting's full MJ/t during operation, including idle/overstressed time. Create's standard overload behavior stops rotation. An externally driven shaft in the opposite direction prevents MJ generation.
- Buffer is 160 MJ. A cold start needs 10 ticks' worth of energy; a running motor stops once it cannot pay the next tick. Excess MJ is rejected rather than discarded.
- The wood body and moving assembly use the BC8 redstone-engine look, with a shorter head and a native Create half-shaft at the output. The shaft uses the connected Create block's angle, including its stationary offset, and the same Create shaft renderer and block light sample. The piston follows the stock BC8 stroke and returns to rest after stopping; its pace follows actual shaft speed, limited to 1.25 cycles/s. These are client visuals, not energy timing.
- A powered, paid motor warms like a redstone engine and cools when idle. Heat survives save/reload and is readable through the BuildCraft heat API; external heat cannot set the motor temperature, and running up to its safe redstone temperature does not add an extra MJ cost.
- Create is optional. Without a supported Create version, the registered ID remains present as an inert block; its MJ NBT and settings survive loading and saving. The recipe and creative-tab entry are disabled. The motor is tagged non-movable in Create contraptions.

| RPM | MJ/t | SU |
|---:|---:|---:|
| 16 | 2 | 256 |
| 32 | 4 | 512 |
| 64 | 8 | 1024 |
| 128 | 16 | 2048 |

Create's official dependency guide: https://wiki.createmod.net/developers/depend-on-create/forge-1.20.1

## Development and verification

Create is included by default in normal Gradle client/server runs of the three targets above, including materialized standalone projects. Use `-Penable_create_runtime=false` to run a development instance without it. It is not bundled into the BCCE JAR and remains optional for released games/servers.

From the repository root, with the appropriate JDKs from CONTRIBUTING.md:

```sh
python scripts/tests/test_create_motor.py
python scripts/validate-source-families.py
(cd builds/old && ./gradlew :1.19.2-forge:build)
(cd builds/old && ./gradlew :1.20.1-forge:build)
(cd builds/1.21.X && ./gradlew --configure-on-demand :1.21.1-neoforge:build)
```

By default, the GameTest runtime on these three targets stays isolated without Create. To exercise the motor and a real Create shaft, run:

```sh
(cd builds/old && ./gradlew :1.19.2-forge:runGameTestServer -Pci_runtime_profile=create)
(cd builds/old && ./gradlew :1.20.1-forge:runGameTestServer -Pci_runtime_profile=create)
(cd builds/1.21.X && ./gradlew --configure-on-demand :1.21.1-neoforge:runGameTestServer -Pci_runtime_profile=create)
```

The same GameTests without the profile exercise the optional-mod fallback. Separately, launch a client and check that material and phase match an adjoining Create shaft at rest and at 128 RPM, the head retracts after stopping, and the Jade display shows warming and cooling. Verify wrenching, save/restart, unloading and Create overload. Static build/model checks do not substitute for either game test.
