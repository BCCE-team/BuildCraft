#!/usr/bin/env python3
"""Exercise the actual client smoke entry point with controlled loader logs."""
from __future__ import annotations

import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

SCRIPTS = Path(__file__).resolve().parents[1]
ATLAS = "[12:34:57] [Render thread/INFO]: Created: 1024x1024x4 minecraft:textures/atlas/blocks.png-atlas"
FABRIC_REI = "[12:34:56] [main/INFO]: Loading 72 mods:\n\t- roughlyenoughitems 16.0.799"
FABRIC_EMI = "[12:34:56] [main/INFO]: Loading 72 mods:\n\t- emi 1.1.24"


@unittest.skipUnless(os.name == "posix" and shutil.which("setsid"), "requires POSIX Bash and setsid")
class ClientSmokeTests(unittest.TestCase):
    def smoke(self, profile=None, *, target="1.20.1-fabric", stdout="", latest="", debug="", stale="",
              late="", stability=0, stop=False, buildcraft=True):
        with tempfile.TemporaryDirectory(prefix="bcce-client-smoke-") as tmp:
            root = Path(tmp)
            scripts = root / "scripts"
            scripts.mkdir()
            for filename in ("ci-client-smoke.sh", "ci-smoke-common.sh"):
                shutil.copy2(SCRIPTS / filename, scripts / filename)
            env = dict(os.environ)
            env.pop("CLIENT_RUNTIME_PROFILE", None)
            if profile is not None:
                env["CLIENT_RUNTIME_PROFILE"] = profile
            run_profile = profile or "jei"
            run = root / "run-client-smoke" / "old" / target / run_profile
            (run / "logs").mkdir(parents=True)
            (run / "logs/latest.log").write_text(stale, encoding="utf-8")
            (run / "logs/debug.log").write_text(stale, encoding="utf-8")
            build = root / "builds/old"
            (build / "gradle").mkdir(parents=True)
            (build / "gradle/gradle-daemon-jvm.properties").write_text("toolchainVersion=17\n", encoding="utf-8")
            conf = root / "build-config"
            conf.mkdir()
            (conf / "targets.properties").write_text(f"target.{target}.java.version=17\n", encoding="utf-8")
            (conf / "common.properties").write_text("common.mod.version=8.0.35\n", encoding="utf-8")
            if buildcraft:
                stdout += f"\n[12:34:56] [main/INFO] [BuildCraft/]: Starting BuildCraft 8.0.35+{target.replace('-', '+')}"
            bin_dir = root / "bin"
            bin_dir.mkdir()
            self.write_exec(bin_dir / "java", "#!/bin/sh\nexit 0\n")
            self.write_exec(bin_dir / "xvfb-run", "#!/bin/sh\nshift 3\nexec \"$@\"\n")
            self.write_exec(build / "gradlew", """#!/usr/bin/env bash
set -eu
printf '%s\n' "$@" > "$SMOKE_ROOT/args"
printf '%s\n' "$SMOKE_STDOUT"
printf '%s\n' "$SMOKE_LATEST" > "$SMOKE_RUN/logs/latest.log"
printf '%s\n' "$SMOKE_DEBUG" > "$SMOKE_RUN/logs/debug.log"
if [[ "$SMOKE_STOP" == 1 ]]; then exit 0; fi
if [[ -n "$SMOKE_LATE" ]]; then
  sleep 4
  printf '%s\n' "$SMOKE_LATE" >> "$SMOKE_RUN/logs/latest.log"
fi
while true; do sleep 60; done
""")
            log_file = root / "reports" / "custom.log"
            env.update(
                PATH=f"{bin_dir}:{env['PATH']}",
                JAVA_HOME_17_X64=str(root),
                BUILD_GENERATION="old",
                STONECUTTER_TARGET=target,
                CLIENT_STARTUP_TIMEOUT="7",
                CLIENT_STABILITY_SECONDS=str(stability),
                CLIENT_LOG_FILE=str(log_file),
                SMOKE_ROOT=str(root),
                SMOKE_RUN=str(run),
                SMOKE_STDOUT=stdout,
                SMOKE_LATEST=latest,
                SMOKE_DEBUG=debug,
                SMOKE_LATE=late,
                SMOKE_STOP=str(int(stop)),
            )
            result = subprocess.run(
                ["bash", str(scripts / "ci-client-smoke.sh")],
                env=env, capture_output=True, text=True, timeout=15, check=False,
            )
            args = root / "args"
            return result, args.read_text().splitlines() if args.exists() else [], log_file.exists()

    @staticmethod
    def write_exec(path: Path, text: str):
        path.write_text(text, encoding="utf-8")
        path.chmod(0o755)

    def test_requires_fabric_expected_viewer_and_forwards_profile(self):
        result, args, log_created = self.smoke("rei", stdout=ATLAS, latest=FABRIC_REI)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("verified by the mod loader: roughlyenoughitems", result.stdout)
        self.assertIn("-Pci_client_smoke=true", args)
        self.assertIn("-Pci_runtime_profile=rei", args)
        self.assertIn("-Precipe_viewer_mod=rei", args)
        self.assertTrue(log_created)

    def test_fabric_loom_format(self):
        # Fabric Loom's dev log has a logger name instead of raw Loader's colon.
        loaded = ("[21:56:14] [main/INFO] (FabricLoader) Loading 65 mods:\r\n"
                  "        - buildcraftlib 8.0.35+1.21.1+fabric\r\n"
                  "        - roughlyenoughitems 16.0.799")
        result, _, _ = self.smoke("rei", target="1.21.1-fabric", stdout=loaded, latest=ATLAS)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_default_jei_and_legacy_forge_constructor_trace(self):
        mod = "[12:34:56] [modloading-worker-0/TRACE] [ne.mi.fm.ja.FMLModContainer/LOADING]: Loaded mod instance jei of type mezz.jei.forge.JustEnoughItems"
        result, args, _ = self.smoke(target="1.20.1-forge", stdout=ATLAS, debug=mod)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("-Pci_runtime_profile=jei", args)
        self.assertIn("-Precipe_viewer_mod=jei", args)

    def test_neoforge_requires_mod_list_not_coordinate(self):
        out = "[main/INFO] [ne.ne.fm.lo.mo.ModDiscoverer/]:\n     Mod List:\n\t\tName Version (Mod Id)\n\n\t\tEMI 1.1.21+1.21.1+neoforge (emi)"
        result, _, _ = self.smoke("emi", target="1.21.1-neoforge", stdout=out, latest=ATLAS)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("verified by the mod loader: emi", result.stdout)

    def test_atlas_only_ignores_stale_log_coordinates_and_prefixes(self):
        result, _, _ = self.smoke(
            "emi", stale=FABRIC_EMI, stdout=f"Resolved maven.modrinth:emi:1.1.24\n{ATLAS}",
            latest="[main/INFO]: Loading 72 mods:\n\t- emi_compat 1.1.24\n[main/INFO]: setup\n\t- emi 1.1.24",
        )
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("No loader evidence for the expected recipe viewer 'emi'", result.stdout)

    def test_viewer_and_atlas_do_not_substitute_for_buildcraft(self):
        result, _, _ = self.smoke("emi", stdout=ATLAS + "\n[main/INFO] Starting BuildCraft 8.0.350",
                                  latest=FABRIC_EMI, buildcraft=False)
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("did not report BuildCraft startup version", result.stdout)

    def test_rejects_competing_viewer(self):
        result, _, _ = self.smoke("rei", stdout=ATLAS, latest=FABRIC_REI + "\n\t- jei 15.20.0.106")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("unexpected recipe viewer 'jei'", result.stdout)

    def test_late_emi_entrypoint_failure_wins_over_readiness(self):
        result, _, _ = self.smoke("emi", stdout=ATLAS, latest=FABRIC_EMI, stability=6,
                                  late="RuntimeException: Could not execute entrypoint stage 'client' due to errors, provided by 'emi'")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("fatal startup/render error", result.stdout)

    def test_rei_specific_fatal_messages_fail_with_the_client_still_running(self):
        for diagnostic in (
            "Failed to initialize REI entry point",
            "Errors during Roughly Enough Items' initialization",
            "net.fabricmc.loader.api.LanguageAdapterException: could not instantiate adapter",
        ):
            with self.subTest(diagnostic=diagnostic):
                result, _, _ = self.smoke("rei", stdout=ATLAS, latest=FABRIC_REI + "\n" + diagnostic)
                self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
                self.assertIn("fatal startup/render error", result.stdout)

    def test_client_exit_is_not_a_pass_even_with_good_logs(self):
        result, _, _ = self.smoke("emi", stdout=ATLAS, latest=FABRIC_EMI, stop=True)
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("exited before smoke completion", result.stdout)

    def test_unknown_profile_rejected_before_launch(self):
        result, args, _ = self.smoke("all")
        self.assertEqual(result.returncode, 2, result.stdout + result.stderr)
        self.assertIn("must be jei, rei, or emi", result.stderr)
        self.assertEqual(args, [])


if __name__ == "__main__":
    unittest.main()
