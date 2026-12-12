#!/usr/bin/env python3
"""After a train's merge stopped on conflicts: resolve them only when every conflicted file is an item
(docs/team/items/*.md) and both sides only appended lines at its end. The result is the base, then main's new lines,
then the branch's. Any other conflict stays (exit 1, nothing touched); the train drops the branch as before.

Union merges were tried and refused: they mix whole hunks, so an edit in place on both sides came out twice."""
import re, subprocess, sys

ITEM = re.compile(r"^docs/team/items/[^/]+\.md$")


def git(*a, check=True):
    return subprocess.run(["git", *a], capture_output=True, check=check).stdout


def stage(n, path):
    r = subprocess.run(["git", "show", f":{n}:{path}"], capture_output=True)
    return r.stdout if r.returncode == 0 else None


def main():
    files = [f for f in git("diff", "--name-only", "--diff-filter=U", "-z").decode().split("\0") if f]
    if not files or not all(ITEM.match(f) for f in files):
        return 1
    merged = {}
    for f in files:
        base, ours, theirs = stage(1, f), stage(2, f), stage(3, f)
        if base is None or ours is None or theirs is None:
            return 1  # added or deleted on one side: not an append
        if not base.endswith(b"\n") and base:
            return 1  # a last line without newline would be changed by an append
        if not (ours.startswith(base) and theirs.startswith(base)):
            return 1
        tail = ours[len(base):]
        merged[f] = ours + (b"" if not tail or tail.endswith(b"\n") else b"\n") + theirs[len(base):]
    for f, data in merged.items():
        with open(f, "wb") as out:
            out.write(data)
        git("add", "--", f)
        print(f"auto-resolved append-only conflict in {f}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
