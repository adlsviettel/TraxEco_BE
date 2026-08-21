import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

public class QueryYardage {
    public static void main(String[] args) {
        String url = "jdbc:sqlserver://192.168.1.245:1433;databaseName=DtradeProduction;encrypt=false";
        String user = "user_prog1";
        String pass = "tHBJ@eJd94mZ";

        try (Connection conn = DriverManager.getConnection(url, user, pass);
             Statement stmt = conn.createStatement()) {

            System.out.println("Querying YARDAGE items...");
            ResultSet rs = stmt.executeQuery("SELECT TOP 10 id, name, parent_id, item_type, item_code FROM rdml_item WHERE item_type = 'YARDAGE' ORDER BY id DESC");
            while (rs.next()) {
                System.out.println(String.format("id: %d | name: %s | parent_id: %s | item_type: %s | item_code: %s",
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getString("parent_id"),
                        rs.getString("item_type"),
                        rs.getString("item_code")
                ));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
