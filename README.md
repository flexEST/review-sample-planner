# Review Sample Planner

Choose which records to send to a human QA queue when you cannot review everything. Specify an exact review budget and minimum coverage for categories that would otherwise be missed, such as accessibility checks in a UI-heavy release. The CLI emits both the selected IDs and a trace that explains which slots were reserved and which were filled.

## Try it

Requires a **JDK 21+**. No packages, database, or internet connection are needed. From the repository root:

```sh
java ReviewSample.java examples/cases.tsv examples/minima.tsv 5 release-42
```

The synthetic demo allocates five slots across eight candidates: one accessibility case and two payments cases are reserved; two UI cases fill the remaining slots. The output is TSV with four columns:

| Column | Meaning |
| --- | --- |
| `id` | ID of the record to review |
| `category` | Input category |
| `reason` | `minimum` if chosen to satisfy a category floor, otherwise `fill` |
| `sha256_rank` | Full hexadecimal rank used in selection |

Save the queue by redirecting stdout, e.g. `> review-queue.tsv`. An invalid input produces an error on stderr and exits with status 2 without writing a partial queue. `--help` prints usage.

## Inputs and selection

1. Provide two UTF-8 tab-separated files with headers exactly like the examples: `id<TAB>category` for candidate records and `category<TAB>minimum` for coverage floors. Each record belongs to one category; IDs and minimum declarations must be unique. An empty minimums file with only its header is allowed.
2. Pass a whole-number budget from zero to the number of candidate records. Minimums must refer to known categories and fit both their own pools and the total budget. IDs, categories, and seeds use ASCII letters/digits and `_.:-`; the first character must be alphanumeric and each value has a 128-character limit.
3. The planner ranks records by SHA-256 of the UTF-8 bytes of `review-sample-v1 + NUL + seed + NUL + id` (breaking ties by ID). It first picks the best-ranked items in each reserved category, visiting categories alphabetically. Then it fills remaining slots from the best-ranked unselected items across the whole population.

Reordering input rows doesn't change the result. Save the seed, two input files, budget, and tool version to reproduce a queue. Pick the seed before inspecting the sample to avoid choosing it to favor a result. The selection guarantees category **floors**, not exact quotas or representative proportions. Category floors intentionally oversample some groups; do not read a raw sample defect rate as the population rate. Hashes are reproducible ranks, not anonymization: use opaque IDs and avoid putting sensitive payloads in the TSV.

## Tests

```sh
sh tests/run.sh
```

Tests invoke the real CLI and exercise stable output, exact coverage and sizing, reordered inputs, changed seeds, invalid limits, duplicate IDs, bad input and a zero-slot run. Licensed under MIT.
