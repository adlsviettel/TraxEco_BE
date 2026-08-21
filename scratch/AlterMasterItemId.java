import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

public class AlterMasterItemId {
    public static void main(String[] args) {
        String url = "jdbc:sqlserver://192.168.1.245:1433;databaseName=DtradeProduction;encrypt=false";
        String user = "user_prog1";
        String pass = "tHBJ@eJd94mZ";

        try (Connection conn = DriverManager.getConnection(url, user, pass);
             Statement stmt = conn.createStatement()) {

            System.out.println("Altering rdml_item.master_item_id to allow NULL...");
            try {
                stmt.execute("ALTER TABLE rdml_item ALTER COLUMN master_item_id BIGINT NULL");
                System.out.println("Successfully altered rdml_item.master_item_id to NULL");
            } catch (Exception e) {
                System.err.println("Failed to alter rdml_item.master_item_id: " + e.getMessage());
                e.printStackTrace();
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
