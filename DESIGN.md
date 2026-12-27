# Design note

**Answer to the research question: 66** (pipeline and a separate raw-CSV check agree).

## Design
CSV -> rules -> pseudonymize and date-shift -> SQLite -> count API. Plain Java 21 and SQLite, to stay small and explainable.
Only listed fields are kept; names, address and ID numbers become keyed HMAC tokens. Each patient's dates move by one offset.
Age at each medication start is computed from true dates first, because leap days can flip an "18 or over" case after shifting (ages capped at 90).

## Cleaning rules (rows affected on the given data)
| Rule | Rows |
|---|---|
| Exact duplicate observations removed | 1,249 |
| Non-numeric observation values not retained (free text can identify people) | 108,308 |
| Stop before start: stop cleared, row kept (medications) | 70 |
| Blank stop kept as ongoing (conditions / medications) | 22,007 / 11,819 |
| eGFR "mL/min" relabelled "mL/min/{1.73_m2}" | 14,640 |
| "[iU]/L" to "U/L" (ALT, AST, ALP); globulin g/dL to g/L | 30; 10 |

Input = loaded + rejected + removed is enforced for every file.

## Several queries that reveal one person
The API refuses a count under 10, a count that leaves fewer than 10 others, and a count whose group differs from any
earlier answered group by 1 to 9 people. This is implemented (my added feature; it follows the classic "differencing attack" on statistical databases).
A real deployment would also need a stored, per-user query history, login, query limits and added noise (differential privacy).

## Limits and what was left out
- The guard compares pairs only; three or more queries combined can still leak. History is lost on restart.
- The eGFR relabelling is an assumption, not confirmed by the data source.
- Drug names come from text rules, not an RxNorm lookup.
- Only exact duplicates are detected. A conflicting patient ID keeps the first row.
- The leak scan checks selected output columns; it is a safety net, not a proof.
- `Verify.java` shares the CSV reader and was written with the same AI help, so it is not fully independent.
- Left out: web UI, authentication, noise, incremental loads.

## AI log
Used Claude to choose the problem, design the pipeline, write the code, tests and this note. I ran it on the real data.

What the AI got wrong and what changed:
- Its first test data made a correct refusal look like a failure; the data was fixed.
- It rejected 70 medication rows only because of a bad stop date; now only the stop is cleared.
- Its one-unit rule removed 14,680 real results; unit aliases and one conversion were added.
- Planned DuckDB and Spring Boot were dropped for SQLite and plain Java (the AI could not download them in its workspace).

What I changed or rejected: Fixed the swapped IntelliJ run-config fields (`-Xmx2g` in VM options, `--data` and `--serve 8080` in program arguments), ran the pipeline on the 3,539-patient Coherent dataset (`RESEARCH ANSWER: 66`, `leak_scan.hits = 0`), and verified `SelfTest` (`ALL PASSED`) directly via `java -cp "build;lib\..."` after Windows Git Bash `./run.sh test` hit a classpath-separator issue (`ClassNotFoundException: SelfTest`); did not alter the core privacy rules or fake test results.
