import org.flywaydb.core.Flyway;
import java.nio.file.Path;

/** Targeted deployment: preserve deployed migrations and allow only the tour migration to be pending. */
class RunTourMigration {
    public static void main(String[] args) {
        if (args.length != 4) throw new IllegalArgumentException("Expected URL, account, migration directory and validate/migrate");
        String password = System.getenv("HRMS_MIGRATION_PASSWORD");
        if (password == null) throw new IllegalStateException("Migration password missing");
        Flyway flyway = Flyway.configure().dataSource(args[0], args[1], password)
            .locations("filesystem:" + Path.of(args[2]).toAbsolutePath().toString().replace('\\', '/'))
            .target("293").ignoreMigrationPatterns("*:pending").cleanDisabled(true).load();
        flyway.validate();
        for (var migration : flyway.info().pending()) {
            if (migration.getVersion() == null || !"293".equals(migration.getVersion().toString()))
                throw new IllegalStateException("Unexpected pending migration: " + migration.getScript() + ". Deploy its owning release first.");
            if (!"V293__tour_approval_workflow.sql".equals(migration.getScript()))
                throw new IllegalStateException("Version 293 belongs to another migration");
        }
        if ("validate".equals(args[3])) System.out.println("Tour migration preflight passed.");
        else if ("migrate".equals(args[3])) {
            flyway.migrate();
            System.out.println("Tour approval migration V293 completed.");
        } else throw new IllegalArgumentException("Expected validate or migrate");
    }
}
