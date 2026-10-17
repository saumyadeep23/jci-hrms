import java.sql.*;
public class V215MigrationProbe {
  public static void main(String[] args) throws Exception {
    try (Connection c=DriverManager.getConnection("jdbc:postgresql://localhost:5432/jcihrms","jcihrms_admin","changeme");
         Statement s=c.createStatement(); ResultSet r=s.executeQuery("select installed_rank, version, description, success from flyway_schema_history order by installed_rank desc limit 5")) {
      while(r.next()) System.out.println(r.getInt(1)+"|"+r.getString(2)+"|"+r.getString(3)+"|"+r.getBoolean(4));
    }
  }
}
