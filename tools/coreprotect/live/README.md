# Placement history on a disposable Paper server

The test plugin changes blocks, calls CoreProtect rollback and restore, and shuts the server down. Use an isolated flat test world and a fresh database. Keep this probe out of regular server installations.

Compile the Java source with JDK 25, Paper 26.4.1 build 88, its libraries and the local CoreProtect JAR. Package the compiled classes and this directory’s `plugin.yml` in a temporary JAR. Install it alongside Mark and Mantle and CoreProtect. Leave the CoreProtect API and block logging enabled.

1. Set `database-type` to `duckdb` or `sqlite` and a non-default table prefix in CoreProtect. Launch the disposable server with `-Dmam.disposable.history=seed` before `-jar`. Check for the successful placement, rollback and restore messages, then `HISTORY PROBE COMPLETE seed`.
2. Reuse the world and database with `-Dmam.disposable.history=restart` within one hour. Look for `HISTORY PROBE COMPLETE restart`. The restart stage makes no new placements.
3. Repeat with a new test world and the other engine. For an upgrade test, seed with the previous seven JARs and CoreProtect 24.1-dev+af78ea0. Back up the stopped test instance, replace those JARs and repeat the restart stage twice.

The probe checks the real API, the site survey reader, a boundary position, another world and the rolled-back record. The scoped rollback must leave the nearby ice crystal untouched. A failed assertion also shuts the test server down. Check the completion markers before counting a run as successful.
