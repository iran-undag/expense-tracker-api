package com.example.expensetracker.service;

import static org.springframework.http.HttpStatus.CONFLICT;

import com.example.expensetracker.model.Expense;
import com.example.expensetracker.model.ExpenseSubmission;
import com.example.expensetracker.repository.ExpenseRepository;
import com.example.expensetracker.repository.ExpenseSubmissionRepository;
import com.example.expensetracker.security.UserDataScope;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class ExpenseSyncService {
    private final ExpenseSubmissionRepository submissions;
    private final ExpenseRepository expenses;
    private final ExpenseService expenseService;
    private final TransactionTemplate transaction;

    public Expense submit(UserDataScope scope, UUID syncId, Expense draft) {
        String key = syncId.toString();
        try {
            return transaction.execute(status -> submissions.findByOwnerIdAndSyncId(scope.ownerId(), key)
                .map(this::existingExpense)
                .orElseGet(() -> {
                    draft.setSyncId(key);
                    Expense saved = expenseService.saveExpense(scope, draft);
                    submissions.saveAndFlush(new ExpenseSubmission(scope.ownerId(), key, saved.getId()));
                    return saved;
                }));
        } catch (DataIntegrityViolationException conflict) {
            // A concurrent submission can win the unique constraint. Its expense was committed
            // with the key, and the losing transaction rolled back its own expense.
            return submissions.findByOwnerIdAndSyncId(scope.ownerId(), key)
                .map(this::existingExpense)
                .orElseThrow(() -> conflict);
        }
    }

    private Expense existingExpense(ExpenseSubmission submission) {
        return expenses.findByIdAndUserid(submission.getExpenseId(), submission.getOwnerId())
            .orElseThrow(() -> new ResponseStatusException(CONFLICT, "The synced expense was deleted."));
    }
}
