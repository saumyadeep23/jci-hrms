package in.gov.jci.hrms.testsupport;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The fail-closed database guard needs no database and no Docker: it judges the database name parsed from the JDBC URL. */
class TestDatabaseGuardTest {
    @Test void aRandomIsolatedTestcontainersDatabaseIsAccepted() {
        assertThatCode(() -> TestDatabaseGuard.verify("jdbc:postgresql://localhost:53211/jcihrms_it_3fa9c01b22de?loggerLevel=OFF&serverTimezone=UTC")).doesNotThrowAnyException();
        assertThatCode(() -> TestDatabaseGuard.verify("jdbc:postgresql://127.0.0.1/jcihrms_it_run42")).doesNotThrowAnyException();
    }

    @Test void theSharedDevDatabaseIsRejected_whateverTheHostOrParameters() {
        for (String url : new String[] {
                "jdbc:postgresql://localhost:5432/jcihrms",
                "jdbc:postgresql://localhost:5432/jcihrms?serverTimezone=UTC",
                "jdbc:postgresql://127.0.0.1:5432/jcihrms",
                "jdbc:postgresql://127.0.0.1/jcihrms?currentSchema=public&ssl=false",
                "jdbc:postgresql://LOCALHOST:5433/JCIHRMS",
                "jdbc:postgresql://db.internal:5432/jcihrms;x=y",
                "jdbc:postgresql://jcihrms_admin:secret@localhost:5432/jcihrms?user=x&database=jcihrms_it_abc",
                "jdbc:postgresql://localhost:5432/jcihrms?database=jcihrms_it_abc"}) {
            assertThatThrownBy(() -> TestDatabaseGuard.verify(url)).as(url).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("INTEGRATION TEST SAFETY ABORT").hasMessageContaining("'jcihrms'");
        }
    }

    @Test void everythingThatIsNotAnIsolatedTestDatabaseFailsClosed() {
        for (String url : new String[] {"jdbc:postgresql://localhost:5432/jcihrms_test", "jdbc:postgresql://localhost:5432/jcihrms_prod", "jdbc:postgresql://localhost:5432/postgres",
                "jdbc:postgresql://localhost:5432/jcihrms_it_", "jdbc:postgresql://[::1]:5432/jcihrms", "jdbc:h2:mem:jcihrms_it_x", "", "not a url"}) {
            assertThatThrownBy(() -> TestDatabaseGuard.verify(url)).as(url).isInstanceOf(IllegalStateException.class).hasMessageContaining("INTEGRATION TEST SAFETY ABORT");
        }
        assertThatThrownBy(() -> TestDatabaseGuard.verify(null)).hasMessageContaining("unrecognised datasource");
    }

    @Test void developmentAndProductionLikeProfilesAreRefused_theTestProfileIsNot() {
        for (String profile : new String[] {"dev", "prod", "production", "staging", "PROD"}) {
            assertThatThrownBy(() -> TestDatabaseGuard.verifyProfiles(new String[] {"test", profile})).as(profile).hasMessageContaining("INTEGRATION TEST SAFETY ABORT").hasMessageContaining("only with the 'test' profile");
        }
        assertThatCode(() -> TestDatabaseGuard.verifyProfiles(new String[] {"test"})).doesNotThrowAnyException();
        assertThatCode(() -> TestDatabaseGuard.verifyProfiles(new String[] {})).doesNotThrowAnyException();
    }

    @Test void theFailureNeverExposesCredentials() {
        assertThatThrownBy(() -> TestDatabaseGuard.verify("jdbc:postgresql://jcihrms_admin:Sup3rSecret@localhost:5432/jcihrms?password=Sup3rSecret&user=jcihrms_admin"))
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("Sup3rSecret").doesNotContain("password").doesNotContain("jcihrms_admin"));
    }
}
