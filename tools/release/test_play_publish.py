"""play_publish.py against a fake Play API: the order of the edit calls, dry run = validate + delete (never commit),
idempotent upload / promote, a real RS256 signature through openssl, and no key text in the output."""
import base64, contextlib, io, json, os, subprocess, sys, tempfile, unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import play_publish as pp  # noqa: E402

PKG = "com.onpath.app"


class FakeResp(io.BytesIO):
    def __enter__(self):
        return self

    def __exit__(self, *a):
        return False


class FakePlay:
    """Records (method, path) and answers like the Play API for one app."""

    def __init__(self, bundles=(), tracks=None):
        self.calls, self.bundles = [], list(bundles)
        self.tracks = tracks or {"internal": [], "alpha": []}
        self.uploaded_code = 1823

    def __call__(self, req, timeout=0):
        method, url = req.get_method(), req.full_url
        path = url.split("?")[0].replace(f"{pp.API}/{PKG}", "").replace(f"{pp.UPLOAD_API}/{PKG}", "UP")
        self.calls.append((method, path))
        body = json.loads(req.data) if req.data and req.get_header("Content-type") == "application/json" else None
        if "oauth2" in url:
            return FakeResp(json.dumps({"access_token": "tok"}).encode())
        if (method, path) == ("POST", "/edits"):
            return FakeResp(b'{"id": "e1"}')
        if path == "/edits/e1/bundles" and method == "GET":
            return FakeResp(json.dumps({"bundles": [{"versionCode": c} for c in self.bundles]}).encode())
        if path == "UP/edits/e1/bundles":
            return FakeResp(json.dumps({"versionCode": self.uploaded_code}).encode())
        if path == "/edits/e1/tracks":
            return FakeResp(json.dumps({"tracks": [{"track": t, "releases": r} for t, r in self.tracks.items()]}).encode())
        if path.startswith("/edits/e1/tracks/"):
            name = path.rsplit("/", 1)[1]
            if method == "PUT":
                self.tracks[name] = body["releases"]
            return FakeResp(json.dumps({"track": name, "releases": self.tracks.get(name, [])}).encode())
        return FakeResp(b"{}")

    def edit_calls(self):
        return [(m, p) for m, p in self.calls if "oauth2" not in p]


SA = {"client_email": "play@x.iam.gserviceaccount.com", "private_key": "KEY", "token_uri": "https://oauth2.googleapis.com/token"}


def run(argv, play):
    out = io.StringIO()
    os.environ["PLAY_SERVICE_ACCOUNT_JSON"] = json.dumps(SA)
    with contextlib.redirect_stdout(out):
        rc = pp.main(argv, http=pp.Http(opener=play), signer=lambda key, data: b"sig")
    return rc, out.getvalue()


class PlayPublishTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.aab = Path(self.tmp.name, "a.aab")
        self.aab.write_bytes(b"PK fake")

    def tearDown(self):
        self.tmp.cleanup()
        os.environ.pop("PLAY_SERVICE_ACCOUNT_JSON", None)

    def test_upload_commits_in_order(self):
        play = FakePlay()
        rc, out = run(["upload", "--aab", str(self.aab), "--version-code", "1823"], play)
        self.assertEqual(rc, 0, out)
        self.assertEqual(play.edit_calls(), [("POST", "/edits"), ("GET", "/edits/e1/bundles"), ("POST", "UP/edits/e1/bundles"),
                                             ("PUT", "/edits/e1/tracks/internal"), ("POST", "/edits/e1:validate"),
                                             ("POST", "/edits/e1:commit")])
        self.assertEqual(play.tracks["internal"], [{"versionCodes": ["1823"], "status": "completed"}])

    def test_dry_run_never_commits(self):
        play = FakePlay()
        rc, _ = run(["upload", "--aab", str(self.aab), "--dry-run"], play)
        self.assertEqual(rc, 0)
        self.assertNotIn(("POST", "/edits/e1:commit"), play.calls)
        self.assertEqual(play.calls[-2:], [("POST", "/edits/e1:validate"), ("DELETE", "/edits/e1")])

    def test_upload_skips_a_known_version(self):
        play = FakePlay(bundles=[1823])
        rc, out = run(["upload", "--aab", str(self.aab), "--version-code", "1823"], play)
        self.assertEqual(rc, 0)
        self.assertIn("already on Play", out)
        self.assertFalse(any(p.startswith("UP") for _, p in play.calls))

    def test_upload_stops_on_other_version_code(self):
        play = FakePlay()
        rc, out = run(["upload", "--aab", str(self.aab), "--version-code", "1824"], play)
        self.assertEqual(rc, 1)
        self.assertIn("expected 1824", out)
        self.assertNotIn(("POST", "/edits/e1:commit"), play.calls)

    def test_promote_copies_name_and_notes(self):
        rel = {"name": "0.18.23", "versionCodes": ["1823"], "status": "completed",
               "releaseNotes": [{"language": "de-DE", "text": "Neu"}]}
        play = FakePlay(tracks={"internal": [rel], "closed-1": []})
        rc, out = run(["promote", "--version-code", "1823", "--to", "closed-1"], play)
        self.assertEqual(rc, 0, out)
        self.assertEqual(play.tracks["closed-1"], [rel])
        self.assertIn(("POST", "/edits/e1:commit"), play.calls)

    def test_promote_needs_the_version_on_the_source(self):
        play = FakePlay(tracks={"internal": [], "alpha": []})
        rc, out = run(["promote", "--version-code", "1823", "--to", "alpha"], play)
        self.assertEqual(rc, 1)
        self.assertIn("not on track 'internal'", out)

    def test_promote_twice_does_nothing(self):
        rel = {"versionCodes": ["1823"], "status": "completed"}
        play = FakePlay(tracks={"internal": [rel], "alpha": [rel]})
        rc, out = run(["promote", "--version-code", "1823", "--to", "alpha"], play)
        self.assertEqual(rc, 0)
        self.assertIn("already released", out)
        self.assertNotIn(("PUT", "/edits/e1/tracks/alpha"), play.calls)

    def test_bad_json_is_not_echoed(self):
        os.environ["PLAY_SERVICE_ACCOUNT_JSON"] = "{secret-text"
        with self.assertRaises(pp.PlayError) as e:
            pp.load_service_account()
        self.assertNotIn("secret-text", str(e.exception))

    def test_notes_limit(self):
        notes = Path(self.tmp.name, "n.txt")
        notes.write_text("x" * 501)
        with self.assertRaises(pp.PlayError):
            pp.read_notes(str(notes), "de-DE")

    def test_rs256_signature_verifies(self):
        key = Path(self.tmp.name, "k.pem")
        pub = Path(self.tmp.name, "p.pem")
        subprocess.run(["openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:2048", "-out", str(key)],
                       check=True, capture_output=True)
        subprocess.run(["openssl", "pkey", "-in", str(key), "-pubout", "-out", str(pub)], check=True, capture_output=True)
        jwt = pp.jwt_assertion({**SA, "private_key": key.read_text()}, now=1000)
        head, claims, sig = jwt.split(".")
        self.assertEqual(json.loads(base64.urlsafe_b64decode(claims + "==")),
                         {"iss": SA["client_email"], "scope": pp.SCOPE, "aud": SA["token_uri"], "iat": 1000, "exp": 4600})
        sig_file = Path(self.tmp.name, "s.bin")
        sig_file.write_bytes(base64.urlsafe_b64decode(sig + "=" * (-len(sig) % 4)))
        ok = subprocess.run(["openssl", "dgst", "-sha256", "-verify", str(pub), "-signature", str(sig_file)],
                            input=f"{head}.{claims}".encode(), capture_output=True)
        self.assertEqual(ok.returncode, 0, ok.stdout + ok.stderr)


if __name__ == "__main__":
    unittest.main()
