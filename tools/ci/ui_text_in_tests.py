#!/usr/bin/env python3
"""Red when a test file holds a UI text word for word (owner, docs/team/testing.md „Rules that always hold“).

Tests check behaviour and read every UI text through its key – the app's Txt.s / Res.string, the planner's t() /
Strings. A text written out in a test breaks with every wording change (one EN review turned 50 % into
50%) and hides whether the test meant the text or the behaviour.

What counts: a piece of a text from strings/…/values*/ or web/strings/values*/ (split at its placeholders) of at least
MIN_LEN characters with at least two words, found inside a string literal of a test file, outside comments.
The texts written out before the check came stand in BASELINE (file, piece, count) and are cleaned up area by area: a
file may hold a piece at most as often as the baseline says; a new one, or one more, is red. --update writes the
baseline anew (only ever smaller: a cleanup; a growing baseline needs the captain's word).
Usage: ui_text_in_tests.py [--list | --update]   (every test file in the repo, from git ls-files)
"""
import html
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

MIN_LEN = 12
ROOT = Path(subprocess.run(['git', 'rev-parse', '--show-toplevel'], capture_output=True, text=True, check=True).stdout.strip())
BASELINE = ROOT / 'tools/ci/ui_text_baseline.tsv'
STRING_DIRS = ['strings/src/commonMain/composeResources', 'web/strings']
TEST_GLOBS = ['*/src/test/**/*.kt', '*/src/androidTest/**/*.kt', 'web/*/src/*Test*/**/*.kt', 'web/app/test/*.mjs',
              'web/host/test/*.js', 'tools/test/**/*.mjs']
PLACEHOLDER = re.compile(r'%\d+\$[sd]|%[sd]|\\n|%%')


def ui_pieces():
    """{piece: key} – every text's pieces between placeholders, unescaped as the user sees them."""
    out = {}
    for d in STRING_DIRS:
        for f in sorted((ROOT / d).glob('values*/*.xml')):
            x = f.read_text(encoding='utf-8')
            for m in re.finditer(r'<(string|item)\b([^>]*)>(.*?)</\1>', x, re.S):
                name = re.search(r'name="([^"]+)"', m.group(2))
                key = name.group(1) if name else f.name
                if 'translatable="false"' in m.group(2):
                    continue
                t = html.unescape(m.group(3)).replace("\\'", "'").replace('\\"', '"').replace(' ', ' ')
                for p in PLACEHOLDER.split(t):
                    p = p.strip(' .,:;–-·()')
                    if len(p) >= MIN_LEN and len(p.split()) >= 2:
                        out.setdefault(p, key)
    return out


def strip_comments(src: str) -> str:
    """The code with comments blanked (line and block, both languages) – string literals kept, line numbers kept."""
    out, i, n = [], 0, len(src)
    quote = None
    while i < n:
        c = src[i]
        if quote:
            out.append(c)
            if c == '\\' and i + 1 < n:
                out.append(src[i + 1]); i += 2; continue
            if src.startswith(quote, i):
                out.append(src[i + 1:i + len(quote)]); i += len(quote); quote = None; continue
            i += 1; continue
        if src.startswith('"""', i):
            quote = '"""'; out.append('"""'); i += 3; continue
        if c in '"\'`':
            quote = c; out.append(c); i += 1; continue
        if src.startswith('//', i):
            j = src.find('\n', i); j = n if j < 0 else j
            out.append(' ' * (j - i)); i = j; continue
        if src.startswith('/*', i):
            j = src.find('*/', i + 2); j = n if j < 0 else j + 2
            out.append(''.join('\n' if ch == '\n' else ' ' for ch in src[i:j])); i = j; continue
        out.append(c); i += 1
    return ''.join(out)


LITERAL = re.compile(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\'|`(?:\\.|[^`\\])*`')


def test_files():
    r = subprocess.run(['git', 'ls-files', '--', *TEST_GLOBS], cwd=ROOT, capture_output=True, text=True, check=True)
    return [ROOT / f for f in r.stdout.split() if f]


def hits(files, pieces):
    found = []
    for f in files:
        try:
            code = strip_comments(f.read_text(encoding='utf-8'))
        except (OSError, UnicodeDecodeError):
            continue  # expected: a file gone or binary – no test text in it
        for m in LITERAL.finditer(code):
            lit = m.group(0)
            for p, key in pieces.items():
                if p in lit:
                    line = code.count('\n', 0, m.start()) + 1
                    found.append((str(f.relative_to(ROOT)), line, key, p))
    return found


def read_baseline(path=None):
    path = path or BASELINE
    out = Counter()
    if path.exists():
        for line in path.read_text(encoding='utf-8').splitlines():
            if line and not line.startswith('#'):
                f, piece, n = line.split('\t')
                out[(f, piece)] = int(n)
    return out


def write_baseline(found, path=None):
    path = path or BASELINE
    c = Counter((f, p) for f, _, _, p in found)
    lines = ['# UI texts written out in tests before the check (tools/ci/ui_text_in_tests.py) – file, piece, how often.',
             '# Only ever shrinks: read the text by its key, then --update.']
    lines += [f'{f}\t{p}\t{n}' for (f, p), n in sorted(c.items())]
    path.write_text('\n'.join(lines) + '\n', encoding='utf-8')


def over_baseline(found, base):
    """The hits beyond the baseline: of each (file, piece) the ones past its count."""
    seen = Counter()
    over = []
    for h in found:
        k = (h[0], h[3])
        seen[k] += 1
        if seen[k] > base.get(k, 0):
            over.append(h)
    return over


def main(argv):
    found = hits(test_files(), ui_pieces())
    if '--update' in argv:
        write_baseline(found)
        print(f'ui_text_in_tests: baseline written ({len(found)} written-out texts left)')
        return 0
    show = found if '--list' in argv else over_baseline(found, read_baseline())
    for f, line, key, p in show:
        print(f'{f}:{line}: UI text of {key} written out: „{p}“ – read it by its key (app Txt.s / Res.string, planner t() / Strings)')
    if '--list' in argv:
        return 0
    if show:
        print(f'ui_text_in_tests: {len(show)} UI text(s) written out in tests (docs/team/testing.md, rules that always hold)')
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
