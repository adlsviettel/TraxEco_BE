import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

public class QueryColumns {
    public static void main(String[] args) {
        String url = "jdbc:sqlserver://192.168.1.245:1433;databaseName=DtradeProduction;encrypt=false";
        String user = "user_prog1";
        String pass = "tHBJ@eJd94mZ";

        try (Connection conn = DriverManager.getConnection(url, user, pass);
             Statement stmt = conn.createStatement()) {

            System.out.println("--- rdml_item columns ---");
            ResultSet rs = stmt.executeQuery(
                "SELECT COLUMN_NAME, IS_NULLABLE, DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'rdml_item'"
            );
            while (rs.next()) {
                System.out.println(String.format("%s: %s (%s)",
                    rs.getString("COLUMN_NAME"),
                    rs.getString("IS_NULLABLE"),
                    rs.getString("DATA_TYPE")
                ));
            }

            System.out.println("--- rdml_master_item columns ---");
            rs = stmt.executeQuery(
                "SELECT COLUMN_NAME, IS_NULLABLE, DATA_TYPE FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME = 'rdml_master_item'"
            );
            while (rs.next()) {
                System.out.println(String.format("%s: %s (%s)",
                    rs.getString("COLUMN_NAME"),
                    rs.getString("IS_NULLABLE"),
                    rs.getString("DATA_TYPE")
                ));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
