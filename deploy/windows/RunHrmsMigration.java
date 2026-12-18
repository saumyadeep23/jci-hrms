import org.flywaydb.core.Flyway;
import java.nio.file.Path;

/** One-shot deployment migration; never starts the application with administrator credentials. */
class RunHrmsMigration {
    public static void main(String[] args) {
        if (args.length != 3 && args.length != 4) throw new IllegalArgumentException("Expected database URL, user, migration directory, and optional target version");
        String target = args.length == 4 ? args[3] : "284";
        if (!target.matches("[0-9]+(?:[._][0-9]+)*")) throw new IllegalArgumentException("Target version must contain numeric version components");
        String password = System.getenv("HRMS_MIGRATION_PASSWORD");
        if (password == null) throw new IllegalStateException("Migration password was not provided");
        Flyway.configure()
                .dataSource(args[0], args[1], password)
                .locations("filesystem:" + Path.of(args[2]).toAbsolutePath().toString().replace('\\', '/'))
                .target(target)
                .cleanDisabled(true)
                .load()
                .migrate();
        System.out.println("Flyway migration to V" + target + " completed.");
    }
}
