# The merge thread

One cloud thread brings branches to `main`. The rules are in other files; this sheet only says where.

- **What may land without the owner, and what never:** `CLAUDE.md` „Git“ and „Standing approvals“ – the one place.
- **The train** (several branches with a go on one head, one CI run, green = fast-forward): `docs/team/testing.md`
  „The order of a change“; `tools/ci/train.sh`. A release train: `docs/team/release-cycle.md`.
- **A red run:** `docs/team/testing.md` „Rules that always hold“ – looked at, never just started again.
- **Conflicts:** a train drops a branch that conflicts and says so; in a release train documents and
  `web/parity.json` are solved by the merge thread, code by the branch's machine, and the captain reads the result
  (`git show --cc`).
- **Only here:** the merge thread lands only a hash the captain named; it writes no product code and changes no branch
  other than the train. A push that would be a release (`app/build.gradle.kts`, `docs/release-notes/**`) is never part
  of a train without the owner's word in this thread. A refused permission check is never worked around: say what the
  owner has to write.
