package com.example.expensetracker.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.expensetracker.model.Expense;
import com.example.expensetracker.security.UserDataScope;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("dev")
class ExpenseSyncServiceIntegrationTest {
    @Autowired private ExpenseSyncService sync;
    @Autowired private ExpenseService expenses;

    @Test
    void concurrentMobileRetriesShareOneExpenseIdAcrossAnIndependentWebSave() throws Exception {
        var owner = UserDataScope.personal("sync-owner");
        var key = UUID.randomUUID();
        var webExpense = expenses.saveExpense(owner, draft());
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                start.await();
                return sync.submit(owner, key, draft());
            });
            var retry = executor.submit(() -> {
                start.await();
                return sync.submit(owner, key, draft());
            });
            start.countDown();
            var firstExpense = first.get(10, TimeUnit.SECONDS);
            assertThat(retry.get(10, TimeUnit.SECONDS).getId()).isEqualTo(firstExpense.getId());
            assertThat(firstExpense.getId()).isNotEqualTo(webExpense.getId());
            assertThat(firstExpense.getSyncId()).isEqualTo(key.toString());
            assertThat(expenses.getAllExpenses(owner, null, Pageable.unpaged()).getContent())
                .extracting(Expense::getId)
                .containsExactlyInAnyOrder(webExpense.getId(), firstExpense.getId());
            assertThat(sync.submit(UserDataScope.personal("other-sync-owner"), key, draft()).getId())
                .isNotEqualTo(firstExpense.getId());

            expenses.deleteExpense(firstExpense.getId(), owner);
            assertThatThrownBy(() -> sync.submit(owner, key, draft()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("deleted");
        } finally {
            executor.shutdownNow();
        }
    }

    private Expense draft() {
        return Expense.builder().description("Coffee").amount(new BigDecimal("40.00")).build();
    }
}
