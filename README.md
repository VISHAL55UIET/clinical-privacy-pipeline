# Mini Clinical Data Platform

Turns four raw clinical CSV files into one de-identified SQLite store with a count-only query API.
Needs Java 21+ and, on the first run, internet to fetch two jars.

## Run (one command)

On Windows PowerShell or cmd use `.\run.bat` in place of `./run.sh`.

    ./run.sh <data-folder>               # ingest, clean, de-identify, report, answer
    ./run.sh <data-folder> --serve 8080  # also start the count API on localhost
    ./run.sh test                        # synthetic bad-input tests

Output: `out/clinical.db` (includes the `rejected` table) and `out/report.txt`.
`.pseudonym.key` keeps made-up IDs stable between runs. Never share or commit it.
The project also opens in IntelliJ through `pom.xml`.

## Query API

    /count?diagnosis=44054006
    /count?drug=metformin&diagnosis=44054006
    /count?lab=4548-4&op=gt&value=9

Filters are combined with AND. A refusal looks the same to the caller; the reason is printed on the server console.

## Checks

- `test/SelfTest.java`: bad inputs on synthetic data, and the same answer with and without date shifting.
- `test/Verify.java <data-folder>`: recomputes the research answer from the raw files.
- `test/FindAttack.java`: after a run, finds a real differencing attack to try on the API.

Data: Coherent Data Set, MITRE, CC BY 4.0. Not included in this repository.
