package com.example.expensetracker.controller;

import com.example.expensetracker.dto.ExpenseCreateRequestDto;
import com.example.expensetracker.dto.ExpenseMapper;
import com.example.expensetracker.dto.ExpenseResponseDto;
import com.example.expensetracker.dto.PageResponseDto;
import com.example.expensetracker.exception.InvalidSortPropertyException;
import com.example.expensetracker.demo.quota.DemoMutationExecutor;
import com.example.expensetracker.demo.quota.DemoQuotaReservationService;
import com.example.expensetracker.demo.session.DemoSessionException;
import com.example.expensetracker.model.Expense;
import com.example.expensetracker.security.CurrentUserService;
import com.example.expensetracker.security.UserDataScope;
import com.example.expensetracker.service.ExpenseFilterCriteria;
import com.example.expensetracker.service.ExpenseService;
import com.example.expensetracker.service.ExpenseSyncService;
import com.example.expensetracker.service.ReceiptProcessor;
import com.example.expensetracker.service.ReceiptCategoryNormalizer;
import com.example.expensetracker.service.RecurringExpenseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/expenses")
@RequiredArgsConstructor
@Slf4j
@Tag(
    name = "Expense Management",
    description = "Endpoints for managing and analyzing expense records"
)
@SecurityRequirement(name = "Bearer Authentication")
public class ExpenseController {

    private static final List<String> ALLOWED_SORT_PROPERTIES = List.of(
        "id",
        "description",
        "amount",
        "date",
        "category",
        "userid"
    );

    private final ExpenseService expenseService;
    private final ExpenseSyncService expenseSyncService;
    private final ReceiptProcessor receiptProcessor;
    private final ReceiptCategoryNormalizer receiptCategoryNormalizer;
    private final CurrentUserService currentUserService;
    private final RecurringExpenseService recurringExpenseService;
    private final DemoMutationExecutor mutationExecutor;
    private final DemoQuotaReservationService reservationService;

    @PostMapping
    @Operation(
        summary = "Create a new expense",
        description = "Creates a manual expense entry in the database"
    )
    @ApiResponse(
        responseCode = "200",
        description = "Expense created successfully"
    )
    public ResponseEntity<ExpenseResponseDto> createExpense(
        @Valid @RequestBody ExpenseCreateRequestDto request,
        Authentication authentication
    ) {
        log.info("Received request to create expense: {}", request);
        UserDataScope scope = currentUserService.getDataScope(authentication);
        Expense expenseEntity = ExpenseMapper.toEntity(request);
        Expense savedExpense = mutationExecutor.execute(
            authentication, 1, () -> expenseService.saveExpense(scope, expenseEntity));
        return ResponseEntity.ok(ExpenseMapper.toDto(savedExpense));
    }

    @PostMapping("/sync")
    @Operation(summary = "Save a queued expense once per account and sync ID")
    public ResponseEntity<ExpenseResponseDto> syncExpense(
        @RequestParam UUID syncId,
        @Valid @RequestBody ExpenseCreateRequestDto request,
        Authentication authentication
    ) {
        UserDataScope scope = currentUserService.getDataScope(authentication);
        if (scope.demo()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Sync requires a personal account.");
        }
        Expense expense = expenseSyncService.submit(scope, syncId, ExpenseMapper.toEntity(request));
        return ResponseEntity.ok(ExpenseMapper.toDto(expense));
    }

    @GetMapping
    @Operation(
        summary = "Get all expenses",
        description = "Returns a list of all expense records"
    )
    public ResponseEntity<PageResponseDto<ExpenseResponseDto>> getAllExpenses(
        @RequestParam(required = false) @DateTimeFormat(
            iso = DateTimeFormat.ISO.DATE
        ) LocalDate fromDate,
        @RequestParam(required = false) @DateTimeFormat(
            iso = DateTimeFormat.ISO.DATE
        ) LocalDate toDate,
        @RequestParam(required = false) String category,
        @RequestParam(required = false) BigDecimal minAmount,
        @RequestParam(required = false) BigDecimal maxAmount,
        @RequestParam(required = false) String query,
        @PageableDefault(
            size = 10,
            sort = {"date", "id"},
            direction = Sort.Direction.DESC
        ) Pageable pageable,
        Authentication authentication
    ) {
        validateSortProperties(pageable);
        UserDataScope scope = currentUserService.getDataScope(authentication);
        recurringExpenseService.generateDueExpenses(scope, LocalDate.now());
        return ResponseEntity.ok(
            PageResponseDto.fromPage(
                expenseService.getAllExpenses(
                    scope,
                    new ExpenseFilterCriteria(
                        fromDate,
                        toDate,
                        category,
                        minAmount,
                        maxAmount,
                        query
                    ),
                    pageable
                ),
                ExpenseMapper::toDto
            )
        );
    }

    @GetMapping("/{id}")
    @Operation(
        summary = "Get expense by ID",
        description = "Returns a single expense record by its unique ID"
    )
    @ApiResponse(responseCode = "200", description = "Found the expense")
    @ApiResponse(responseCode = "404", description = "Expense not found")
    public ResponseEntity<ExpenseResponseDto> getExpenseById(
        @PathVariable Long id,
        Authentication authentication
    ) {
        UserDataScope scope = currentUserService.getDataScope(authentication);
        recurringExpenseService.generateDueExpenses(scope, LocalDate.now());
        return expenseService
            .getExpenseById(id, scope)
            .map(ExpenseMapper::toDto)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    @PutMapping("/{id}")
    @Operation(
        summary = "Update an expense",
        description = "Updates an existing expense entry"
    )
    public ResponseEntity<ExpenseResponseDto> updateExpense(
        @PathVariable Long id,
        @Valid @RequestBody ExpenseCreateRequestDto request,
        Authentication authentication
    ) {
        try {
            UserDataScope scope = currentUserService.getDataScope(authentication);
            Expense updatedExpense = mutationExecutor.execute(authentication, 1, () ->
                expenseService.updateExpense(id, scope, ExpenseMapper.toEntity(request)));
            return ResponseEntity.ok(ExpenseMapper.toDto(updatedExpense));
        } catch (DemoSessionException e) {
            throw e;
        } catch (RuntimeException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/{id}")
    @Operation(
        summary = "Delete an expense",
        description = "Deletes an existing expense entry"
    )
    public ResponseEntity<Void> deleteExpense(
        @PathVariable Long id,
        Authentication authentication
    ) {
        try {
            UserDataScope scope = currentUserService.getDataScope(authentication);
            mutationExecutor.execute(authentication, 1, () -> {
                expenseService.deleteExpense(id, scope);
                return null;
            });
            return ResponseEntity.noContent().build();
        } catch (DemoSessionException e) {
            throw e;
        } catch (RuntimeException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/date/{date}")
    public ResponseEntity<List<ExpenseResponseDto>> getExpensesByDate(
        @PathVariable @DateTimeFormat(
            iso = DateTimeFormat.ISO.DATE
        ) LocalDate date,
        Authentication authentication
    ) {
        UserDataScope scope = currentUserService.getDataScope(authentication);
        recurringExpenseService.generateDueExpenses(scope, LocalDate.now());
        return ResponseEntity.ok(
            ExpenseMapper.toDtoList(
                expenseService.getExpensesByDate(date, scope)
            )
        );
    }

    @GetMapping("/month/{year}/{month}/total")
    public ResponseEntity<BigDecimal> getTotalExpensesForMonth(
        @PathVariable int year,
        @PathVariable int month,
        Authentication authentication
    ) {
        UserDataScope scope = currentUserService.getDataScope(authentication);
        recurringExpenseService.generateDueExpenses(scope, LocalDate.now());
        return ResponseEntity.ok(
            expenseService.getTotalExpensesForMonth(year, month, scope)
        );
    }

    @GetMapping("/month/{year}/{month}")
    public ResponseEntity<
        PageResponseDto<ExpenseResponseDto>
    > getExpensesForMonth(
        @PathVariable int year,
        @PathVariable int month,
        @PageableDefault(
            size = 10,
            sort = "date",
            direction = Sort.Direction.DESC
        ) Pageable pageable,
        Authentication authentication
    ) {
        UserDataScope scope = currentUserService.getDataScope(authentication);
        recurringExpenseService.generateDueExpenses(scope, LocalDate.now());
        return ResponseEntity.ok(
            PageResponseDto.fromPage(
                expenseService.getExpensesForMonth(
                    year,
                    month,
                    scope,
                    pageable
                ),
                ExpenseMapper::toDto
            )
        );
    }

    @PostMapping(value = "/receipt", consumes = "multipart/form-data")
    @Operation(
        summary = "Process receipt image",
        description = "Extracts expense data from a receipt image using AI"
    )
    @ApiResponse(
        responseCode = "200",
        description = "Receipt processed successfully"
    )
    public ResponseEntity<ExpenseResponseDto> processReceipt(
        @Parameter(
            description = "The receipt image file (JPG/PNG)"
        ) @RequestParam("image") MultipartFile image,
        Authentication authentication
    ) {
        log.info(
            "Received request to process receipt: {}",
            image.getOriginalFilename()
        );
        UUID reservationId = reservationService.reserve(authentication, 1);
        boolean finalized = false;
        try {
            UserDataScope scope = currentUserService.getDataScope(authentication);
            List<String> activeCategoryNames = receiptCategoryNormalizer.getActiveCategoryNames(scope);
            Expense extractedExpense = receiptProcessor.processReceipt(image, activeCategoryNames);
            extractedExpense.setUserid(scope.ownerId());
            extractedExpense.setDemoSessionId(scope.demoSessionId());
            extractedExpense.setDemoSeed(false);
            extractedExpense.setCategory(
                receiptCategoryNormalizer.normalize(extractedExpense, activeCategoryNames));
            reservationService.finalize(reservationId);
            finalized = true;
            log.info("Extracted expense details: {}", extractedExpense);
            return ResponseEntity.ok(ExpenseMapper.toDto(extractedExpense));
        } finally {
            if (!finalized) {
                reservationService.release(reservationId);
            }
        }
    }

    private void validateSortProperties(Pageable pageable) {
        pageable.getSort().forEach(order -> {
            if (!ALLOWED_SORT_PROPERTIES.contains(order.getProperty())) {
                throw new InvalidSortPropertyException(
                    order.getProperty(),
                    ALLOWED_SORT_PROPERTIES
                );
            }
        });
    }
}
