package com.example.expensetracker.config;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

final class InitializingDataSource extends DelegatingDataSource {
    private final Runnable initialize;
    private boolean ready;
    private boolean initializing;

    InitializingDataSource(DataSource target, Runnable initialize) {
        super(target);
        this.initialize = initialize;
    }

    private synchronized void ensureReady() {
        // Hibernate validation borrows a connection on this same thread.
        // Other callers wait on the monitor until migration and validation finish.
        if (ready || initializing) return;
        initializing = true;
        try {
            initialize.run();
            ready = true;
        } finally {
            initializing = false;
        }
    }

    @Override
    public Connection getConnection() throws SQLException {
        ensureReady();
        return super.getConnection();
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        ensureReady();
        return super.getConnection(username, password);
    }
}
