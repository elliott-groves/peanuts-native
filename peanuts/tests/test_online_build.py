#!/usr/bin/env python3
"""Online play goes on only for the build the launcher verified: pn_net.c's same_build compares main as the host mapped it with PN_ONLINE_BUILD, the
main build ID the launcher sends from the game's profile (game.tsv online_verified). The host names no game itself (rule P5): no title ID and no build ID
in dm/peanuts/net's code. The C part compiles the production same_build; skipped without a C compiler."""
import os, re, shutil, subprocess, tempfile, unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
NET = ROOT / 'dm/peanuts/net/pn_net.c'


def function(src, name):
    start = src.index(f'static int {name}(')
    body = src.index('{', start)
    depth, i = 0, body
    while True:
        depth += {'{': 1, '}': -1}.get(src[i], 0)
        if depth == 0: return src[start:i + 1]
        i += 1


class OnlineBuild(unittest.TestCase):
    def test_no_game_in_the_host(self):
        for f in sorted((ROOT / 'dm/peanuts/net').glob('*.[ch]')):
            code = re.sub(r'//[^\n]*|/\*.*?\*/', '', f.read_text(encoding='utf-8'), flags=re.S)
            self.assertNotRegex(code, r'(?<![0-9A-Fa-f])0[14]00[0-9A-Fa-f]{12}(?![0-9A-Fa-f])', f'{f.name}: a title ID')
            self.assertNotRegex(code, r'"[0-9a-f]{32}"', f'{f.name}: a build ID')

    def test_the_switch_reads_the_launchers_build(self):
        src = NET.read_text(encoding='utf-8')
        self.assertIn('getenv("PN_ONLINE_BUILD")', src)
        self.assertIn('same_build(build, want_build)', src)

    @unittest.skipUnless(shutil.which('cc'), 'no C compiler')
    def test_same_build(self):
        cases = [   # main as the host has it, PN_ONLINE_BUILD, the answer
            ('158c0c7399aabd7bf83795c2ef3484c7', '158c0c7399aabd7bf83795c2ef3484c7', 1),
            ('158c0c7399aabd7bf83795c2ef3484c7', '158C0C7399AABD7BF83795C2EF3484C7', 1),   # any case
            ('158c0c7399aabd7bf83795c2ef3484c7', '158c0c7399aabd7b', 1),                   # 16 bytes of it
            ('158c0c7399aabd7b', '158c0c7399aabd7bf83795c2ef3484c7', 1),
            ('158c0c7399aabd7bf83795c2ef3484c7', '158c0c7399aabd7bf83795c2ef3484c7' + '0' * 32, 1),   # the 64-digit form
            ('2c336a9bcf79c3040ce506cdd391b578', '158c0c7399aabd7bf83795c2ef3484c7', 0),   # another build
            ('158c0c7399aabd7bf83795c2ef3484c7', '', 0),
            ('158c0c7399aabd7bf83795c2ef3484c7', '158c0c', 0),                             # too short to name a build
            ('158c0c7399aabd7bf83795c2ef3484c7', '158c0c7399aabd7bf83795c2ef3484cz', 0),   # not hex
            ('', '158c0c7399aabd7bf83795c2ef3484c7', 0),                                   # main not known
        ]
        calls = '\n'.join(f'    printf("%d\\n", same_build("{m}", "{w}"));' for m, w, _ in cases) + '\n    printf("%d\\n", same_build("158c0c7399aabd7b", NULL));'
        prog = '#include <stdio.h>\n#include <string.h>\n#include <strings.h>\n' + function(NET.read_text(encoding='utf-8'), 'same_build') + '\nint main(void) {\n' + calls + '\n    return 0;\n}\n'
        with tempfile.TemporaryDirectory() as td:
            src, exe = Path(td) / 'same_build.c', Path(td) / 'same_build'
            src.write_text(prog)
            c = subprocess.run(['cc', '-std=c11', '-Wall', '-Werror', '-o', str(exe), str(src)], capture_output=True, text=True)
            self.assertEqual(c.returncode, 0, c.stderr)
            out = subprocess.run([str(exe)], capture_output=True, text=True).stdout.split()
        self.assertEqual(out, [str(want) for _, _, want in cases] + ['0'])


if __name__ == '__main__':
    unittest.main()
