import org.flywaydb.core.Flyway;
import java.nio.file.Path;

/** Keep the deployed history intact; V295 is the only permitted pending migration. */
class RunExternalOfficerMigration {
    public static void main(String[] args) {
        if(args.length!=4) throw new IllegalArgumentException("Expected JDBC URL, account, migration directory, validate/migrate");
        String password=System.getenv("HRMS_MIGRATION_PASSWORD");
        if(password==null) throw new IllegalStateException("Migration credential missing");
        Flyway flyway=Flyway.configure().dataSource(args[0],args[1],password)
            .locations("filesystem:"+Path.of(args[2]).toAbsolutePath().toString().replace('\\','/'))
            .target("295").ignoreMigrationPatterns("*:pending").cleanDisabled(true).load();
        flyway.validate();
        for(var migration:flyway.info().pending()) {
            if(migration.getVersion()==null || !"295".equals(migration.getVersion().toString())
                || !"V295__external_officers_and_reporting_authorities.sql".equals(migration.getScript()))
                throw new IllegalStateException("Unreviewed pending migration: "+migration.getScript());
        }
        if("validate".equals(args[3])) System.out.println("External-officer migration preflight passed.");
        else if("migrate".equals(args[3])) { flyway.migrate(); System.out.println("External-officer migration V295 completed."); }
        else throw new IllegalArgumentException("Expected validate or migrate");
    }
}
