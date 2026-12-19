"""Verify the holiday calendar, persisted choices, and BCCE restart semantics."""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / "source-shared/src/main/java/buildcraft"
sys.path.insert(0, str(ROOT / "scripts"))
from source_lookup import read_materialized_java
from target_matrix import load_targets

PROBE = r"""
import buildcraft.api.v2.config.ConfigDefinition.*;
import buildcraft.energy.event.ChristmasMode;
import buildcraft.energy.event.ChristmasModeConfig;
import buildcraft.lib.internal.config.ConfigurationRegistry;
import java.nio.file.*;
import java.time.*;
import java.util.*;

public final class ChristmasConfigurationProbe {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  private static void checkCalendar() {
    for (int year : new int[]{2027, 2028}) {
      var date = LocalDate.of(year, 1, 1);
      int festive = 0;
      for (; date.getYear() == year; date = date.plusDays(1)) {
        MonthDay monthDay = MonthDay.from(date);
        boolean expected = (date.getMonthValue() == 12 && date.getDayOfMonth() >= 24)
            || (date.getMonthValue() == 1 && date.getDayOfMonth() <= 7);
        boolean seasonal = ChristmasMode.SEASONAL.isActiveOn(monthDay);
        check(seasonal == expected, "Unexpected calendar result at " + date);
        check(!ChristmasMode.DISABLED.isActiveOn(monthDay), "disabled is not unconditional");
        check(ChristmasMode.ALWAYS.isActiveOn(monthDay), "always is not unconditional");
        if (seasonal) festive++;
      }
      check(festive == 15, "Expected 15 festive days in the year");
    }
  }

  private static void writeMode(Path file, String mode) throws Exception {
    Files.createDirectories(file.getParent());
    Properties properties = new Properties();
    properties.setProperty(ChristmasModeConfig.ID, mode);
    try (var writer = Files.newBufferedWriter(file)) {
      properties.store(writer, "");
    }
  }

  public static void main(String[] args) throws Exception {
    checkCalendar();
    var registry = ConfigurationRegistry.INSTANCE;
    ChristmasModeConfig.register();
    var definition = registry.definitions().stream()
        .filter(d -> d.id().equals(ChristmasModeConfig.ID)).findFirst().orElseThrow();
    check(definition.kind() == Kind.ENUM, "Setting must be a choice");
    check(definition.scope() == Scope.SERVER && definition.section() == Section.WORLD,
        "Expected authoritative world config");
    check(definition.choices().equals(List.of("24_dec-7_jan", "disabled", "always")), "Choice IDs changed");
    check(definition.defaultValue().equals("24_dec-7_jan"), "Wrong default");
    check(definition.applyPolicy() == ApplyPolicy.RESTART, "World reopen must not apply changes");
    try {
      definition.validate("25_dec-7_jan");
      throw new AssertionError("Accepted an unlisted mode");
    } catch (IllegalArgumentException expected) { }

    String activeMode = args[0];
    check(registry.value(ChristmasModeConfig.ID).orElseThrow().equals(activeMode), "Wrong saved mode");
    check(ChristmasMode.isActive() == (activeMode.equals("always") ||
        (activeMode.equals("24_dec-7_jan") && ChristmasMode.SEASONAL.isActiveOn(MonthDay.now()))),
        "Mode must be effective as soon as the energy config is registered");

    if (activeMode.equals("always")) {
      long revision = registry.snapshot(Scope.SERVER).revision();
      registry.commitLocalDefaults(revision, Map.of(ChristmasModeConfig.ID, "disabled"));
      ChristmasModeConfig.refresh();
      check(ChristmasMode.isActive(), "Edits must not immediately replace the mode");
      registry.openLocalWorld();
      ChristmasModeConfig.refresh();
      check(ChristmasMode.isActive(), "Integrated world reload applied a pending restart setting");
      registry.closeWorld();
      System.out.println("Saved disabled mode for next process");
    } else if (activeMode.equals("disabled")) {
      Path world = Path.of("world");
      writeMode(world.resolve("buildcraft/configuration.properties"), "always");
      registry.openWorld(world);
      ChristmasModeConfig.refresh();
      check(ChristmasMode.isActive(), "First dedicated world did not supply its mode");
      registry.commit(Scope.SERVER, registry.snapshot(Scope.SERVER).revision(),
          Map.of(ChristmasModeConfig.ID, "disabled"));
      registry.closeWorld();
      registry.openWorld(world);
      ChristmasModeConfig.refresh();
      check(ChristmasMode.isActive(), "World reopen applied a pending restart setting");
      registry.closeWorld();
    }
    System.out.println("Christmas configuration passed");
  }
}
"""


class ConfigurationChristmasTests(unittest.TestCase):
    def test_calendar_choice_and_restart_lifecycle(self):
        with tempfile.TemporaryDirectory(prefix="bcce-christmas-config-") as directory:
            work = Path(directory)
            probe = work / "ChristmasConfigurationProbe.java"
            probe.write_text(PROBE, encoding="utf-8")
            sources = sorted((JAVA / "api/v2/config").glob("*.java"))
            sources += [
                JAVA / "lib/internal/config/ConfigurationRegistry.java",
                JAVA / "energy/event/ChristmasMode.java",
                JAVA / "energy/event/ChristmasModeConfig.java",
            ]
            subprocess.run(
                ["javac", "--release", "17", "-d", str(work), *map(str, sources), str(probe)],
                check=True, timeout=60,
            )

            def run(expected):
                result = subprocess.run(
                    ["java", "-cp", str(work), "ChristmasConfigurationProbe", expected],
                    cwd=work, capture_output=True, text=True, timeout=30,
                )
                self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
                self.assertIn("Christmas configuration passed", result.stdout)

            # Check the factory default, a stored "always", and the value from a real restart.
            run("24_dec-7_jan")
            config = work / "config/buildcraft"
            config.mkdir(parents=True, exist_ok=True)
            (config / "server-defaults.properties").write_text(
                "buildcraftenergy\\:events/christmas_chocolate=always\n", encoding="utf-8",
            )
            run("always")
            run("disabled")

    def test_config_loaded_on_every_target(self):
        for target in load_targets():
            with self.subTest(target=target.id):
                config = read_materialized_java(target.id, "src/main/java/buildcraft/energy/BCEnergyConfig.java")
                self.assertEqual(config.count("ChristmasModeConfig.register();"), 1)
                self.assertEqual(config.count("ChristmasModeConfig.refresh();"), 1)
                self.assertNotIn("SpecialEventType", config)


if __name__ == "__main__":
    unittest.main()
