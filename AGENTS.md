# Portal tests

- Run `./scripts/test-portal.sh` with JDK 21, system `mvn`, Python 3, and local `mariadb-install-db`, `mariadbd`, and `mariadb` binaries. Compose can stay stopped.
- Single test (Maven 3.9+): `MAVEN_ARGS='-Dtest=PortalTests#freshInstallSupportsRegistrationAndLogin' ./scripts/test-portal.sh`. The script ignores positional arguments.
- Use `@PortalTest` for Spring integration tests. It points both JDBC and Flyway at the disposable database provisioned by the script. Plain `./mvnw test` lacks `NGO_TEST_PORT` and `NGO_TEST_PASSWORD`.
- The script compiles a fresh copy of `pom.xml` and `src` to avoid stale IDE-generated Lombok classes. Reports land in `target/surefire-reports/`.

# Deployment

- Use `./scripts/portal` for production; bare Compose loads dev settings. Validate with `./scripts/portal config -q`. See `README.md` for proxy networking, backups and recovery.

# Local development

- `docker compose up --build` loads the dev override (app `:8080`, MariaDB `:3306`). For `./mvnw spring-boot:run` on the host, set `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` even with the `dev` profile. Media probing needs `ffprobe` on `PATH`.
- Flyway runs at startup. Add schema changes as new `V…__*.sql` files under `src/main/resources/db/migration/`. For DAO calls to `sp_*`, check the matching `repeatable/procedures/R__sp_*.sql` there and keep parameters and result columns aligned with Java.
