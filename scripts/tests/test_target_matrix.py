"""Registry-driven build plans: coverage, validation, ordered publication and docs."""
from __future__ import annotations

import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'scripts'))
import target_matrix as matrix
from source_config import read_properties, TARGETS_PROPERTIES


def fixture() -> dict[str, str]:
    props = {"targets": "1.20.1-forge,1.20.1-fabric,1.21.11-neoforge,26.2-fabric,26.3-fabric",
             "publication.loader_order": "forge,neoforge,fabric", "publication.target_delay_seconds": "60",
             "publication.wave_delay_seconds": "300",
             "publication.quilt_compatible_targets": "1.20.1-fabric,26.3-fabric"}
    for target, generation, java, status, priority in (
        ("1.20.1-forge", "old", "17", "primary", "Core"),
        ("1.20.1-fabric", "old", "17", "experimental", "Medium"),
        ("1.21.11-neoforge", "1.21.X", "21", "supported", "Low"),
        ("26.2-fabric", "26.X", "25", "supported", "Low"),
        ("26.3-fabric", "26.X", "25", "supported", "High"),
    ):
        mc, loader = target.rsplit('-', 1)
        for k, v in {"build.generation": generation, "java.version": java, "source.platform": loader,
                     "deps.minecraft": mc, "support.status": status, "support.priority": priority}.items():
            props[f"target.{target}.{k}"] = v
    props["target.1.20.1-forge.ci.compat.profiles"] = "forestry"
    props["target.1.20.1-forge.deps.forestry"] = "group:artifact:version"
    return props


class TargetMatrixTests(unittest.TestCase):
    def setUp(self):
        self.props = fixture()
        self.targets = matrix.parse_targets(self.props, {"old", "1.21.X", "26.X"})

    def test_all_plans_cover_every_target_including_experimental(self):
        matrix.validate_plans(self.targets, self.props)
        expected = {t.id for t in self.targets}
        self.assertEqual({r['target'] for r in matrix.ci_matrix(self.targets, self.props)['include']}, expected)
        self.assertEqual({t for r in matrix.build_matrix(self.targets)['include'] for t in r['targets'].split(',')}, expected)
        self.assertEqual({r['target'] for r in matrix.publication_matrix(self.targets, self.props)['include']}, expected)
        self.assertIn({'target': '1.20.1-fabric', 'generation': 'old', 'java': '17', 'emi': False, 'rei': False}, matrix.ci_matrix(self.targets, self.props)['include'])
        self.assertEqual(matrix.compatibility_matrix(self.targets)['include'], [
            {'target': '1.20.1-forge', 'generation': 'old', 'java': '17', 'profile': 'forestry'}])

    def test_client_viewers_require_an_enabled_runtime_and_a_dependency(self):
        self.props.update({
            "target.1.20.1-fabric.deps.rei": "group:rei:version",
            "target.1.20.1-fabric.deps.emi": "group:emi:version",
            "target.1.21.11-neoforge.deps.rei": "group:rei:version",
            "target.26.3-fabric.deps.emi": "group:emi:version",
            "target.26.3-fabric.deps.rei": "group:rei:version",
            "target.26.3-fabric.compat.rei.runtime.enabled": "false",
        })
        rows = matrix.ci_matrix(self.targets, self.props)["include"]
        self.assertEqual([(r["target"], r["emi"], r["rei"]) for r in rows], [
            ("1.20.1-forge", False, False),
            ("1.20.1-fabric", True, True),
            ("1.21.11-neoforge", False, True),
            ("26.2-fabric", False, False),
            ("26.3-fabric", True, False),
        ])
        self.props["target.26.3-fabric.compat.rei.runtime.enabled"] = "treu"
        with self.assertRaises(ValueError):
            matrix.ci_matrix(self.targets, self.props)

    def test_1_21_1_fabric_gets_both_regression_launches(self):
        props = read_properties(TARGETS_PROPERTIES)
        rows = matrix.ci_matrix(matrix.load_targets(), props)["include"]
        by_id = {row["target"]: row for row in rows}
        self.assertTrue(by_id["1.21.1-fabric"]["rei"])
        self.assertTrue(by_id["1.21.1-fabric"]["emi"])
        self.assertFalse(by_id["26.4.1-fabric"]["emi"])
        self.assertFalse(by_id["26.4.1-fabric"]["rei"])
        self.assertFalse(by_id["1.21.11-neoforge"]["emi"])

    def test_viewer_launches_share_main_target_job_and_do_not_repeat_setup(self):
        workflow = (ROOT / ".github/workflows/ci.yml").read_text(encoding="utf-8")
        self.assertNotIn("\n  recipe-viewer-client:\n", workflow)
        lane = workflow.split("\n  build-test-server:\n", 1)[1].split("\n  Compatibility:\n", 1)[0]
        self.assertIn("fromJSON(needs.validate.outputs.ci_matrix)", lane)
        self.assertEqual(lane.count("run: bash scripts/ci-client-smoke.sh"), 2)
        self.assertEqual(lane.count("gradle/actions/setup-gradle@"), 1)
        self.assertEqual(lane.count("apt-get update"), 1)
        self.assertIn("xvfb xauth xdotool", lane)
        self.assertLess(lane.index("Upload verified production JAR"), lane.index("CLIENT_RUNTIME_PROFILE: emi"))
        self.assertLess(lane.index("Upload build products and diagnostics"), lane.index("CLIENT_RUNTIME_PROFILE: emi"))
        self.assertLess(lane.index("CLIENT_RUNTIME_PROFILE: emi"), lane.index("CLIENT_RUNTIME_PROFILE: rei"))
        self.assertIn("if: matrix.emi", lane)
        self.assertIn("!cancelled() && steps.verified_production.outcome == 'success' "
                      "&& steps.build_diagnostics.outcome == 'success' && matrix.rei", lane)
        self.assertNotIn("continue-on-error", lane)
        self.assertIn("run-client-smoke/", lane)

    def test_publication_is_sequential_sorted_and_has_loader_specific_dependencies(self):
        action = matrix.publication_action(self.targets, self.props)
        self.assertEqual(action['runs']['using'], 'composite')
        steps = action['runs']['steps']
        uploads = [s for s in steps if 'uses' in s]
        self.assertEqual([s['name'] for s in uploads], [
            'Publish 1.20.1-forge', 'Publish 1.21.11-neoforge',
            'Publish 1.20.1-fabric', 'Publish 26.2-fabric', 'Publish 26.3-fabric'])
        self.assertEqual([s['run'] for s in steps if 'run' in s], ['sleep 300', 'sleep 300', 'sleep 60', 'sleep 60'])
        for s in uploads:
            config = s['with']
            if 'fabric' in config['loaders'].splitlines():
                self.assertEqual(config['modrinth-dependencies'], 'fabric-api(required)')
                self.assertEqual(config['curseforge-dependencies'], '306612(required)')
            else:
                self.assertNotIn('fabric-api', config['modrinth-dependencies'])
                self.assertNotIn('306612', config['curseforge-dependencies'])
            self.assertEqual(config['github-token'], '${{ inputs.github_token }}')
            self.assertIn('${{ inputs.tag }}', config['files'])
        self.assertNotIn('secrets.', json.dumps(action))

    def test_quilt_is_an_explicit_publication_alias_not_a_build_target(self):
        def uploads(props):
            action = matrix.publication_action(self.targets, props)
            return {s['name']: s['with'] for s in action['runs']['steps'] if 'uses' in s}

        marked = uploads(self.props)
        self.assertEqual({name: config['loaders'] for name, config in marked.items()}, {
            'Publish 1.20.1-fabric': 'fabric\nquilt',
            'Publish 26.2-fabric': 'fabric',
            'Publish 26.3-fabric': 'fabric\nquilt',
            'Publish 1.20.1-forge': 'forge',
            'Publish 1.21.11-neoforge': 'neoforge'})
        unmarked = uploads({**self.props, 'publication.quilt_compatible_targets': ''})
        self.assertEqual(marked.keys(), unmarked.keys())
        for name, config in marked.items():
            self.assertEqual({k: v for k, v in config.items() if k != 'loaders'},
                             {k: v for k, v in unmarked[name].items() if k != 'loaders'})
        self.assertEqual(set(matrix.quilt_publication_targets(self.targets, {})), set())
        for invalid in ('1.20.1-forge', '26.4-fabric', '26.3-fabric,26.3-fabric', '26.3-fabric,'):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                matrix.publication_action(self.targets, {**self.props, 'publication.quilt_compatible_targets': invalid})

    def test_new_target_appears_in_all_generated_plans_without_workflow_edits(self):
        self.props['targets'] += ',26.4-fabric'
        self.props.update({f'target.26.4-fabric.{k}': v for k, v in {
            'build.generation': '26.X', 'java.version': '25', 'source.platform': 'fabric',
            'deps.minecraft': '26.4', 'support.status': 'experimental', 'support.priority': 'Low'}.items()})
        targets = matrix.parse_targets(self.props)
        matrix.validate_plans(targets, self.props)
        self.assertEqual(len(matrix.ci_matrix(targets)['include']), 6)
        self.assertIn('26.4-fabric', matrix.build_matrix(targets)['include'][-1]['targets'])
        uploads = {s['name']: s['with'] for s in matrix.publication_action(targets, self.props)['runs']['steps'] if 'uses' in s}
        self.assertEqual(uploads['Publish 26.4-fabric']['loaders'], 'fabric')
        self.assertIn('| 26.4 |', matrix.readme_section(targets))

    def test_bad_metadata_fails_closed(self):
        for key, value in (
            ('targets', self.props['targets'] + ',1.20.1-fabric'),
            ('target.1.20.1-fabric.java.version', 'not-java'),
            ('target.1.20.1-fabric.source.platform', 'forge'),
            ('target.1.20.1-fabric.support.status', 'planned'),
            ('target.1.20.1-fabric.ci.runtime.enabled', 'false'),
            ('target.1.20.1-forge.compat.forestry.enabled', 'false'),
            ('target.1.20.1-forge.ci.compat.profiles', 'forestry,forestry'),
            ('target.1.20.1-fabric.build.generation', 'unknown'),
            ('target.99.0-fabric.java.version', '25'),
        ):
            with self.subTest(key=key), self.assertRaises(ValueError):
                matrix.parse_targets({**self.props, key: value}, {'old', '1.21.X', '26.X'})
        with self.assertRaises(ValueError):
            matrix.publication_matrix(self.targets, {**self.props, 'publication.loader_order': 'fabric,forge,forge'})
        with self.assertRaises(ValueError):
            matrix.publication_action(self.targets, {**self.props, 'publication.target_delay_seconds': '-1'})

    def test_readme_regeneration_and_lock_coverage(self):
        text = f'before\n{matrix.README_START}\nstale\n{matrix.README_END}\nafter\n'
        updated = matrix.sync_readme(text, self.targets)
        self.assertEqual(updated, matrix.sync_readme(updated, self.targets))
        self.assertIn('Experimental (Medium)', updated)
        self.assertTrue(updated.startswith('before\n'))
        self.assertTrue(updated.endswith('\nafter\n'))
        lock = {'schema': 2, 'targets': {t.id: {'generation': t.generation} for t in self.targets}}
        matrix.validate_lock(self.targets, lock)
        del lock['targets']['1.20.1-fabric']
        with self.assertRaises(ValueError):
            matrix.validate_lock(self.targets, lock)

    def test_abi_baseline_must_cover_all_targets(self):
        expected = {t.id for t in self.targets}
        direct = expected - {'1.20.1-fabric'}
        baseline = {'sha256': {t: 'a' * 64 for t in direct}, 'asset_ids': {t: i for i,t in enumerate(direct)},
                    'first_release_reference': {'1.20.1-fabric': '1.20.1-forge'}}
        matrix.validate_baseline_coverage(self.targets, baseline)
        for bad in ({**baseline, 'first_release_reference': {}},
                    {**baseline, 'first_release_reference': {'1.20.1-fabric': 'not-configured'}}):
            with self.assertRaises(ValueError):
                matrix.validate_baseline_coverage(self.targets, bad)

    def test_outputs_are_single_line_github_matrix_json(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / 'outputs'
            matrix.write_outputs(self.targets, self.props, path)
            outputs = {key: json.loads(value) for key, value in (line.split('=', 1) for line in path.read_text().splitlines())}
            self.assertEqual(outputs['ci_matrix'], matrix.ci_matrix(self.targets, self.props))
            self.assertEqual(outputs['build_matrix'], matrix.build_matrix(self.targets))
            self.assertTrue(outputs['has_compatibility'])
            self.assertNotIn('has_client_viewers', outputs)
            self.assertNotIn('client_viewer_matrix', outputs)
            self.assertEqual(outputs['publication_matrix'], matrix.publication_matrix(self.targets, self.props))

    def test_repository_validation_does_not_depend_on_readme(self):
        targets = matrix.load_targets()
        props = read_properties(TARGETS_PROPERTIES)
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / 'build-config').mkdir()
            for filename in ('api-v2-abi-baseline.json', 'modpack-world-join-lock.json'):
                relative = Path('build-config') / filename
                (root / relative).write_bytes((ROOT / relative).read_bytes())
            with patch.object(matrix, 'ROOT', root):
                # Build and release validation must work without documentation.
                matrix.check_repository(targets, props)
                readme = root / 'README.md'
                for text in (
                    '# Manually maintained README\n',
                    f'{matrix.README_START}\n| 26.4 | — | Planned | Planned |\n{matrix.README_END}\n',
                ):
                    with self.subTest(readme=text):
                        readme.write_text(text, encoding='utf-8')
                        matrix.check_repository(targets, props)
                        self.assertEqual(readme.read_text(encoding='utf-8'), text)

    def test_repository_has_no_stale_matrix(self):
        targets = matrix.load_targets()
        props = read_properties(TARGETS_PROPERTIES)
        self.assertEqual(props['publication.loader_order'], 'forge,neoforge,fabric')
        matrix.check_repository(targets, props)
        ci = (ROOT / '.github/workflows/ci.yml').read_text(encoding='utf-8')
        publish = (ROOT / '.github/workflows/publish.yml').read_text(encoding='utf-8')
        self.assertIn('matrix: ${{ fromJSON(needs.validate.outputs.ci_matrix) }}', ci)
        self.assertIn('matrix: ${{ fromJSON(needs.validate.outputs.compatibility_matrix) }}', ci)
        self.assertIn('matrix: ${{ fromJSON(needs.metadata.outputs.build_matrix) }}', publish)
        self.assertIn('uses: ./build/generated-publish-action', publish)
        self.assertNotIn('Validate publication targets', publish)
        self.assertIn('1.20.1-fabric', {r['target'] for r in matrix.ci_matrix(targets)['include']})


if __name__ == '__main__':
    unittest.main()
