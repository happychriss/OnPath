#!/usr/bin/env python3
"""Google Play upload and promotion through the Play Developer API (docs/play-build.md "Automatic upload").

Standard library + the `openssl` command only: no Google client library, no third-party GitHub action, no Gradle
plugin. One edit per run: edits.insert → (bundles.upload) → tracks.update → edits.validate → edits.commit; with
--dry-run the edit is validated and then deleted, so Play shows nothing.

  play_publish.py check                                   sign in, list the tracks and their releases (read only)
  play_publish.py upload --aab F.aab [--track internal]   upload the bundle, release it on the track ("completed")
  play_publish.py promote --version-code N --to TRACK     put the release N of --from (default internal) on TRACK
  … --dry-run                                             everything up to validate, then delete the edit

Credentials: the service account's JSON key, from the file in PLAY_SERVICE_ACCOUNT_FILE or the text in
PLAY_SERVICE_ACCOUNT_JSON (GitHub secret). The private key is written to a 0600 temp file for openssl only and removed
right after signing; it is never printed. Package: --package or PLAY_PACKAGE (default com.onpath.app).

Idempotent: an upload whose versionCode Play already has is not uploaded again (exit 0, "already on Play"); a promote
whose versionCode the target track already releases does nothing.
"""
from __future__ import annotations

import argparse
import base64
import json
import os
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"
UPLOAD_API = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"
DEFAULT_PACKAGE = "com.onpath.app"


class PlayError(Exception):
    pass


def log(msg: str) -> None:
    print(f"play_publish: {msg}", flush=True)


# ---------- credentials ----------

def load_service_account(env=os.environ) -> dict:
    path = env.get("PLAY_SERVICE_ACCOUNT_FILE", "")
    text = env.get("PLAY_SERVICE_ACCOUNT_JSON", "")
    if path:
        text = Path(path).read_text()
    if not text.strip():
        raise PlayError("no service account: set PLAY_SERVICE_ACCOUNT_FILE (a path) or PLAY_SERVICE_ACCOUNT_JSON")
    try:
        sa = json.loads(text)
    except json.JSONDecodeError:
        raise PlayError("the service account key is not valid JSON") from None  # never echo the text
    for k in ("client_email", "private_key"):
        if not sa.get(k):
            raise PlayError(f"the service account key has no {k}")
    return sa


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def rs256(private_key_pem: str, data: bytes) -> bytes:
    """RS256 signature through `openssl dgst` – the key lives in a 0600 temp file for the call only."""
    fd, key_path = tempfile.mkstemp(prefix="play-sa-", suffix=".pem")
    try:
        os.fchmod(fd, 0o600)
        with os.fdopen(fd, "w") as f:
            f.write(private_key_pem)
        out = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key_path], input=data,
                             capture_output=True, check=False)
    finally:
        os.unlink(key_path)
    if out.returncode != 0 or not out.stdout:
        raise PlayError("openssl could not sign with the service account key")
    return out.stdout


def jwt_assertion(sa: dict, now: int | None = None, signer=rs256) -> str:
    now = int(time.time()) if now is None else now
    header = {"alg": "RS256", "typ": "JWT"}
    if sa.get("private_key_id"):
        header["kid"] = sa["private_key_id"]
    claims = {"iss": sa["client_email"], "scope": SCOPE, "aud": sa.get("token_uri") or "https://oauth2.googleapis.com/token",
              "iat": now, "exp": now + 3600}
    signing_input = f"{b64url(json.dumps(header).encode())}.{b64url(json.dumps(claims).encode())}".encode()
    return signing_input.decode() + "." + b64url(signer(sa["private_key"], signing_input))


# ---------- HTTP ----------

class Http:
    """Tiny JSON client; `opener` is replaceable for the tests."""

    def __init__(self, opener=urllib.request.urlopen):
        self.opener = opener
        self.token = ""

    def request(self, method: str, url: str, body=None, content_type="application/json", timeout=120) -> dict:
        data = None
        if body is not None:
            data = body if isinstance(body, bytes) else json.dumps(body).encode()
        req = urllib.request.Request(url, data=data, method=method)
        if data is not None:
            req.add_header("Content-Type", content_type)
        if self.token:
            req.add_header("Authorization", f"Bearer {self.token}")
        try:
            with self.opener(req, timeout=timeout) as resp:
                raw = resp.read()
        except urllib.error.HTTPError as e:
            detail = e.read().decode(errors="replace")
            try:
                detail = json.loads(detail)["error"]["message"]
            except Exception:  # expected: a non-JSON error page – keep the raw text
                detail = detail[:500]
            raise PlayError(f"{method} {url.split('?')[0]} → HTTP {e.code}: {detail}") from None
        return json.loads(raw) if raw.strip() else {}

    def sign_in(self, sa: dict, signer=rs256) -> None:
        form = urllib.parse.urlencode({"grant_type": "urn:ietf:params:oauth:grant-type:jwt-bearer",
                                       "assertion": jwt_assertion(sa, signer=signer)}).encode()
        token_uri = sa.get("token_uri") or "https://oauth2.googleapis.com/token"
        res = self.request("POST", token_uri, form, "application/x-www-form-urlencoded", timeout=30)
        self.token = res.get("access_token", "")
        if not self.token:
            raise PlayError("Google gave no access token for the service account")


# ---------- Play edits ----------

class Edit:
    def __init__(self, http: Http, package: str):
        self.http, self.package = http, package
        self.base = f"{API}/{package}/edits"
        self.id = http.request("POST", self.base, {})["id"]

    def url(self, path: str = "") -> str:
        return f"{self.base}/{self.id}{path}"

    def tracks(self) -> list[dict]:
        return self.http.request("GET", self.url("/tracks")).get("tracks", [])

    def track(self, name: str) -> dict:
        return self.http.request("GET", self.url(f"/tracks/{urllib.parse.quote(name)}"))

    def bundle_codes(self) -> set[int]:
        return {int(b["versionCode"]) for b in self.http.request("GET", self.url("/bundles")).get("bundles", [])}

    def upload(self, aab: Path) -> int:
        url = f"{UPLOAD_API}/{self.package}/edits/{self.id}/bundles?uploadType=media"
        res = self.http.request("POST", url, aab.read_bytes(), "application/octet-stream", timeout=1800)
        return int(res["versionCode"])

    def set_track(self, name: str, release: dict) -> None:
        self.http.request("PUT", self.url(f"/tracks/{urllib.parse.quote(name)}"), {"track": name, "releases": [release]})

    def validate(self) -> None:
        self.http.request("POST", self.url(":validate"))

    def commit(self) -> None:
        self.http.request("POST", self.url(":commit"))

    def delete(self) -> None:
        self.http.request("DELETE", self.url())


def finish(edit: Edit, dry_run: bool) -> None:
    edit.validate()
    if dry_run:
        edit.delete()
        log("dry run: validated, edit deleted – nothing changed on Play")
    else:
        edit.commit()
        log("committed")


def release_codes(release: dict) -> set[int]:
    return {int(c) for c in release.get("versionCodes", [])}


def read_notes(path: str | None, language: str) -> list[dict]:
    if not path:
        return []
    text = Path(path).read_text().strip()
    if len(text) > 500:
        raise PlayError(f"{path}: release notes have {len(text)} characters – Play allows 500 per language")
    return [{"language": language, "text": text}] if text else []


# ---------- commands ----------

def cmd_check(edit: Edit, args) -> int:
    for t in edit.tracks():
        rel = [f"{r.get('name') or '?'} {sorted(release_codes(r))} {r.get('status')}" for r in t.get("releases", [])]
        log(f"track {t['track']!r}: {'; '.join(rel) or 'no release'}")
    edit.delete()
    return 0


def cmd_upload(edit: Edit, args) -> int:
    aab = Path(args.aab)
    if not aab.is_file():
        raise PlayError(f"{aab} not found")
    if args.version_code and args.version_code in edit.bundle_codes():
        log(f"versionCode {args.version_code} is already on Play – not uploaded again")
        edit.delete()
        return 0
    log(f"uploading {aab} ({aab.stat().st_size // (1024 * 1024)} MB) …")
    code = edit.upload(aab)
    if args.version_code and code != args.version_code:
        edit.delete()
        raise PlayError(f"Play read versionCode {code}, expected {args.version_code} – edit deleted")
    release = {"versionCodes": [str(code)], "status": args.status}
    if args.name:
        release["name"] = args.name
    notes = read_notes(args.notes, args.notes_language)
    if notes:
        release["releaseNotes"] = notes
    edit.set_track(args.track, release)
    log(f"versionCode {code} → track {args.track!r} ({args.status})")
    finish(edit, args.dry_run)
    return 0


def cmd_promote(edit: Edit, args) -> int:
    code = args.version_code
    src = next((r for r in edit.track(args.source).get("releases", []) if code in release_codes(r)), None)
    if src is None:
        edit.delete()
        raise PlayError(f"versionCode {code} is not on track {args.source!r} – upload it there first")
    target = edit.track(args.to).get("releases", []) if args.to in {t["track"] for t in edit.tracks()} else []
    if any(code in release_codes(r) and r.get("status") == "completed" for r in target):
        log(f"versionCode {code} is already released on {args.to!r} – nothing to do")
        edit.delete()
        return 0
    release = {"versionCodes": [str(code)], "status": "completed"}
    for k in ("name", "releaseNotes"):
        if src.get(k):
            release[k] = src[k]
    edit.set_track(args.to, release)
    log(f"versionCode {code}: {args.source!r} → {args.to!r}")
    finish(edit, args.dry_run)
    return 0


def parse(argv):
    p = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    p.add_argument("--package", default=os.environ.get("PLAY_PACKAGE", DEFAULT_PACKAGE))
    sub = p.add_subparsers(dest="cmd", required=True)
    sub.add_parser("check", help="sign in and list the tracks (read only)")
    u = sub.add_parser("upload", help="upload an .aab and release it on a track")
    u.add_argument("--aab", required=True)
    u.add_argument("--track", default="internal")
    u.add_argument("--version-code", type=int, help="expected versionCode: skip if Play has it, stop on a mismatch")
    u.add_argument("--status", default="completed", choices=["completed", "draft"])
    u.add_argument("--name", help="release name shown in the Play Console (default: Play's own)")
    u.add_argument("--notes", help="file with the release notes (≤ 500 characters)")
    u.add_argument("--notes-language", default="de-DE")
    u.add_argument("--dry-run", action="store_true")
    m = sub.add_parser("promote", help="put a release of one track on another")
    m.add_argument("--version-code", type=int, required=True)
    m.add_argument("--from", dest="source", default="internal")
    m.add_argument("--to", required=True, help="the target track id, as `check` lists it")
    m.add_argument("--dry-run", action="store_true")
    return p.parse_args(argv)


def main(argv=None, http: Http | None = None, signer=rs256) -> int:
    args = parse(argv)
    try:
        http = http or Http()
        http.sign_in(load_service_account(), signer=signer)
        edit = Edit(http, args.package)
        return {"check": cmd_check, "upload": cmd_upload, "promote": cmd_promote}[args.cmd](edit, args)
    except PlayError as e:
        log(f"FAIL – {e}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
