Carry-forward items (not Week 2 work, but log them in PARKED.md)

| Gap | Why it matters | When |
| --- | --- | --- |
| No plain 1-bit Bloom filter | LSM runs are immutable, so they need a plain bit filter built once at flush time, not a counting filter | Week 3, Day 1 (≈2 h, reusing DoubleHash and BloomTheory) |
| Docs say 4 bits per slot, but the code uses one byte (8 bits) | The memory claim in technical-details.md is off by 2×. In a data-driven culture, a wrong number hurts credibility more than a missing feature. | Fix the sentence now (5 min) |
| live HashMap inside the filter | Memory grows with n keys. Fine as a test stand-in (Decision 6), but don't port it into the LSM. | Note only |
| Rabin-Karp over UTF-8 strings | LSM keys are int, so this forces an int-to-String conversion on every probe. When m is even, step and m can share factors, so a key can get duplicate indices. | Week 3: switch to a 64-bit mixer (e.g. SplitMix64 finalizer) on the raw int |
| One run per data point, n = 1,000; FPR vs m uses fixed k = 4 rather than optimal k | The curves are probably right, but you can't show error bars | Optional: rerun with 5 seeds when you revisit Bloom in Week 3 |


**Decision 11**: int keys and values only, permanently. The whole project uses signed 32-bit int keys and values, matching the CS265 workload. No switch to byte[] is planned. Keys are compared with Integer.compare on decoded ints, never on raw bytes, so −5 sorts before 3.

**Decision 12**: new hash = Murmur3 fmix64, with a seed constant and an h2 guard. long h = fmix64(key + 0x9E3779B97F4A7C15L), h1 = (int) h, h2 = (int) (h >>> 32), and if h2 == 0 then h2 = 1. Index i = Math.floorMod(h1 + i * h2, m). The seed is there because fmix64(0) == 0, which would send all k probes for key 0 to slot 0.

**Decision 13**: the new hash lives in a new IntHash class. DoubleHash (Rabin-Karp) stays unchanged, so Week 1's Counting filter and results stay reproducible.

**Decision 14**: the LSM gets a plain 1-bit Bloom filter, separate from the Counting filter. It's built once from the flushed keys through a builder, then sealed: mightContain only, no add after build, no remove. It's sized by bits per key (10 bits/key, k = 7 ≈ 0.8% FPR), stores its bits in a long[], and serializes (m, k, bits) so it can be reloaded on open(). It may be built and unit-tested standalone in Week 2, but it's wired into the LSM only in Week 3, so Week 2 keeps a filter-free baseline. The Counting filter stays in the repo.


**Decision 15**: hash quality acceptance test parked; correctness tests kept. The fill-ratio and FPR-vs-theory test on sequential keys for IntHash is parked, and must pass before any Week 3 Bloom graph is published. Two small tests ship now: key 0 yields k distinct indices, and every index is in [0, m) for MIN_VALUE, −1, 0, 1 and MAX_VALUE.