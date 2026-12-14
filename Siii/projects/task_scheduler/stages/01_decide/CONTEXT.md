# 01_decide - write decision notes for this slice

One job: capture the vertical-cut decisions for this run as short notes. No C++.

## Inputs
- Working (this run): a filled copy of `../../_templates/slice.md` (path named by Nabajyoti, or written into `output/slice.md` at the start of this stage)
- Reference (every run): `../../_shared/invariants.md`
- Reference (every run): `../../_shared/definition-of-done.md`

Do NOT load: `src/`, `include/`, `tests/`, other stages' outputs, the whole `_shared/` folder.

## Process
1. If the slice input is missing or empty, stop and say which path.
2. Restate the cut in plain language. List acceptance checks and failure cases before the happy path.
3. Note any decision that would change `_shared/invariants.md`. If none, say so.
4. Write `decisions.md` to `output/`.

## Outputs
- `decisions.md` -> `output/`

## Check
Nabajyoti reads `output/decisions.md` and confirms it matches the slice he wants. Edit in place; the next stage reads whatever is here.
