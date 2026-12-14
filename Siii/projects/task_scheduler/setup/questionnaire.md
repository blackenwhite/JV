# Setup questionnaire — configure the factory once

Answers get written into `_shared/` as reference files. Every future run reads them; no run should ever re-ask them.

1. Who is this workspace for, and what should a finished deliverable look like? (becomes `_shared/definition-of-done.md`)
2. C++ code rules that never bend: error handling, includes, ownership, test layout. Paste examples of code that look right and one that looks wrong. (becomes `_shared/code-rules.md`)
3. Basic scheduler invariants that every slice must keep true (delivery promise, leases, crashes, retries). (becomes `_shared/invariants.md`)
4. What command or skill always runs before a slice ships (tests, stress, verify skill)? Write the exact command from the workspace root. (also lands in definition-of-done and stage 03's process)
5. What already exists that runs should reuse — prior notes, example slices, scripts? (linked from `_shared/`, one home per fact)
