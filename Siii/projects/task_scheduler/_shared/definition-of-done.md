# Definition of done

Filled from Build dialogue; refine via `setup/questionnaire.md` if needed.

A slice is done when all of these are true:

1. Working C++ for the cut lands under `include/`, `src/`, `tests/`.
2. `ctest --test-dir build --output-on-failure` exits 0.
3. Invariant verification passes. **Command (fill in during setup):** `TODO: exact command or skill invocation from workspace root`
4. Decision notes for this slice are up to date (`stages/01_decide/output/decisions.md`).
5. Nabajyoti creates a tagged commit for the slice.
