package com.example.expensetracker.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "expense_submission", uniqueConstraints = @UniqueConstraint(
    name = "uq_expense_submission_owner_sync", columnNames = {"owner_id", "sync_id"}))
@Getter
@NoArgsConstructor
public class ExpenseSubmission {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "owner_id", nullable = false)
    private String ownerId;

    @Column(name = "sync_id", nullable = false, length = 36)
    private String syncId;

    @Column(name = "expense_id", nullable = false)
    private Long expenseId;

    public ExpenseSubmission(String ownerId, String syncId, Long expenseId) {
        this.ownerId = ownerId;
        this.syncId = syncId;
        this.expenseId = expenseId;
    }
}
