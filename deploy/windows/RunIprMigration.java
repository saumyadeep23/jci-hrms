import org.flywaydb.core.Flyway;
import java.nio.file.Path;

/** Validates the deployed migration chain; only the additive IPR migration may be pending. */
class RunIprMigration {
    public static void main(String[] args) {
        if(args.length!=4)throw new IllegalArgumentException("Expected JDBC URL, account, migration directory, validate/migrate");
        String password=System.getenv("HRMS_MIGRATION_PASSWORD");
        if(password==null)throw new IllegalStateException("Migration credential missing");
        Flyway flyway=Flyway.configure().dataSource(args[0],args[1],password)
            .locations("filesystem:"+Path.of(args[2]).toAbsolutePath().toString().replace('\\','/'))
            .target("294").ignoreMigrationPatterns("*:pending").cleanDisabled(true).load();
        flyway.validate();
        for(var migration:flyway.info().pending()) {
            if(migration.getVersion()==null || !"294".equals(migration.getVersion().toString())
                || !"V294__ipr_annual_returns.sql".equals(migration.getScript()))
                throw new IllegalStateException("Unexpected pending migration: "+migration.getScript()+". Deploy its owning release first.");
        }
        if("validate".equals(args[3]))System.out.println("IPR migration preflight passed.");
        else if("migrate".equals(args[3])){flyway.migrate();System.out.println("IPR migration V294 completed.");}
        else throw new IllegalArgumentException("Expected validate or migrate");
    }
}
