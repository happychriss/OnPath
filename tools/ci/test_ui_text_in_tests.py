import tempfile
import unittest
from pathlib import Path

import ui_text_in_tests as u

PIECES = {'Set as destination': 'plan_set_goal', 'Map for your area': 'maps_here_title'}


class UiTextInTests(unittest.TestCase):
    def scan(self, code, suffix='.kt'):
        with tempfile.TemporaryDirectory(dir=u.ROOT) as d:
            f = Path(d) / ('T' + suffix)
            f.write_text(code, encoding='utf-8')
            return [(h[1], h[3]) for h in u.hits([f], PIECES)]

    def test_a_text_in_a_literal_is_found(self):
        self.assertEqual([(2, 'Set as destination')], self.scan('val x = 1\nassertEquals("Set as destination", row)\n'))

    def test_comments_do_not_count(self):
        code = '// "Set as destination" in a line comment\n/* "Map for your area"\n spans lines */\nval k = 1\n'
        self.assertEqual([], self.scan(code))

    def test_a_comment_sign_inside_a_literal_is_text(self):
        self.assertEqual([(1, 'Map for your area')], self.scan("check(t === 'https://x // Map for your area')\n", '.mjs'))

    def test_template_literals_count(self):
        self.assertEqual([(1, 'Set as destination')], self.scan('check(ok, `the row ${x} Set as destination`)\n', '.mjs'))

    def test_the_baseline_lets_old_ones_stay_and_stops_one_more(self):
        found = [('a.kt', 3, 'k', 'Set as destination'), ('a.kt', 9, 'k', 'Set as destination'), ('b.kt', 1, 'k', 'Set as destination')]
        base = {('a.kt', 'Set as destination'): 1}
        self.assertEqual([found[1], found[2]], u.over_baseline(found, base))

    def test_the_baseline_reads_what_it_writes(self):
        found = [('a.kt', 3, 'k', 'Set as destination'), ('a.kt', 9, 'k', 'Set as destination')]
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / 'b.tsv'
            u.write_baseline(found, p)
            self.assertEqual({('a.kt', 'Set as destination'): 2}, dict(u.read_baseline(p)))

    def test_pieces_come_between_placeholders(self):
        p = u.ui_pieces()
        self.assertTrue(all(len(k) >= u.MIN_LEN and '%1$' not in k for k in p))


if __name__ == '__main__':
    unittest.main()
