import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

public class DBUpdater {
    public static void main(String[] args) {
        String url = "jdbc:sqlserver://192.168.1.245:1433;databaseName=DtradeProduction;encrypt=false";
        String user = "user_prog1";
        String pass = "tHBJ@eJd94mZ";

        try (Connection conn = DriverManager.getConnection(url, user, pass);
             Statement stmt = conn.createStatement()) {

            try {
                stmt.execute("ALTER TABLE rdml_item ADD lead_time VARCHAR(100)");
                System.out.println("Added lead_time to rdml_item");
            } catch (Exception e) {
                System.out.println("lead_time already exists or error: " + e.getMessage());
            }

            try {
                stmt.execute("ALTER TABLE rdml_item ADD holder NVARCHAR(255)");
                System.out.println("Added holder to rdml_item");
            } catch (Exception e) {
                System.out.println("holder already exists or error: " + e.getMessage());
            }

            try {
                stmt.execute("ALTER TABLE rdml_item_fabric ADD has_sy BIT");
                System.out.println("Added has_sy to rdml_item_fabric");
            } catch (Exception e) {
                System.out.println("has_sy already exists or error: " + e.getMessage());
            }

            try {
                stmt.execute("ALTER TABLE rdml_item_fabric ADD color_name NVARCHAR(255)");
                System.out.println("Added color_name to rdml_item_fabric");
            } catch (Exception e) {
                System.out.println("color_name already exists or error: " + e.getMessage());
            }

            try {
                stmt.execute("ALTER TABLE rdml_item_fabric ADD composition_detail NVARCHAR(MAX)");
                System.out.println("Added composition_detail to rdml_item_fabric");
            } catch (Exception e) {
                System.out.println("composition_detail already exists or error: " + e.getMessage());
            }

            try {
                stmt.execute("ALTER TABLE rdml_item_fabric ADD technology NVARCHAR(255)");
                System.out.println("Added technology to rdml_item_fabric");
            } catch (Exception e) {
                System.out.println("technology already exists or error: " + e.getMessage());
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
