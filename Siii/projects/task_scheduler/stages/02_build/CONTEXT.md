# 02_build - implement only what the notes allow

One job: turn approved decision notes into C++ and tests named by those notes.

## Inputs
- Working (this run): `../01_decide/output/decisions.md`
- Working (this run): existing files under `../../include/`, `../../src/`, `../../tests/` that `decisions.md` says to change
- Reference (every run): `../../_shared/code-rules.md`
- Reference (every run): `../../_shared/invariants.md`

Do NOT load: other slices' notes, stage 03 output, unrelated source files the notes do not name.

## Process
1. If `decisions.md` is missing or empty, stop and say which.
2. Implement only what the notes allow. If code needs something the notes omitted, stop and say which decision is missing. Do not silently widen scope.
3. From the workspace root (`Siii/projects/task_scheduler/`) run:
   `cmake -S . -B build && cmake --build build`
4. Write `notes.md` to `output/` (files touched, how to build). Write `check.md` beside it: first line `pass` or `fail: <why>`.

## Outputs
- C++ under `include/`, `src/`, `tests/` as named in `decisions.md`
- `notes.md` -> `output/`
- `check.md` -> `output/`

## Check
The cmake build exits 0, and `output/check.md` starts with `pass`. On fail, stop; do not start 03_verify in this chat.
