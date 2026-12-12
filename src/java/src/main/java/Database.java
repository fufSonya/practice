import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

final class Database {
    private Database() {
    }

    static Connection connect() throws SQLException {
        String url = System.getenv().getOrDefault(
                "DB_URL", "jdbc:postgresql://localhost:5432/water_quality");
        String user = System.getenv().getOrDefault("DB_USER", "postgres");
        String password = System.getenv("DB_PASSWORD");
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Задайте переменную окружения DB_PASSWORD.");
        }
        try {
            Class.forName("org.postgresql.Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("Не найден JDBC-драйвер PostgreSQL. Проверьте зависимости Maven.", e);
        }
        return DriverManager.getConnection(url, user, password);
    }
}
