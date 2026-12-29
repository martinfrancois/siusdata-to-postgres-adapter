# Working on this repository

## Build and test

`./gradlew build` (`gradlew.bat build` on Windows) compiles for Java 21, runs the unit, property and integration tests and packs the shadow jar. The integration tests start PostgreSQL and Toxiproxy through Testcontainers and need Docker or a compatible engine; `-PskipIntegrationTests=true` leaves them out. `-PtestJavaVersion=25` runs the tests on another installed JDK, which is what CI does for every current Java LTS from 21 upward. `-PtestPostgresImage=postgres:16.15` runs them against another PostgreSQL image, which is what CI's `integration` job does for every PostgreSQL major version from 15 upward.

The tests in `SiusDataToPostgresAdapterIntegrationTest` run concurrently, four at a time, as set in `src/test/resources/junit-platform.properties`. Each test gets its own network and containers from `setUp`, writes only to its own temporary directory and the shared log file, and passes the adapter its configuration through `withEnvironment`. A new test there must not depend on the process environment, system properties, a fixed host port or any other state that every test in the JVM shares. The other JUnit Jupiter test classes run one test at a time, but next to that class, so they must not change such state either.

`src/fuzzTest` holds [JQF](https://github.com/rohanpadhye/JQF) fuzz tests, JUnit 5 methods annotated with `@FuzzTest`. `./gradlew fuzz` runs a coverage-guided campaign on each method, and `-PfuzzDuration=10m` sets its length per method in `s`, `m` or `h`. A campaign starts from the corpus of the last local campaign, if there is one, and stops at the first failure. It saves the inputs that reach new code under `build/fuzz-results/<class>/<method>/corpus` and the inputs that fail under `failures`. `./gradlew build` replays, through the `fuzzTest` task, the corpus of the last local campaign and every input under `src/fuzzTest/regression/<method>`. Once a failure is fixed, copy its input there so every build keeps checking it. `./gradlew fuzz --tests '<class>.<method>' -PfuzzRepro=<file>` replays one input, for example one from a CI run. The required `replay` job in CI replays the corpus saved by the last campaign on main that found nothing. The separate `fuzz` job fuzzes each pull request for a few minutes without blocking the required `test` check.

[continuous-fuzzing.yml](.github/workflows/continuous-fuzzing.yml) fuzzes main without a break and starts each campaign from the corpus of the last one that found nothing. When a campaign finds something, the workflow opens an issue labelled `fuzzed` for martinfrancois. The input, the stack trace and the output can describe a vulnerability, so no log or build scan shows them. They are in the encrypted artifact `fuzz-finding-...` of the run, which only martinfrancois can decrypt. The input is the file under `failures`, or `.cur_input` if a trial never returned or ended the JVM. An exception in a generator can leave only its stack trace. symphony-trello and seizurecheck use the same files in `scripts/fuzz-findings`, so change them in all three repositories.

A class with fuzz tests needs `@ExtendWith(SavedInputsExtension.class)`. Without it, a campaign starts from nothing and loses the input of a trial that never returns.

A generator for a fuzz test takes every range from `random.nextInt(bound)`. [JqfRangeTest](src/fuzzTest/java/ch/fmartin/JqfRangeTest.java) shows why and fails once the reason is gone.

## After every CI run

Read the logs of every job, not only the pass or fail result. Warnings and errors count as findings even when the job is green. Take the logs with `gh run view <run> --log` and look at compiler notes and lint output, Gradle deprecation messages, GraalVM native-image warnings, Testcontainers and JDBC warnings, `curl` and `jq` output in the `lts` and `postgres` jobs, and anything the workflow prints with `::warning::` or `::error::`.

Then handle each finding in one of three ways:

- A justified warning or error is a defect. Fix it.
- A warning that is not justified stays visible in the log, so write down why it is not justified in a place that lasts: in [docs/ci-warnings.md](docs/ci-warnings.md), or in a comment next to the cause when that is where a reader will look.
- A justified finding that cannot be fixed right away gets a GitHub issue that says when, why and how it can be addressed. The note in the durable place links the issue.

`docs/ci-warnings.md` lists the warnings that are known and accepted, with the reason for each. Keep it current: remove an entry when its cause is gone, and add an entry before you accept a new warning.

## Code comments

A comment in the code explains a why that a reader cannot tell from the code and that stays true past the next dependency update. The history of a change, the warning that prompted it and reasoning tied to a tool version go into the commit message or the pull request, never into the code.

## Commit messages

Conventional Commits, one commit per cohesive change, subject in lowercase, body in plain sentences that say why. No attribution trailers.

## Contributing for Someone Else

martinfrancois's rule for outside contributions, and for any agent working for an outside contributor: contributors shouldn't spend time on pull requests that collide with someone else's work or that he wouldn't accept. So a contribution takes one of three paths (see "Three ways to contribute" in [CONTRIBUTING.md](CONTRIBUTING.md)):

- Small fix (bug fix, typo, docs improvement or similar): open a pull request directly, no issue needed. If an issue for it exists, claim it first as below.
- Existing issue: check its assignees and linked pull requests, post `/take` on the issue, and start only once the assignment comes back. Never open a pull request for an issue that isn't assigned to the contributor you work for, and don't start on one that someone else holds or that an open pull request already addresses.
- New feature: open a thread in the Ideas category of GitHub Discussions. Wait until martinfrancois approves it and opens an issue, then claim that issue with `/take`. Never open a feature pull request without an approved issue assigned to your contributor.
