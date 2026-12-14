# task_scheduler

C++ distributed task scheduler workspace. A finished run leaves working C++, green tests, updated decision notes, and a tagged commit.

## Where things live

| Folder | What it holds |
|---|---|
| `stages/` | the pipeline, in execution order |
| `_shared/` | factory: code rules and invariants that never change per run |
| `_templates/` | blank starters: new work is a copy, not a blank page |
| `_tools/` | scripts the stages call; `links.py` checks every link and input path |
| `setup/` | one-time factory configuration |
| `src/` `include/` `tests/` | the C++ program (product code) |

## Route by what just happened

| If | Go to | Then stop at |
|---|---|---|
| starting a new run | [01_decide](stages/01_decide/CONTEXT.md) | the stage's check |
| 01_decide passed its check | [02_build](stages/02_build/CONTEXT.md) | the stage's check |
| 02_build passed its check | [03_verify](stages/03_verify/CONTEXT.md) | the stage's check |
| asked for status | scan `stages/*/output/` and any `check.md` | report what exists |
| setting up for a new user | [questionnaire](setup/questionnaire.md) | answers written to `_shared/` |

## The one rule

Nothing moves to the next stage until the last one's check passes.
