#!/usr/bin/env python3
"""The game builds online play is verified on are each game's own profile's (rule P5: shared code names no game): game.tsv online_verified <version>, the
display version of one of its build rows. build.gradle carries them to the launcher (onlineVerifiedOf, Profile.onlineVerified, column 45: "<version>|<main
build ID>"), from which Nextendo.status decides whether a start may go online and which version a game needs, and Nextendo.envLines sends the build it
verified to the host (PN_ONLINE_BUILD; the host's side is test_online_build.py). No title ID or build ID is in the account's code. The status rules and the
sign-in's loopback run on the JVM (OnlineStatusJvmTest, LoopbackJvmTest); skipped without a JDK."""
import re, shutil, subprocess, tempfile, unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ONLINE = ROOT / 'android/app/src/main/java/dev/peanuts/online'
JVM = ROOT / 'android/app/src/jvmtest/java/dev/peanuts/online'
GRADLE = ROOT / 'android/app/build.gradle'
PROFILE = ROOT / 'android/app/src/main/java/dev/nxnative/android/Profile.java'
TITLE = re.compile(r'(?<![0-9A-Fa-f])0[14]00[0-9A-Fa-f]{12}(?![0-9A-Fa-f])')


def rows(tsv, key):
    return [l.split('\t') for l in tsv.read_text(encoding='utf-8').splitlines() if l.startswith(key + '\t')]


def verified():
    """{title ID: [(version, main build ID or None)]} from every profile's online_verified rows and the build rows they name"""
    out = {}
    for tsv in sorted((ROOT / 'dm/games').glob('*/game.tsv')):
        want = [v for r in rows(tsv, 'online_verified') for f in r[1:] for v in f.split()]
        builds = {r[2].strip(): re.search(r'\bmain=([0-9a-f]{32})\b', '\t'.join(r[3:])) for r in rows(tsv, 'build') if len(r) > 3}
        for v in want: out.setdefault(tsv.parent.name, []).append((v, builds[v].group(1) if builds.get(v) else None))
    return out


class Verified(unittest.TestCase):
    def test_each_names_a_build_row(self):
        v = verified()
        for tid, builds in v.items():
            tsv = ROOT / 'dm/games' / tid / 'game.tsv'
            only = [w for r in rows(tsv, 'android_builds') for f in r[1:] for w in f.split()]
            ids = {r[2].strip(): r[1].strip() for r in rows(tsv, 'build') if len(r) > 2}
            for ver, main in builds:
                self.assertTrue(main, f'{tid}: online_verified {ver} is no build row with a main build ID')
                if only: self.assertIn(ids[ver], only, f'{tid}: online_verified {ver} is not one of android_builds')

    def test_no_game_in_the_launchers_code(self):
        for f in sorted(ONLINE.glob('*.java')):
            code = re.sub(r'//[^\n]*|/\*.*?\*/', '', f.read_text(encoding='utf-8'), flags=re.S)
            self.assertNotRegex(code, TITLE, f'{f.name}: a title ID')
            self.assertNotRegex(code, r'"[0-9a-f]{32}"', f'{f.name}: a build ID')

    def test_the_column_reaches_the_launcher(self):
        g = GRADLE.read_text(encoding='utf-8')
        self.assertIn('def onlineVerifiedOf = { String game ->', g)
        row = g.split('def nxProfiles =', 1)[1].split('g -> [', 1)[1].split('].join(', 1)[0]
        fields = re.split(r',\s*(?![^()]*\))', row)
        self.assertEqual(fields[45], 'onlineVerifiedOf(g)')
        self.assertIn('p.onlineVerified = c.length > 45 ? c[45] : "";', PROFILE.read_text(encoding='utf-8'))
        self.assertIn('Upstream.get(p, "onlineVerified")', (ROOT / 'android/app/src/main/java/dev/peanuts/build/GameEnv.java').read_text(encoding='utf-8'))
        n = (ONLINE / 'Nextendo.java').read_text(encoding='utf-8')
        self.assertIn('OnlineStatus.parse(p[0], p[1], p[2])', n)
        self.assertIn('out.add("PN_ONLINE_BUILD=" + b.main);', n)


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class Jvm(unittest.TestCase):
    def run_jvm(self, main, *files):
        with tempfile.TemporaryDirectory() as d:
            c = subprocess.run(['javac', '-Xlint:all', '-Werror', '-encoding', 'UTF-8', '-d', d, *map(str, files)], capture_output=True, text=True)
            self.assertEqual(c.returncode, 0, c.stderr)
            r = subprocess.run(['java', '-cp', d, main], capture_output=True, text=True, timeout=120)
            self.assertEqual(r.returncode, 0, r.stderr + r.stdout)
            self.assertEqual(r.stdout.strip(), 'ok')

    def test_status(self):
        self.run_jvm('dev.peanuts.online.OnlineStatusJvmTest', ONLINE / 'OnlineStatus.java', JVM / 'OnlineStatusJvmTest.java')

    def test_loopback(self):
        """Only this sign-in's answer ends the wait (another path, another state or none, a silent or broken connection are skipped); closing ends it at once"""
        self.run_jvm('dev.peanuts.online.LoopbackJvmTest', ONLINE / 'Loopback.java', JVM / 'LoopbackJvmTest.java')


class SignIn(unittest.TestCase):
    """What the JVM cannot run: Nextendo's use of the loopback, the browser and the stored values (davdxpx's review of #58)"""
    src = (ONLINE / 'Nextendo.java').read_text(encoding='utf-8')

    def test_no_browser_ends_the_sign_in(self):
        self.assertRegex(self.src, r'try \{ a\.startActivity\(new Intent\(Intent\.ACTION_VIEW, url\)\); \}\s*catch \(ActivityNotFoundException e\) \{ server\.close\(NO_BROWSER\); \}')

    def test_a_new_sign_in_replaces_a_waiting_one(self):
        self.assertIn('old.close(REPLACED);', self.src)
        self.assertIn('if (REPLACED.equals(r)) { Log.i(TAG, "sign-in replaced by a new one"); return; }', self.src)

    def test_stored_values_are_decrypted_once_per_change(self):
        self.assertIn('if (hit != null && hit[0].equals(stamp)) return hit[1];', self.src)
        self.assertIn('private static volatile SecretKey secret;', self.src)


if __name__ == '__main__':
    unittest.main()
