package com.example.expensetracker.repository;

import com.example.expensetracker.model.ExpenseSubmission;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExpenseSubmissionRepository extends JpaRepository<ExpenseSubmission, Long> {
    Optional<ExpenseSubmission> findByOwnerIdAndSyncId(String ownerId, String syncId);
}
