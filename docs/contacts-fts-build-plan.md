# Contacts full-text search build plan

This is the approved learning plan for a C++20 prototype that searches phone contacts.

You write every line yourself. The coaching agent gives one step at a time, plus the code and the check commands. You run those commands. You can ask "why this" at any time.

Say `"next"` in [C++ Contacts Full-Text Search](t3-thread://v2/0e2ea262-ffc4-43af-a444-ca5ba733ea3b/2018f1af-30ad-4c69-8735-567e1cb99c0f) to start Step 1.

---

## Goal

- **Your goal.** Build a working, zero-dependency C++20 prototype of full-text search over phone contacts. Type every piece yourself, test messy queries, and learn how search handles human input.
- **The problem.** Exact string matching fails on real phonebook queries. People type partial prefixes (`"raj"`), typos (`"majumder"`), nicknames or titles (`"bob"` for `"Robert"`, `"doc"` for `"Doctor"`), and sound-alike names (`"steven"` for `"Stephen"`).
- **Smallest clean shape.** Two files (`search_engine.hpp` and `main.cpp`) compiled with `clang++ -std=c++20`. Nine small, runnable steps. No external libraries.

---

## Coaching rules

- The agent does not create, modify, or delete project files while you build this prototype.
- The agent does not run shell, compiler, or git commands. It gives you the exact `clang++` and run commands in chat.
- One step per turn. After you approve the plan, the agent delivers **Step 1 only**, then stops.
- You advance to the next step only when you say `"next"`.
- You can ask `"why this"` or `"why that"` at any time. The agent explains top-down and does not skip ahead until you say `"next"`.

---

## System invariants (highest priority first)

These are the promises the program must keep so results stay trustworthy.

1. **Analyzer symmetry (index-query equivalence).**
   Every indexed contact field and every incoming query string must pass through the exact same `analyze()` pipeline. Every term stored in `inverted_index`, `vocab`, and `trigram_index` is non-empty, lowercase ASCII, and free of punctuation. If index-time and query-time normalization ever diverge, even exact matches silently fail.

2. **Cross-index referential and sort consistency.**
   Every `Posting.contact_id` across all indexes satisfies `0 <= contact_id < contacts.size()`. Whenever a contact is indexed (including live `:add` in Step 9), `inverted_index`, `doc_freq`, `vocab`, `trigram_index`, and `phonetic_index` all reflect that contact before the next query executes. `vocab` remains strictly sorted and deduplicated so `std::lower_bound` prefix scans never miss valid terms.

3. **Posting uniqueness and bounded document frequency.**
   Within any term's posting list, each `(contact_id, field)` pair appears at most once. `doc_freq[term]` equals the exact count of distinct contacts containing `term` (`1 <= doc_freq[term] <= contacts.size()`). Repeating a word ten times in `notes` cannot inflate its field score or skew spell-correction popularity counts.

4. **Strict signal dominance (`Exact > Prefix > Synonym > Phonetic > Fuzzy`).**
   On the same `Field` for a given query token, base signal weights strictly satisfy `Exact > Prefix > Synonym > Phonetic > Fuzzy(d=1) > Fuzzy(d=2)`. Recall-expanding approximations must never outrank a literal exact contact match.

5. **Single best signal per `(query_token, contact_id, field)`.**
   When one query token matches the same field of the same contact through multiple paths at once (for example, `"steven"` matching `"steven"` via exact, prefix, and phonetic simultaneously), only the single highest-scoring signal for that `(query_token, contact_id, field)` contributes to the contact's total score.

6. **Field authority hierarchy (`Name > Company > Phone > Notes`).**
   For the same match signal, field boost multipliers strictly satisfy `weight(Name) > weight(Company) > weight(Phone) > weight(Notes)`. A person's actual name ranks above incidental mentions in free-text notes.

7. **Short-token noise guard and valid spell-correction output.**
   Maximum allowed edit distance scales with token length (`0` edits for length `<= 2`, `1` edit for length `3..4`, `2` edits for length `>= 5`). Tokens of length `<= 2` skip phonetic matching so tiny inputs like `"al"` or `"dr"` do not match half the phonebook. Spell correction (`"Did you mean...?"`) is emitted only when every suggested token exists in `vocab` and the reconstructed suggestion differs from the normalized query.

---

## Core data shape

- `Contact`: holds `id`, `name`, `phone`, `company`, and `notes`.
- `Field`: enum (`Name`, `Company`, `Phone`, `Notes`) with per-field score boosts enforcing Invariant 6.
- `Posting`: pairs a `contact_id` with the `Field` where a token appeared.
- `ContactSearchEngine`: owns the contact list, inverted index (`term -> vector<Posting>`), `doc_freq`, sorted `vocab`, character 3-gram index, synonym table, and phonetic index.

---

## Nine steps

### Step 1. Project setup, `Contact` model, and seed dataset

- Set up `projects/contacts-fts/search_engine.hpp` and `projects/contacts-fts/main.cpp`.
- Define `Contact` and `Field`.
- Load 12 curated contacts designed to test exact, prefix, typo, synonym, and phonetic cases (`"Stephen"` vs `"Steven"`, `"Catherine"` vs `"Katherine"`, `"Robert"` vs `"Bob"`, `"Majumdar"`).
- Check: compile with `clang++ -std=c++20 -O2 -Wall -Wextra main.cpp -o contacts_search` and print the loaded contacts.

### Step 2. Text analyzer and tokenizer (enforces Invariant 1)

- Build `analyze(text)` to lowercase ASCII characters, strip punctuation, and split text into clean word and digit tokens.
- Index-time and query-time text must pass through this same analyzer.
- Check: print token streams for messy strings like `"Dr. Rajesh Koothrappali (Caltech) +1-626-555-0199"`.

### Step 3. Inverted index and field-weighted exact search (enforces Invariants 2, 3, and 6)

- Build `inverted_index` (`unordered_map<string, vector<Posting>>`) and `doc_freq` with deduplicated `(contact_id, field)` postings.
- Score multi-word exact queries using field weights (`Name = 2.0`, `Company = 1.5`, `Phone = 1.2`, `Notes = 1.0`).
- Check: run exact queries like `"caltech"` and `"jobs"` and verify ranked matches.

### Step 4. Prefix search for phonebook typeahead (enforces Invariant 2)

- Maintain sorted deduplicated `vocab` (`vector<string>`).
- Use `std::lower_bound` to find all indexed terms starting with a query prefix in \(O(\log V + K)\) time.
- Check: search partial inputs like `"raj"` or `"kooth"` and see `"Dr. Rajesh Koothrappali"` match.

### Step 5. Fuzzy search with Damerau-Levenshtein distance and 3-gram pruning (enforces Invariant 7)

- Implement Damerau-Levenshtein edit distance for insertions, deletions, substitutions, and adjacent swaps (`"jhon"` to `"john"`).
- Build a character 3-gram index (`"$ma"`, `"maj"`, ...) to prune candidate words before running dynamic programming.
- Respect the length-based edit caps from Invariant 7.
- Check: search typos like `"majumder"` and `"hawknig"` and verify recall with distance-penalized scores.

### Step 6. Spell correction ("Did you mean...?") (enforces Invariants 3 and 7)

- Build `suggest_correction(query)` to rewrite misspelled tokens using minimum edit distance first and `doc_freq` as a popularity tie-breaker.
- Fuzzy search expands document recall directly. Spell correction proposes a rewritten query string.
- Check: pass `"steev jbs"` and verify `"Did you mean: steve jobs?"` prints only when a better valid vocabulary rewrite exists.

### Step 7. Synonymic query expansion

- Build a bidirectional `SynonymMap` from equivalence groups (`{"bob", "rob", "robert"}`, `{"dr", "doc", "doctor"}`, `{"swe", "dev", "engineer"}`).
- Expand query tokens at search time with a discount multiplier (`0.6x`) so literal matches still outrank synonym matches.
- Check: search `"bob"` to match `"Robert Martin"` and `"doc"` to match `"Dr. Rajesh"` and `"doctor"` notes.

### Step 8. Phonetic search (enforces Invariant 7)

- Implement `phonetic_key(token)` to collapse English sound-alike rules (`ph -> f`, `kn -> n`, `ck -> k`, `c+e/i/y -> s`, `v -> f`, duplicate consonant folding, non-leading vowel removal).
- Apply phonetic matching only for tokens of length `>= 3`.
- Index phonetic keys into `phonetic_index` for \(O(1)\) sound-alike lookup.
- Check: search `"steven"` to find `"Stephen"`, `"katherine"` to find `"Catherine"`, and `"smyth"` to find `"Smith"`.

### Step 9. Unified ranking, match explanations, and interactive CLI loop (enforces Invariants 2, 4, and 5)

- Combine all five signals into one pipeline enforcing `Exact > Prefix > Synonym > Phonetic > Fuzzy`.
- Keep only the best signal per `(token, contact_id, field)`.
- Attach a match explanation to every hit, for example `[exact: hawking]`, `[phonetic: steven->stephen]`, `[fuzzy: majumder->majumdar d=1]`.
- Add an interactive `contacts> ` REPL supporting live queries, `:add` (keeping all indexes consistent), and score breakdown output.
- Check: run combined torture-test queries in the REPL and verify every invariant holds.

---

## Assumptions

- `clang++` or `g++` with `-std=c++20` is available on your Mac.
- ASCII / English contact names and nicknames are enough for this prototype.
- Two files (`search_engine.hpp` and `main.cpp`) in `projects/contacts-fts/` fit your workflow.

---

## Design choices

- Core data structures and invariants come first, so later features plug into the same posting and scoring pipeline.
- Field importance lives in a typed `Field` enum. Match reasons live in structured hit explanations.
- Prefix lookup uses a sorted `vector<string>` and `std::lower_bound`, with a flat two-file layout.
- The only build tool is `clang++`. There are no third-party libraries and no CMake.
- Each step compiles, runs, and shows new search output before the next step starts.

---

## The same plan in plain words

You are building a small search box for a phone book.

You type something messy, like `"raj"`, `"majumder"`, `"bob"`, or `"steven"`. The program should still find the right person.

A strict exact-match search only works if you type the name perfectly. Real phone-book searches are messier:

- You type the start of a name, like `"raj"` for `Rajesh`.
- You type a typo, like `"majumder"` for `Majumdar`.
- You type a nickname, like `"bob"` for `Robert`.
- You type a sound-alike, like `"steven"` for `Stephen`.

The nine steps add those skills in order:

1. Make the contact list and print it.
2. Clean messy text into simple pieces, using the same cleaner for saved contacts and for search.
3. Exact search, with name matches ranking above notes.
4. Prefix search, so `"raj"` finds `Rajesh`.
5. Typo search, so `"majumder"` can still find `"majumdar"`.
6. A spell hint such as `"Did you mean: steve jobs?"`.
7. Nickname search, so `"bob"` can find `Robert`.
8. Sound-alike search, so `"steven"` can find `Stephen`.
9. One ranked search that uses every skill, explains each hit, and lets you type queries in a small command line.

The seven invariants, in everyday language:

1. Save-time cleaning and search-time cleaning must be the same.
2. Every saved person must appear in every lookup list before the next query runs.
3. Repeating a word does not cheat the score or the popularity count.
4. A closer, clearer match ranks above a guess.
5. One match gets one score, even if several rules would have matched it.
6. A name match ranks above company, phone, and notes.
7. Very short words stay strict, and a spell hint prints only when the suggestion is a real saved word and is different from what you typed.
