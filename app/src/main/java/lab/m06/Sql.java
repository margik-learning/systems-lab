package lab.m06;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

final class Sql {
    static int update(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps.executeUpdate();
        }
    }
}
