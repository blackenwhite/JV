# task_scheduler - the pipeline

The flow in one line: decide the vertical cut, build it in C++, verify invariants, then tag.

| Stage | Job |
|---|---|
| `01_decide` | write decision notes for this slice |
| `02_build` | implement only what the notes allow |
| `03_verify` | prove invariants; refresh notes; tag |

Each stage's own `CONTEXT.md` holds its inputs, outputs and check.

Factory (stable, every run): `_shared/code-rules.md`, `_shared/invariants.md`, `_shared/definition-of-done.md`
Product (new each run): each stage's `output/`, plus changes under `src/` `include/` `tests/`

Status is whatever exists: a stage is complete when its `output/` holds an artifact and any `check.md` there says pass. A placeholder that only keeps the empty folder in git does not count.
