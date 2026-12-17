package com.example.expensetracker.config;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class InitializingDataSourceTest {
    @Test
    void failedInitializationCanBeRetriedByConcurrentCallers() throws Exception {
        DataSource target = mock(DataSource.class);
        AtomicInteger attempts = new AtomicInteger();
        InitializingDataSource source = new InitializingDataSource(target, () -> {
            if (attempts.incrementAndGet() == 1) throw new IllegalStateException("Unavailable");
        });
        assertThatThrownBy(source::getConnection).hasMessage("Unavailable");
        verifyNoInteractions(target);

        var workers = Executors.newFixedThreadPool(4);
        var start = new CountDownLatch(1);
        try {
            var tasks = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 4; i++) {
                tasks.add(workers.submit(() -> {
                    start.await();
                    return source.getConnection();
                }));
            }
            start.countDown();
            for (var task : tasks) task.get(5, TimeUnit.SECONDS);
        } finally {
            workers.shutdownNow();
        }

        assertThat(attempts.get()).isEqualTo(2);
        verify(target, times(4)).getConnection();
    }
}
