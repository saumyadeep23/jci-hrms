package in.gov.jci.hrms.testsupport;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * FAIL-CLOSED safety rules for automated integration tests: the resolved JDBC database must be an isolated, disposable one (name {@code jcihrms_it_<suffix>},
 * as created by {@link IsolatedPostgres}); the shared development database {@code jcihrms} - and anything else - is refused before any fixture can be written.
 * The database name is PARSED from the JDBC URL (host, port, credentials, query parameters and case are all irrelevant), so localhost / 127.0.0.1 / parameters cannot
 * bypass it. Applied to every DataSource in a test context by {@link TestDataSourceGuardConfiguration}. TEST-SCOPE only.
 */
public final class TestDatabaseGuard {
    static final Pattern URL = Pattern.compile("^jdbc:postgresql://(?:[^/@]*@)?([^/:?;]+)(?::\\d+)?/([^?;/]+).*$", Pattern.CASE_INSENSITIVE);
    static final Pattern APPROVED = Pattern.compile("^jcihrms_it_[a-z0-9_]+$");
    private static final Set<String> PRODUCTION_LIKE_PROFILES = Set.of("prod", "production", "staging", "stage", "dev", "development");

    private TestDatabaseGuard() { }

    /** Throws unless {@code jdbcUrl} names an approved disposable database. Never echoes credentials - only the database name. */
    public static void verify(String jdbcUrl) {
        String db = databaseName(jdbcUrl);
        if (db == null || !APPROVED.matcher(db).matches()) {
            throw new IllegalStateException("INTEGRATION TEST SAFETY ABORT: Datasource points to protected or non-disposable database '" + (db == null ? "<unrecognised datasource>" : db)
                    + "'. Use the isolated Testcontainers datasource (database jcihrms_it_*); the shared development database 'jcihrms' must never be used by tests.");
        }
    }

    /** A test context activated with a development / staging / production profile is refused: it would resolve real configuration. */
    public static void verifyProfiles(String[] activeProfiles) {
        for (String p : activeProfiles == null ? new String[0] : activeProfiles) {
            if (PRODUCTION_LIKE_PROFILES.contains(p.toLowerCase(Locale.ROOT))) {
                throw new IllegalStateException("INTEGRATION TEST SAFETY ABORT: profile '" + p + "' is active in a test context (active: " + Arrays.toString(activeProfiles)
                        + "). Integration tests run only with the 'test' profile.");
            }
        }
    }

    static String databaseName(String jdbcUrl) {
        if (jdbcUrl == null) return null;
        Matcher m = URL.matcher(jdbcUrl.trim());
        return m.matches() ? m.group(2).toLowerCase(Locale.ROOT) : null;
    }
}
