"""Real-game trace collector: input isolation, strict schema and all-target comparison."""
import importlib.util
import json
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from target_matrix import ci_matrix, load_targets

SPEC = importlib.util.spec_from_file_location("system_trace_parity", ROOT / "scripts/ci-system-trace-parity.py")
trace = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(trace)


class SystemTraceParityTests(unittest.TestCase):
    def setUp(self):
        self.samples = {
            "sorted_network_recovery": {"preferred": "5", "fallback": "7", "drops": "0", "inFlight": "false"},
            "enriched_item_pipeline": {"count": "1", "damage": "117", "sameData": "true"},
            "isolated_fluid_pipelines": {"waterDestination": "1000", "lavaDestination": "1000"},
            "mixed_factory_recovery": {"oakDelivery": "8", "spruceDelivery": "4",
                                       "waterDestination": "1000", "waterSource": "0",
                                       "inFlight": "false", "waterInPipes": "0"},
        }
        self.targets = [row["target"] for row in ci_matrix(load_targets())["include"]]

    def line(self, name, fields):
        body = "|".join(f"{k}={v}" for k, v in fields.items())
        return f"[Server thread/INFO] [buildcraftlib]: BCCE_SYSTEM_TRACE|{name}|{body}"

    def make_dataset(self, root, target, scenarios=None):
        folder = root / "build" / "test-traces"
        folder.mkdir(parents=True, exist_ok=True)
        (folder / f"{target}.trace.json").write_text(json.dumps({"schema": 1, "target": target,
            "scenarios": scenarios or self.samples}), encoding="utf-8")

    def test_startup_version_banner_uses_explicit_event_on_every_target(self):
        from source_lookup import read_materialized_java
        for target in self.targets:
            with self.subTest(target=target):
                source = read_materialized_java(target, "src/main/java/buildcraft/lib/BCLib.java")
                self.assertEqual(len(re.findall(r'BCLog\.explicitEvent\("Starting BuildCraft', source)), 1)
                self.assertNotIn('BCLog.logger.info("Starting BuildCraft', source)

    def test_real_emitter_survives_every_logging_profile(self):
        if not (shutil.which("javac") and shutil.which("java")):
            self.skipTest("Java toolchain is not available")
        from test_logging_profiles import java_fixture, SOURCES
        with tempfile.TemporaryDirectory(prefix="bcce-system-trace-") as tmp:
            d = Path(tmp)
            sources = java_fixture(d / "fixture")
            sources += [SOURCES / name for name in (
                "BCLogProfile.java", "BCProfileLogger.java", "BCLog.java", "BCDebugging.java")]
            sources.append(ROOT / "source-shared/src/gametest/java/buildcraft/gametest/SystemTrace.java")
            probe = d / "TraceProbe.java"
            probe.write_text('''import buildcraft.gametest.SystemTrace;
import buildcraft.lib.internal.debug.BCLog;
import org.apache.logging.log4j.LogManager;
public class TraceProbe {
    public static void main(String[] args) {
        BCLog.logger.info("ordinary-info");
        BCLog.explicitEvent("Starting BuildCraft 8.0.32");
        SystemTrace.emit("fixture", "z", "9", "a", "1");
        for (String event : LogManager.EVENTS) System.out.println(event);
    }
}
''', encoding="utf-8")
            classes = d / "classes"
            classes.mkdir()
            result = subprocess.run(["javac", "--release", "17", "-encoding", "UTF-8",
                "-d", str(classes), *map(str, sources), str(probe)],
                capture_output=True, text=True, timeout=60)
            self.assertEqual(result.returncode, 0, result.stderr)
            for profile in ("default", "debug", "hard-debugging", "verbose"):
                with self.subTest(profile=profile):
                    run = subprocess.run(["java", f"-Dbuildcraft.log.profile={profile}",
                        "-cp", str(classes), "TraceProbe"], capture_output=True, text=True, timeout=20)
                    self.assertEqual(run.returncode, 0, run.stderr)
                    lines = run.stdout.splitlines()
                    emitted = [line for line in lines if trace.TRACE_PREFIX in line]
                    self.assertEqual(emitted, ["INFO:BCCE_SYSTEM_TRACE|fixture|a=1|z=9|[]"])
                    self.assertIn("INFO:Starting BuildCraft 8.0.32|[]", lines)
                    self.assertEqual(any("ordinary-info" in line for line in lines),
                                     profile in ("hard-debugging", "verbose"))

    def test_extracts_each_live_world_observation(self):
        text = "\n".join(["GameTest started", *[self.line(k, v) for k, v in self.samples.items()]])
        self.assertEqual(trace.parse_log(text), self.samples)

    def test_does_not_accept_startup_messages_as_a_completed_game_test(self):
        with self.assertRaisesRegex(ValueError, "Missing completed"):
            trace.parse_log("GameTest server started and created atlas")

    def test_refuses_duplicate_scenarios(self):
        text = "\n".join([self.line(k, v) for k, v in self.samples.items()] +
                         [self.line("enriched_item_pipeline", self.samples["enriched_item_pipeline"])])
        with self.assertRaisesRegex(ValueError, "Duplicate observation"):
            trace.parse_log(text)

    def test_refuses_repeated_dimensions(self):
        with self.assertRaisesRegex(ValueError, "duplicated"):
            trace.parse_observation("BCCE_SYSTEM_TRACE|pipe|count=1|count=2")

    def test_valid_real_log_can_be_written_as_target_artifact(self):
        with tempfile.TemporaryDirectory() as tmp:
            d = Path(tmp)
            log = d / "log"
            log.write_text("\n".join(self.line(k, v) for k, v in self.samples.items()))
            target = self.targets[0]
            output = d / "results" / f"{target}.trace.json"
            trace.extract(target, log, output, self.targets)
            self.assertEqual(json.loads(output.read_text())["scenarios"], self.samples)

    def test_compares_all_targets_and_rejects_drift(self):
        with tempfile.TemporaryDirectory() as tmp:
            d = Path(tmp)
            for target in self.targets:
                self.make_dataset(d, target)
            trace.compare(d, self.targets)
            bad = {k: dict(v) for k, v in self.samples.items()}
            bad["enriched_item_pipeline"]["damage"] = "116"
            self.make_dataset(d, self.targets[-1], bad)
            with self.assertRaisesRegex(ValueError, "damage"):
                trace.compare(d, self.targets)

    def test_mixed_factory_water_drift_is_detected_between_versions(self):
        with tempfile.TemporaryDirectory() as tmp:
            d = Path(tmp)
            for target in self.targets:
                self.make_dataset(d, target)
            altered = {key: dict(value) for key, value in self.samples.items()}
            altered["mixed_factory_recovery"]["waterDestination"] = "999"
            self.make_dataset(d, self.targets[1], altered)
            with self.assertRaisesRegex(ValueError, "mixed_factory_recovery / waterDestination"):
                trace.compare(d, self.targets)

    def test_missing_or_extra_target_fails_closed(self):
        with tempfile.TemporaryDirectory() as tmp:
            d = Path(tmp)
            for target in self.targets[:-1]:
                self.make_dataset(d, target)
            with self.assertRaisesRegex(ValueError, "Missing per-target"):
                trace.compare(d, self.targets)
            self.make_dataset(d, self.targets[-1])
            unexpected = "999.999-fabric"
            self.assertNotIn(unexpected, self.targets)
            self.make_dataset(d, unexpected)
            with self.assertRaisesRegex(ValueError, "Unexpected"):
                trace.compare(d, self.targets)
            (d / "build" / "test-traces" / f"{unexpected}.trace.json").unlink()
            payload = d / "extra" / f"{self.targets[0]}.trace.json"
            payload.parent.mkdir()
            payload.write_text(json.dumps({"schema": 1, "target": self.targets[0], "scenarios": self.samples}))
            with self.assertRaisesRegex(ValueError, "duplicate"):
                trace.compare(d, self.targets)

    def test_configured_targets_match_real_manifest(self):
        targets = trace.configured_targets(ROOT / "build-config/targets.properties")
        self.assertEqual(targets, self.targets)

    def test_configured_targets_follow_registry_changes(self):
        with tempfile.TemporaryDirectory() as tmp:
            manifest = Path(tmp) / "targets.properties"
            for targets in (self.targets[:-1], [*self.targets, "999.999-fabric"]):
                with self.subTest(targets=targets):
                    manifest.write_text("targets=" + ",".join(targets) + "\n", encoding="utf-8")
                    self.assertEqual(trace.configured_targets(manifest), targets)

    def test_configured_targets_reject_invalid_registry(self):
        with tempfile.TemporaryDirectory() as tmp:
            manifest = Path(tmp) / "targets.properties"
            for contents in ("", "targets=\n", "targets=invalid\n",
                             "targets=1.20.1-forge,1.20.1-forge\n",
                             "targets=1.20.1-forge\ntargets=1.20.1-fabric\n"):
                with self.subTest(contents=contents):
                    manifest.write_text(contents, encoding="utf-8")
                    with self.assertRaises(ValueError):
                        trace.configured_targets(manifest)


if __name__ == "__main__":
    unittest.main()
