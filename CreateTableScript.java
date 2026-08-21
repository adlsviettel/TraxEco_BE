import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

public class CreateTableScript {
    public static void main(String[] args) {
        String url = "jdbc:sqlserver://192.168.1.245:1433;databaseName=DtradeProduction;encrypt=false";
        String user = "user_prog1";
        String pass = "tHBJ@eJd94mZ";

        try (Connection conn = DriverManager.getConnection(url, user, pass);
             Statement stmt = conn.createStatement()) {

            String createTableSql = "CREATE TABLE TCC_MachineTemplates (" +
                    "Id INT IDENTITY(1,1) PRIMARY KEY," +
                    "Factory NVARCHAR(100) NOT NULL," +
                    "MachineType NVARCHAR(100) NOT NULL," +
                    "MachineDimension NVARCHAR(100) NOT NULL," +
                    "IsActive BIT DEFAULT 1" +
                    ")";
            
            stmt.execute(createTableSql);
            System.out.println("Table TCC_MachineTemplates created successfully!");
            
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
