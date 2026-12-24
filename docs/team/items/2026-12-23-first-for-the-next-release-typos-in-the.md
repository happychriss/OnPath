# FIRST for the next release: typos in the town list

- **FIRST for the next release: typos in the town list** (Chriss 2026-12-23 „Näherungsschreibweise“; acceptance 0.18.24 S3): „Meraan“ and „Bozn“ do not find Meran/Bozen (TownList.find knows only equal/prefix; SearchText's one-typo rule starts at 5 letters). Test against the simulation's questions (wrong places on top, search time) before building.
