# Mini Clinical Data Platform — Architecture & Design Note

**Research answer:** **66 patients** (patients aged 18+ at first metformin start, with type 2 diabetes / SNOMED `44054006`, and at least one HbA1c / LOINC `4548-4` > 5.7% on a later calendar day). Reconciles identically against a second pass over the raw CSVs.

## System Architecture
`4 CSVs -> schema & domain validation -> normalization -> keyed HMAC pseudonymization + date shifting -> SQLite -> count-only query API`

Implemented as a single-command Java pipeline (`run.sh` / `run.bat`) with no hardcoded patient IDs or answers, keeping the codebase small enough for a 15-minute live walkthrough.

- **Allow-list ingestion:** Only explicitly permitted columns are persisted; names, addresses, and identifiers are replaced with deterministic, keyed HMAC tokens stable across runs.
- **Order-preserving de-identification:** Each patient receives a single date-shift offset across all four files. Eligibility age at first metformin start is evaluated on true calendar dates first (preventing leap-day boundary flips across shifts), then capped at 90.
- **Fail-closed guarantees:** Every file must reconcile strictly (`input = loaded + rejected + removed`). A post-load leak scan aborts the run and purges the database on any identifier hit.

## Normalization & Cleaning Accounting
| Rule and rationale | Affected rows |
|---|---|
| Exact duplicate observations deduplicated | 1,249 |
| Non-numeric observation values dropped (prevents free-text PII leakage) | 108,308 |
| Medication stop before start: stop cleared, valid start preserved | 70 |
| Blank stop retained as ongoing (conditions / medications) | 22,007 / 11,819 |
| eGFR `mL/min` relabelled `mL/min/{1.73_m2}` | 14,640 |
| `[iU]/L` -> `U/L`; globulin `g/dL` -> `g/L` conversion | 30; 10 |

## Differencing-Attack Guard (Added Control)
Pairwise differencing over aggregate counts can isolate an individual even when each query satisfies $k$-anonymity. The API enforces three refusals:
1. Direct count `< 10`
2. Complement count leaving `< 10` remaining patients
3. Any candidate cohort differing from a previously answered cohort by `1–9` patients

## Limitations & Production Gaps
- **Attack surface:** Guard is pairwise only (multi-query intersection/subset attacks remain possible); history is in-memory, global across callers, and reset on restart; refusal signals carry minor side-channel leakage.
- **Privacy boundary:** Pseudonymized, not anonymized—quasi-identifiers (shifted dates, sex, longitudinal clinical trajectories) still permit linkage, so HMAC key custody is critical.
- **Domain assumptions:** eGFR unit relabelling is an explicit assumption rather than a verified ontology mapping; drug matching relies on text/ingredient rules rather than full RxNorm normalization; deduplication is exact-match only.
- **Verification independence:** The second computation shares CSV parsing logic and AI-assisted authorship with the primary pipeline.
- **Scoped out (24-hour build):** Authentication/RBAC, per-user rate limiting, durable audit logs, and differential privacy noise (required for production); web UI and incremental ingestion (out of scope).

## AI Attribution & Overrides
- **Used for:** Problem scoping, architecture drafting, implementation, test scaffolding, and initial note (Claude). Local execution, verification runs, and API checks were performed directly.
- **AI errors corrected:**
  - Rejected 70 medication rows solely for invalid stop dates -> changed to clear `stop` and retain valid records.
  - Over-strict single-unit filtering dropped 14,680 valid labs -> added unit aliases and conversion handling.
  - `drug=` queries missed combination regimens -> switched to ingredient-level matching.
  - Initial synthetic fixtures inverted a valid refusal -> corrected test expectations/fixtures.
- **Human rejections & adaptations:** Dropped planned DuckDB/Spring Boot dependencies in favor of plain Java and SQLite for portability and zero-friction execution; added a Windows PowerShell runner (`run.bat`) and verified the `SelfTest` / dataset run flow after Git Bash classpath-separator friction.
