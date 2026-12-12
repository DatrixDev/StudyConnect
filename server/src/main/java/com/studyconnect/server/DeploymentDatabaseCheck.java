package com.studyconnect.server;

import com.studyconnect.server.model.database.DatabaseConnection;
import java.sql.Connection;

/** Deployment probe: reads connection state only; never applies SQL or migrations. */
public final class DeploymentDatabaseCheck {
    public static void main(String[] args) {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setReadOnly(true);
            if (!connection.isValid(3)) throw new IllegalStateException("Invalid connection");
            System.out.println("Database connection: OK");
        } catch (Exception exception) {
            System.err.println("Database connection check failed; inspect local DB configuration.");
            System.exit(1);
        }
    }
}
