# Read and lookup are separate

A read uses the start offset the caller passes and does not look at a consumer name. A lookup returns the committed offset for a consumer name on one partition, or 0 when that partition exists and nothing is stored. A lookup of a missing topic fails. Folding the stored offset into the read was the other option. Keeping them separate makes the log and the saved position two facts.
