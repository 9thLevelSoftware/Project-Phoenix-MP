"""Source guard for the disconnected preview. Not a substitute for device probes."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "shared/src"
PKG = "com.devil.phoenixproject."


class SimulatedSetIsolation(unittest.TestCase):
    def test_preview_accepts_only_presentation_pure_fixture_and_host_state_types(self):
        allowed = {
            PKG + 'domain.model.ConnectionState', PKG + 'domain.model.WorkoutState',
            PKG + 'domain.model.RoutineFlowState', PKG + 'domain.powerloss.PreviewRep',
            PKG + 'domain.powerloss.PreviewScenario', PKG + 'domain.powerloss.SimulatedSet',
            PKG + 'presentation.components.BackHandler', PKG + 'presentation.manager.MachineTeardownState',
        }
        safe_prefixes = ('androidx.compose.', 'androidx.lifecycle.', 'kotlin.math.', 'kotlinx.coroutines.flow.')
        sources = list(SRC.glob('*Main/kotlin/**/presentation/preview/*.kt'))
        self.assertTrue(sources)
        for source in sources:
            with self.subTest(source=source.name):
                code = source.read_text()
                for name in re.findall(r'^import (\S+)', code, re.M):
                    self.assertTrue(name in allowed or name.startswith(safe_prefixes), name)
                body = re.sub(r'^(?:import|package) .+$', '', code, flags=re.M)
                self.assertNotRegex(body, r'\b(?:com\.devil|java\.io|java\.net|platform\.|org\.koin|io\.ktor|kotlinx\.io)')
                self.assertNotRegex(code, r'\b(?:rememberSaveable|SavedStateHandle|LocalContext|LocalPlatformContext)\b')

    def test_fixture_has_no_platform_or_application_dependencies(self):
        sources = list(SRC.glob('*Main/kotlin/**/domain/powerloss/*.kt'))
        self.assertTrue(sources)
        for source in sources:
            code = source.read_text()
            with self.subTest(source=source.name):
                for name in re.findall(r'^import (\S+)', code, re.M):
                    self.assertTrue(name.startswith('kotlin.math.'), name)
                body = re.sub(r'^(?:import|package) .+$', '', code, flags=re.M)
                self.assertNotRegex(body, r'\b(?:com\.devil|java\.|platform\.|org\.koin|io\.ktor|kotlinx\.|kotlin\.io\.)')

    def test_only_internal_home_references_the_preview(self):
        references = []
        for source in SRC.glob('*Main/kotlin/**/*.kt'):
            if 'presentation/preview/' in source.as_posix():
                continue
            code = source.read_text()
            if re.search(r'presentation\.preview\b|\bSimulatedSetScreen\b|\brememberSimulatedSetHost\b', code):
                references.append(source.relative_to(SRC).as_posix())
        self.assertEqual(references, ['phoneMain/kotlin/com/devil/phoenixproject/presentation/screen/HomeScreen.kt'])
        home = (SRC / references[0]).read_text()
        self.assertRegex(home, r'if\s*\(DeviceInfo\.isDebugBuild\)\s*\{\s*rememberSimulatedSetHost\(')
        # No independent NavHost destination or externally addressable alias.
        for source in SRC.glob('*Main/kotlin/**/navigation/**/*.kt'):
            self.assertNotRegex(source.read_text(), r'(?i)simulated[_ /-]*set|power[_ /-]*loss[_ /-]*preview')


if __name__ == '__main__':
    unittest.main()
