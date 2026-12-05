"""No network: a fake bucket pair records every call. Run: python3 -m unittest tools/dev/test_copy_maps_to_production.py"""
import io
import json
import os
import sys
import tempfile
import unittest
import urllib.error
import urllib.parse
import urllib.request
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import copy_maps_to_production as cp  # noqa: E402


class FakeBucket:
    def __init__(self, name, objs=None, fail_on=None):
        self.name = name
        self.objs = dict(objs or {})  # key -> bytes
        self.calls = []
        self.fail_on = fail_on
        self.matches = {}

    def _etag(self, b):
        import hashlib
        return hashlib.md5(b).hexdigest()

    def get_bytes(self, key):
        return self.objs.get(key)

    def head(self, key):
        b = self.objs.get(key)
        return None if b is None else {"size": len(b), "etag": self._etag(b)}

    def list(self, prefix, delimiter=None):
        keys = sorted(k for k in self.objs if k.startswith(prefix))
        if delimiter:
            subs = sorted({prefix + k[len(prefix):].split(delimiter)[0] + delimiter
                           for k in keys if delimiter in k[len(prefix):]})
            return [{"key": k, "size": len(self.objs[k]), "etag": self._etag(self.objs[k])}
                    for k in keys if delimiter not in k[len(prefix):]], subs
        return [{"key": k, "size": len(self.objs[k]), "etag": self._etag(self.objs[k])} for k in keys], []

    def copy_from(self, src_bucket, key, if_match=None):
        self.calls.append(("copy", src_bucket, key))
        if if_match is not None:
            self.matches[key] = if_match
            if if_match != SRC._etag(SRC.objs[key]):
                raise OSError("412 precondition failed")
        if self.fail_on and self.fail_on in key:
            raise OSError("boom")
        self.objs[key] = SRC.objs[key]


SRC = None


def cell(z, x, y, version, extra=()):
    b = f"cells/f2/{z}/{x}/{y}/"
    d = {b + "current.json": json.dumps({"version": version}).encode(),
         b + f"{version}/manifest.json": b"{}",
         b + f"{version}/base.pmtiles": b"B" * 10,
         b + f"{version}/pois.db": b"P" * 5,
         f"status/f2/{z}-{x}-{y}.json": b"{}",
         b + "2020-01-01-s1/manifest.json": b"old"}
    for e in extra:
        d[b + f"{version}/{e}"] = b"x"
    return d


class CopyTest(unittest.TestCase):
    def setUp(self):
        global SRC
        objs = {}
        objs.update(cell(10, 1, 2, "2026-12-01-s9"))
        objs.update(cell(10, 3, 4, "2026-12-01-s9"))
        SRC = self.src = FakeBucket("src", objs)
        self.dst = FakeBucket("dst")

    def run_main(self, *args, **kw):
        out = []
        rc = cp.main(list(args), env={}, stores=(self.src, self.dst), out=out.append)
        return rc, out

    def test_fixed_buckets(self):
        self.assertEqual(cp.SOURCE_BUCKET, "onpath-maps-test")
        self.assertEqual(cp.TARGET_BUCKET, "onpath-maps-production")
        for opt in ("--bucket", "--source", "--target", "--dest"):
            with self.assertRaises(SystemExit):
                cp.main([opt, "x"], env={}, stores=(self.src, self.dst), out=lambda s: None)

    def test_dry_run_writes_nothing(self):
        rc, out = self.run_main()
        self.assertEqual(rc, 0)
        self.assertEqual(self.dst.calls, [])
        self.assertEqual(self.dst.objs, {})
        self.assertIn("would copy 8 objects", "\n".join(out))
        self.assertIn("2 complete", "\n".join(out))

    def test_write_without_confirmation_aborts(self):
        rc, out = self.run_main("--write")
        self.assertEqual(rc, 2)
        self.assertEqual(self.dst.calls, [])

    def test_confirmation_alone_is_dry_run(self):
        rc, _ = self.run_main(cp.CONFIRM_FLAG)
        self.assertEqual(rc, 0)
        self.assertEqual(self.dst.calls, [])

    def test_order_current_last_and_only_current_version(self):
        rc, _ = self.run_main("--write", cp.CONFIRM_FLAG, "--cells", self._cells("10/1/2"))
        self.assertEqual(rc, 0)
        keys = [c[2] for c in self.dst.calls]
        b = "cells/f2/10/1/2/"
        self.assertEqual(keys, [b + "2026-12-01-s9/base.pmtiles", b + "2026-12-01-s9/pois.db",
                                b + "2026-12-01-s9/manifest.json", b + "current.json"])
        self.assertTrue(all(c[1] == "onpath-maps-test" for c in self.dst.calls))
        self.assertFalse(any(k.startswith("status/") or "2020-01-01" in k for k in self.dst.objs))

    def test_error_keeps_current_json_and_continues(self):
        self.dst.fail_on = "cells/f2/10/1/2/2026-12-01-s9/pois.db"
        rc, out = self.run_main("--write", cp.CONFIRM_FLAG)
        self.assertEqual(rc, 1)
        self.assertNotIn("cells/f2/10/1/2/current.json", self.dst.objs)
        self.assertNotIn("cells/f2/10/1/2/2026-12-01-s9/manifest.json", self.dst.objs)
        self.assertIn("cells/f2/10/3/4/current.json", self.dst.objs)
        self.assertIn("10-1-2", "\n".join(out))

    def test_resume_skips_equal_objects(self):
        self.run_main("--write", cp.CONFIRM_FLAG)
        n = len(self.dst.calls)
        rc, out = self.run_main("--write", cp.CONFIRM_FLAG)
        self.assertEqual(rc, 0)
        self.assertEqual(len(self.dst.calls), n)
        self.assertIn("0 objects", "\n".join(out))

    def test_cells_file_formats_and_missing_cell_fails(self):
        self.assertEqual(cp.parse_cells("10-1-2\n# x\n\n10/3/4  # c\n"), [("10", "1", "2"), ("10", "3", "4")])
        with self.assertRaises(ValueError):
            cp.parse_cells("nonsense")
        rc, out = self.run_main("--cells", self._cells("10-9-9"))
        self.assertEqual(rc, 1)

    def test_current_changed_during_copy_is_an_error(self):
        real = self.src.get_bytes
        n = {"i": 0}

        def flip(key):
            if key.endswith("10/1/2/current.json"):
                n["i"] += 1
                if n["i"] == 2:
                    return b'{"version": "2026-12-02-s9"}'
            return real(key)
        self.src.get_bytes = flip
        rc, _ = self.run_main("--write", cp.CONFIRM_FLAG)
        self.assertEqual(rc, 1)
        self.assertNotIn("cells/f2/10/1/2/current.json", self.dst.objs)

    def test_abbreviated_confirmation_is_refused(self):
        with self.assertRaises(SystemExit):
            cp.main(["--write", "--i-am"], env={}, stores=(self.src, self.dst), out=lambda s: None)
        self.assertEqual(self.dst.calls, [])

    def test_current_json_copied_with_if_match(self):
        self.run_main("--write", cp.CONFIRM_FLAG, "--cells", self._cells("10/1/2"))
        k = "cells/f2/10/1/2/current.json"
        self.assertEqual(self.dst.matches[k], self.src._etag(self.src.objs[k]))

    def test_stale_etag_of_current_json_is_an_error(self):
        real = self.src.list

        def stale(prefix, delimiter=None):
            o, p = real(prefix, delimiter)
            return [dict(x, etag="0" * 32) if x["key"].endswith("current.json") else x for x in o], p
        self.src.list = stale
        rc, _ = self.run_main("--write", cp.CONFIRM_FLAG, "--cells", self._cells("10/1/2"))
        self.assertEqual(rc, 1)
        self.assertNotIn("cells/f2/10/1/2/current.json", self.dst.objs)

    def test_manifest_file_missing_is_an_error(self):
        k = "cells/f2/10/1/2/2026-12-01-s9/manifest.json"
        self.src.objs[k] = json.dumps({"files": [{"name": "base.pmtiles", "size": 10},
                                                 {"name": "gone.db", "size": 1}]}).encode()
        rc, out = self.run_main("--write", cp.CONFIRM_FLAG, "--cells", self._cells("10/1/2"))
        self.assertEqual(rc, 1)
        self.assertIn("gone.db", "\n".join(out))
        self.assertNotIn("cells/f2/10/1/2/current.json", self.dst.objs)

    def test_manifest_complete_is_fine(self):
        k = "cells/f2/10/1/2/2026-12-01-s9/manifest.json"
        self.src.objs[k] = json.dumps({"files": [{"name": "base.pmtiles", "size": 10}]}).encode()
        rc, _ = self.run_main("--write", cp.CONFIRM_FLAG, "--cells", self._cells("10/1/2"))
        self.assertEqual(rc, 0)

    def test_env_file_wins_and_comments(self):
        f = self._cells("")
        with open(f, "w") as fh:
            fh.write("R2_ACCESS_KEY_ID=file-key # note\nR2_X='a # b' # c\nexport R2_Y=\"q\"\n")
        env = {}
        cp.load_env_file(f, env)
        self.assertEqual(env, {"R2_ACCESS_KEY_ID": "file-key", "R2_X": "a # b", "R2_Y": "q"})
        out = []
        rc = cp.main(["--env-file", f], env={"R2_ACCESS_KEY_ID": "shell", "R2_ACCOUNT_ID": "acc"}, out=out.append)
        self.assertEqual(rc, 2)  # the shell's variables are not mixed in: R2_SECRET_ACCESS_KEY / endpoint missing
        self.assertIn("KeyError", "\n".join(out))


class ListingTest(unittest.TestCase):
    def bucket(self):
        return cp.R2Bucket("https://acc.eu.r2.cloudflarestorage.com", "onpath-maps-test", "ak", "sk")

    def page(self, key, truncated, token=None):
        ns = "http://s3.amazonaws.com/doc/2006-03-01/"
        t = f"<NextContinuationToken>{token}</NextContinuationToken>" if token else ""
        return (f'<ListBucketResult xmlns="{ns}"><IsTruncated>{"true" if truncated else "false"}</IsTruncated>{t}'
                f"<Contents><Key>{key}</Key><Size>3</Size><ETag>&quot;abc&quot;</ETag></Contents></ListBucketResult>"
                ).encode()

    def resp(self, body):
        r = mock.MagicMock()
        r.read.return_value = body
        r.__enter__.return_value = r
        return r

    def test_two_pages_with_namespace(self):
        with mock.patch("urllib.request.urlopen", side_effect=[self.resp(self.page("a/1", True, "T+/=")),
                                                              self.resp(self.page("a/2", False))]) as m:
            objs, _ = self.bucket().list("a/")
        self.assertEqual([o["key"] for o in objs], ["a/1", "a/2"])
        self.assertEqual(objs[0]["etag"], "abc")
        self.assertIn("continuation-token=T%2B%2F%3D", m.call_args_list[1][0][0].full_url)

    def test_truncated_without_token_aborts(self):
        with mock.patch("urllib.request.urlopen", return_value=self.resp(self.page("a/1", True))):
            with self.assertRaises(RuntimeError):
                self.bucket().list("a/")

    def test_query_matches_canonical_form_of_sign(self):
        q = {"list-type": "2", "prefix": "cells/f2/10/", "delimiter": "/"}
        url = self.bucket().list_url(q)
        self.assertNotIn("/", url.split("?", 1)[1])
        self.assertIn("prefix=cells%2Ff2%2F10%2F", url)
        canon = "&".join(f"{urllib.parse.quote(k, safe='~')}={urllib.parse.quote(v, safe='~')}"
                         for k, v in sorted(urllib.parse.parse_qsl(url.split("?", 1)[1], keep_blank_values=True)))
        self.assertEqual(sorted(canon.split("&")), sorted(url.split("?", 1)[1].split("&")))

    def test_retry_only_on_5xx_429_and_network(self):
        def err(code):
            return urllib.error.HTTPError("u", code, "m", {}, io.BytesIO(b""))
        with mock.patch("time.sleep"):
            with mock.patch("urllib.request.urlopen", side_effect=[err(503), err(429), "ok"]) as m:
                self.assertEqual(cp.open_retry("req", 1), "ok")
                self.assertEqual(m.call_count, 3)
            with mock.patch("urllib.request.urlopen", side_effect=[urllib.error.URLError("x"), "ok"]):
                self.assertEqual(cp.open_retry("req", 1), "ok")
            with mock.patch("urllib.request.urlopen", side_effect=[err(403), "ok"]) as m:
                with self.assertRaises(urllib.error.HTTPError):
                    cp.open_retry("req", 1)
                self.assertEqual(m.call_count, 1)
            with mock.patch("urllib.request.urlopen", side_effect=[err(412), "ok"]) as m:
                with self.assertRaises(urllib.error.HTTPError):
                    cp.open_retry("req", 1)
                self.assertEqual(m.call_count, 1)


def _cells(self, line):
    f = tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False)
    f.write(line + "\n")
    f.close()
    self.addCleanup(os.unlink, f.name)
    return f.name


CopyTest._cells = _cells


if __name__ == "__main__":
    unittest.main()
