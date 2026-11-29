"""Guard the Loom 1.8 runDir contract, including Windows path resolution."""
from pathlib import Path
import ntpath
import posixpath
import re
import unittest

ROOT = Path(__file__).resolve().parents[2]


class FabricLegacyRunPathTests(unittest.TestCase):
    def test_only_legacy_fabric_uses_relative_paths(self):
        script = (ROOT / 'build-logic/loaders/fabric-target.gradle').read_text()
        self.assertIn('def legacyFabric = minecraftVersion == "1.20.1"', script)
        helper = re.search(r'def loomRunDirectory = \{ File directory ->(.*?)\n\}', script, re.S)
        self.assertIsNotNone(helper)
        self.assertIn('if (!legacyFabric) return directory.absolutePath', helper[1])
        self.assertIn('project.projectDir.toPath().toAbsolutePath().normalize()', helper[1])
        self.assertIn('.relativize(directory.toPath().toAbsolutePath().normalize())', helper[1])
        self.assertIn(".toString().replace(File.separator, '/')", helper[1])

    def test_all_run_configurations_use_helper(self):
        script = (ROOT / 'build-logic/loaders/fabric-target.gradle').read_text()
        assignments = re.findall(r'^\s*runDir\s*=\s*(.*)$', script, re.M)
        self.assertEqual(len(assignments), 3)
        self.assertTrue(all(value.startswith('loomRunDirectory(') for value in assignments))
        self.assertIn('new File(ciWorldJoinRoot, ciWorldJoinClientSlot == \'2\' ? \'client-2\' : \'client\')', script)
        self.assertIn("new File(ciWorldJoinRoot, 'server')", script)
        self.assertIn('runDir = loomRunDirectory(new File(repositoryRoot, "run-gametest/${targetName}"))', script)

    def test_run_locations_and_legacy_resources_on_windows_and_posix(self):
        # Model Loom's project-relative directory resolution. No dependency
        # downloads are needed, and both path dialects are exercised on Linux.
        for path, repo in ((ntpath, r'C:\Users\Developer\Projects\BuildCraft'),
                           (posixpath, '/home/developer/Projects/BuildCraft')):
            project_dir = path.join(repo, 'builds', 'old', 'versions', '1.20.1-fabric')
            destinations = [
                ('run', 'old', '1.20.1-fabric'),
                ('run-modpack-join', 'old', '1.20.1-fabric', 'client'),
                ('run-modpack-join', 'old', '1.20.1-fabric', 'client-2'),
                ('run-modpack-join', 'old', '1.20.1-fabric', 'server'),
                ('run-gametest', '1.20.1-fabric'),
            ]
            for parts in destinations:
                with self.subTest(path=path.__name__, destination=parts):
                    directory = path.join(repo, *parts)
                    relative = path.relpath(directory, project_dir).replace('\\', '/')
                    self.assertFalse(path.isabs(relative))
                    self.assertEqual(relative, '../../../../' + '/'.join(parts))
                    self.assertEqual(path.normpath(path.join(project_dir, relative)), path.normpath(directory))
                    self.assertEqual(path.normpath(path.join(project_dir, relative + '/resources')),
                                     path.normpath(path.join(directory, 'resources')))


if __name__ == '__main__':
    unittest.main()
