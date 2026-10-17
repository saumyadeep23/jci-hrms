package in.gov.jci.hrms.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(EmployeeNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(EmployeeNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of(HttpStatus.NOT_FOUND.value(), "Not Found", ex.getMessage()));
    }

    @ExceptionHandler(DuplicateEmployeeException.class)
    public ResponseEntity<ErrorResponse> handleDuplicate(DuplicateEmployeeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    @ExceptionHandler(MasterDataNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleMasterDataNotFound(MasterDataNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of(HttpStatus.NOT_FOUND.value(), "Not Found", ex.getMessage()));
    }

    @ExceptionHandler(DaRateNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleDaRateNotFound(DaRateNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of(HttpStatus.NOT_FOUND.value(), "Not Found", ex.getMessage()));
    }

    @ExceptionHandler(OnboardingDraftNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleOnboardingDraftNotFound(OnboardingDraftNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of(HttpStatus.NOT_FOUND.value(), "Not Found", ex.getMessage()));
    }

    @ExceptionHandler({MasterDataConflictException.class, MasterDataInUseException.class})
    public ResponseEntity<ErrorResponse> handleMasterDataConflict(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    @ExceptionHandler(MasterDataValidationException.class)
    public ResponseEntity<ErrorResponse> handleMasterDataValidation(MasterDataValidationException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(HttpStatus.BAD_REQUEST.value(), "Bad Request", ex.getMessage()));
    }

    @ExceptionHandler(InvalidOrExpiredTokenException.class)
    public ResponseEntity<ErrorResponse> handleInvalidOrExpiredToken(InvalidOrExpiredTokenException ex) {
        return ResponseEntity.status(HttpStatus.GONE)
                .body(ErrorResponse.of(HttpStatus.GONE.value(), "Gone", ex.getMessage()));
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ErrorResponse> handleInvalidCredentials(InvalidCredentialsException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ErrorResponse.of(HttpStatus.UNAUTHORIZED.value(), "Unauthorized", ex.getMessage()));
    }

    @ExceptionHandler(BusinessRuleViolationException.class)
    public ResponseEntity<ErrorResponse> handleBusinessRuleViolation(BusinessRuleViolationException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(HttpStatus.BAD_REQUEST.value(), "Bad Request", ex.getMessage()));
    }

    /** A refused punch: identity/trust refusals are 403, data refusals 422. The stable code leads the message. */
    @ExceptionHandler(PunchRejectedException.class)
    public ResponseEntity<ErrorResponse> handlePunchRejected(PunchRejectedException ex) {
        HttpStatus status = ex.isForbidden() ? HttpStatus.FORBIDDEN : HttpStatus.UNPROCESSABLE_ENTITY;
        return ResponseEntity.status(status).body(ErrorResponse.of(status.value(), status.getReasonPhrase(), ex.getMessage()));
    }

    /** Payroll asked for an attendance period that is not finalised (fail-closed) - or finalisation itself is blocked by unresolved items. Both are state conflicts. */
    @ExceptionHandler({AttendancePeriodNotFinalisedException.class, AttendancePeriodBlockedException.class})
    public ResponseEntity<ErrorResponse> handleAttendancePeriodConflict(BusinessRuleViolationException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    /**
     * More specific than BusinessRuleViolationException (its supertype) -
     * Spring dispatches here instead for this subtype, leaving every other
     * BusinessRuleViolationException site in the app on 400 unchanged.
     */
    @ExceptionHandler(InsufficientLeaveBalanceException.class)
    public ResponseEntity<ErrorResponse> handleInsufficientLeaveBalance(InsufficientLeaveBalanceException ex) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(ErrorResponse.of(HttpStatus.UNPROCESSABLE_ENTITY.value(), "Unprocessable Entity", ex.getMessage()));
    }

    /** More specific than BusinessRuleViolationException (its supertype) - same pattern as handleInsufficientLeaveBalance. */
    @ExceptionHandler(IncompatibleLeaveCombinationException.class)
    public ResponseEntity<ErrorResponse> handleIncompatibleLeaveCombination(IncompatibleLeaveCombinationException ex) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(ErrorResponse.of(HttpStatus.UNPROCESSABLE_ENTITY.value(), "Unprocessable Entity", ex.getMessage()));
    }

    /** More specific than BusinessRuleViolationException (its supertype) - same pattern as handleInsufficientLeaveBalance, but 409 since it's a timing conflict, not a validation failure. */
    @ExceptionHandler(PredecessorPayrollUnfinalizedException.class)
    public ResponseEntity<ErrorResponse> handlePredecessorPayrollUnfinalized(PredecessorPayrollUnfinalizedException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    /** More specific than BusinessRuleViolationException (its supertype) - same pattern as handlePredecessorPayrollUnfinalized. */
    @ExceptionHandler(DuplicatePendingRegularizationException.class)
    public ResponseEntity<ErrorResponse> handleDuplicatePendingRegularization(DuplicatePendingRegularizationException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    /** More specific than BusinessRuleViolationException (its supertype) - same pattern as handlePredecessorPayrollUnfinalized. */
    @ExceptionHandler(DuplicateDisputeException.class)
    public ResponseEntity<ErrorResponse> handleDuplicateDispute(DuplicateDisputeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    /** More specific than BusinessRuleViolationException (its supertype) - same pattern as handleDuplicateDispute. */
    @ExceptionHandler(DuplicatePendingChangeRequestException.class)
    public ResponseEntity<ErrorResponse> handleDuplicatePendingChangeRequest(DuplicatePendingChangeRequestException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    /** More specific than BusinessRuleViolationException (its supertype). The verified baseline is protected; the message names the governed route to use instead. */
    @ExceptionHandler(VerifiedDomainLockedException.class)
    public ResponseEntity<ErrorResponse> handleVerifiedDomainLocked(VerifiedDomainLockedException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    /** More specific than BusinessRuleViolationException (its supertype) - same pattern as handlePredecessorPayrollUnfinalized. Covers both this app's own explicit expectedVersion check (CpfTransactionDisputeService) and a raw Hibernate optimistic-lock failure, should one ever surface here instead. */
    @ExceptionHandler({ConcurrencyConflictException.class, org.springframework.orm.ObjectOptimisticLockingFailureException.class})
    public ResponseEntity<ErrorResponse> handleConcurrencyConflict(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", "This record has been updated by another user. Please refresh."));
    }

    /** Release 11: separation lifecycle state violations (wrong status, self-approval, future effective date, etc.) → 422. */
    @ExceptionHandler(WorkforceSeparationStateException.class)
    public ResponseEntity<ErrorResponse> handleWorkforceSeparationState(WorkforceSeparationStateException ex) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(ErrorResponse.of(HttpStatus.UNPROCESSABLE_ENTITY.value(), "Unprocessable Entity", ex.getMessage()));
    }

    /** Release 12: exception lifecycle state violations (wrong status, self-approval, invalid transitions) → 422. */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleIllegalState(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(ErrorResponse.of(HttpStatus.UNPROCESSABLE_ENTITY.value(), "Unprocessable Entity", ex.getMessage()));
    }

    /** Same body as a Bean Validation failure (see handleValidation) for service-level field rules. */
    @ExceptionHandler(FieldValidationException.class)
    public ResponseEntity<ErrorResponse> handleFieldValidation(FieldValidationException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(HttpStatus.BAD_REQUEST.value(), "Bad Request", ex.getMessage(), ex.getFieldErrors()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        List<FieldError> fieldErrors = ex.getBindingResult().getFieldErrors();
        String message = fieldErrors.stream()
                .map(fieldError -> fieldError.getField() + ": " + fieldError.getDefaultMessage())
                .collect(Collectors.joining("; "));
        List<FieldErrorDetail> details = fieldErrors.stream()
                .map(fieldError -> new FieldErrorDetail(fieldError.getField(), fieldError.getDefaultMessage()))
                .toList();
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(HttpStatus.BAD_REQUEST.value(), "Bad Request", message, details));
    }
}
