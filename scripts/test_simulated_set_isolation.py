"""Check both sides of the sample's build boundary; not a device test."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
FIXTURE = ROOT / 'tools/simulated-set'
COMMON = FIXTURE / 'shared/src/commonMain/kotlin'


class SimulatedSetIsolation(unittest.TestCase):
    def test_fixture_imports(self):
        sources = list(COMMON.rglob('*.kt'))
        self.assertTrue(sources)
        for source in sources:
            code = source.read_text()
            allowed = ('kotlin.math.',) if 'domain' in source.parts else (
                'androidx.compose.', 'kotlin.math.', 'kotlinx.coroutines.flow.',
                'com.devil.phoenixproject.domain.powerloss.',
            )
            with self.subTest(source=source.name):
                for name in re.findall(r'^import (\S+)', code, re.M):
                    self.assertTrue(name.startswith(allowed), name)
                body = re.sub(r'^(?:import|package) .+$', '', code, flags=re.M)
                self.assertNotRegex(body, r'\b(?:com\.devil|java\.|platform\.|org\.koin|io\.ktor|kotlinx\.io|rememberSaveable|SavedStateHandle|LocalContext)')

    def test_separate_build(self):
        self.assertNotIn('simulated-set', (ROOT / 'settings.gradle.kts').read_text())
        for build in FIXTURE.rglob('*.gradle.kts'):
            if 'build' not in build.parts:
                self.assertNotRegex(build.read_text(), r'includeBuild|projectDir\s*=|srcDir\s*\(')
        manifest = (FIXTURE / 'androidApp/src/main/AndroidManifest.xml').read_text()
        self.assertNotIn('uses-permission', manifest)

    def test_no_application_source_references_the_preview(self):
        for module in ('shared/src', 'androidApp/src', 'iosApp'):
            for source in (ROOT / module).rglob('*'):
                if source.suffix not in {'.kt', '.swift', '.xml', '.plist', '.kts', '.m'} or 'build' in source.parts:
                    continue
                with self.subTest(source=source.relative_to(ROOT)):
                    self.assertNotRegex(source.read_text(), r'(?i)simulated[_ /-]*set|power[_ /-]*loss[_ /-]*preview|org\.example\.simulatedset')


if __name__ == '__main__':
    unittest.main()
