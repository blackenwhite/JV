# 03_verify - prove invariants then tag

One job: run verification that the system invariants still hold, refresh decision notes if needed, and prepare the tagged commit.

## Inputs
- Working (this run): `../01_decide/output/decisions.md`
- Working (this run): `../02_build/output/notes.md`
- Working (this run): `../02_build/output/check.md` (must start with `pass`)
- Reference (every run): `../../_shared/invariants.md`
- Reference (every run): `../../_shared/definition-of-done.md`

Do NOT load: the whole `_shared/` folder, unrelated stages, prior runs' tags.

## Process
1. If any required input is missing, or `../02_build/output/check.md` does not start with `pass`, stop and say which.
2. From the workspace root run tests:
   `ctest --test-dir build --output-on-failure`
3. Run the invariant verification named in `_shared/definition-of-done.md` (script, stress test, or skill). If that command is not filled in yet, stop and say so.
4. If decisions need a short update after verification, edit `../01_decide/output/decisions.md` in place and note that in `output/verify-notes.md`.
5. Write `verify-notes.md` and `check.md` to `output/` (`check.md` first line `pass` or `fail: <why>`).
6. Nabajyoti creates the tagged commit when `check.md` says pass (agents do not tag unless he asks in that chat).

## Outputs
- `verify-notes.md` -> `output/`
- `check.md` -> `output/`

## Check
`ctest` exits 0, the invariant verification named in definition-of-done passes, and `output/check.md` starts with `pass`. Then Nabajyoti tags the commit.
