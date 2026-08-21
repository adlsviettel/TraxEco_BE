import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

public class AlterColumn {
    public static void main(String[] args) {
        String url = "jdbc:sqlserver://192.168.1.245:1433;databaseName=DtradeProduction;encrypt=false";
        String user = "user_prog1";
        String pass = "tHBJ@eJd94mZ";

        try (Connection conn = DriverManager.getConnection(url, user, pass);
             Statement stmt = conn.createStatement()) {

            System.out.println("Altering columns to allow NULL...");
            try {
                stmt.execute("ALTER TABLE rdml_item ALTER COLUMN name NVARCHAR(255) NULL");
                System.out.println("Successfully altered rdml_item.name to NULL");
            } catch (Exception e) {
                System.err.println("Failed to alter rdml_item.name: " + e.getMessage());
            }

            try {
                stmt.execute("ALTER TABLE rdml_master_item ALTER COLUMN name NVARCHAR(255) NULL");
                System.out.println("Successfully altered rdml_master_item.name to NULL");
            } catch (Exception e) {
                System.err.println("Failed to alter rdml_master_item.name: " + e.getMessage());
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
