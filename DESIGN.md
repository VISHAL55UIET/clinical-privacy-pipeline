# Mini Clinical Data Platform: Design Note

**Research answer: 66 patients.** The pipeline and a second computation on the raw CSVs agree.

## Design
`4 CSVs -> validate and normalize -> de-identify -> SQLite -> count-only API` (Java 21, one command, small enough to explain line by line).

- **Allow-list, not block-list:** only needed fields are stored. Names, address and ID numbers become keyed HMAC tokens, stable across runs.
- **Date shifting:** one offset per patient across all files. Age at medication start is computed from true dates first (leap days can flip the "18 or over" boundary), capped at 90.
- **Fail closed:** every input row must reconcile as loaded, rejected or removed, and a leak scan aborts the run and deletes the store on any hit.

## Cleaning rules (rows affected)
| Rule and reason | Rows |
|---|---|
| Exact duplicate observations removed | 1,249 |
| Non-numeric observation values rejected (free text can identify people) | 108,308 |
| Medication stop before start: stop cleared, valid start kept | 70 |
| Blank stop means ongoing (conditions / medications) | 22,007 / 11,819 |
| eGFR unit "mL/min" relabelled "mL/min/{1.73_m2}" | 14,640 |
| "[iU]/L" to "U/L"; globulin g/dL converted to g/L | 30; 10 |

## Added feature: differencing guard
Two safe counts can be subtracted to expose one person. The API therefore refuses a count under 10, a count leaving fewer than 10 others, and a group differing from any earlier answered group by 1 to 9 patients. The idea is the classic differencing attack on statistical databases.

## Limits
- The guard is pairwise: three or more combined queries can still leak. History is in memory, shared by all callers and lost on restart. A refusal itself reveals a little.
- Shifted dates, gender and clinical history could still allow linkage: this is pseudonymized, not anonymous, data. The key must be protected.
- The eGFR relabelling is my assumption. Drug names come from text rules, not RxNorm. Only exact duplicates are detected.
- The second computation shares the CSV reader and AI authorship, so it is not fully independent.

**Left out, and why (24-hour scope):** login, rate limits, persistent audit log, differential privacy (needed for a real deployment); web UI and incremental loads (not asked).

## AI log
**Used for:** choosing the problem, design, code, tests and this note (Claude). I ran the tests, the real data and API queries on my machine.

**What it got wrong, and the fix:**
- Rejected 70 medication rows over a bad stop date alone: now only the stop is cleared.
- Its one-unit rule removed 14,680 real results: unit aliases and one conversion added.
- `drug=` queries missed combination products: now matched by ingredient.
- Its first test data made a correct refusal look like a bug: data fixed.

**Changed or rejected:** planned DuckDB and Spring Boot were dropped for SQLite and plain Java; I asked for a PowerShell runner (`run.bat`) when the Git Bash steps did not work for me.
