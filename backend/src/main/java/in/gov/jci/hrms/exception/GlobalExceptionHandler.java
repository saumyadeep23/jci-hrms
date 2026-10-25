package in.gov.jci.hrms.exception;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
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

    /** Credentials were valid; the account just already has an active session elsewhere - see ConcurrentSessionException javadoc for why this message is deliberately specific. */
    @ExceptionHandler(ConcurrentSessionException.class)
    public ResponseEntity<ErrorResponse> handleConcurrentSession(ConcurrentSessionException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    /** VAPT remediation (RVAPT-H1/SEC-015): AuthRateLimiter's rejection - deliberately generic, same spirit as handleInvalidCredentials. */
    @ExceptionHandler(TooManyAttemptsException.class)
    public ResponseEntity<ErrorResponse> handleTooManyAttempts(TooManyAttemptsException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(ErrorResponse.of(HttpStatus.TOO_MANY_REQUESTS.value(), "Too Many Requests", ex.getMessage()));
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

    /** More specific than BusinessRuleViolationException (its supertype) - a payroll batch has a live calculation attempt; retry once it resolves. */
    @ExceptionHandler(CalculationInProgressException.class)
    public ResponseEntity<ErrorResponse> handleCalculationInProgress(CalculationInProgressException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", ex.getMessage()));
    }

    /** More specific than BusinessRuleViolationException (its supertype) - the month is locked by a governed Salary TDS Review entry; corrections go through that workflow instead. */
    @ExceptionHandler(GovernedTdsEntryLockedException.class)
    public ResponseEntity<ErrorResponse> handleGovernedTdsEntryLocked(GovernedTdsEntryLockedException ex) {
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

    /**
     * VAPT remediation (RVAPT-M6/SEC-017 catch-all safety): without this explicit, more-specific
     * handler, adding the Exception.class catch-all below would intercept every @PreAuthorize
     * denial and every explicitly-thrown AccessDeniedException (e.g.
     * EmployeeBankAccountService.requireDifferentFromScrutinizer, CpfLoanApplicationService's
     * maker/checker checks) before it ever reaches Spring Security's own ExceptionTranslationFilter
     * - turning a correct 403 into a misleading 500. This keeps the status code and general shape
     * (403, no internal detail) that callers already depend on.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ErrorResponse.of(HttpStatus.FORBIDDEN.value(), "Forbidden", "Access is denied."));
    }

    /** SEC-009: a concurrent loser on a DB unique-constraint check (e.g. PayrollBatchService's check-then-insert) previously fell through to a raw 500 instead of the same 409 the sequential path returns - same body shape as handleConcurrencyConflict since both mean "someone else's write already won". */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(HttpStatus.CONFLICT.value(), "Conflict", "This record conflicts with an existing one. Please refresh and try again."));
    }

    /*
     * VAPT remediation (RVAPT-M6/SEC-017) decision record: a blanket @ExceptionHandler(Exception.class)
     * catch-all was tried here and then deliberately removed after `mvn verify` showed it broke
     * dozens of unrelated controllers (e.g. AttendanceHistoryControllerTest.myHistory_missingQueryParams_returns400,
     * PayScaleControllerTest's 405-on-removed-endpoint tests). Root cause: ExceptionHandlerExceptionResolver
     * resolves @ExceptionHandler methods per-advice-bean before Spring's own DefaultHandlerExceptionResolver
     * ever runs - so a same-class Exception.class match intercepts standard Spring MVC exceptions
     * (MissingServletRequestParameterException -> 400, HttpRequestMethodNotSupportedException -> 405,
     * HttpMessageNotReadableException -> 400, etc.) that otherwise get correct framework-default handling,
     * turning them all into 500s. Doing this safely would mean extending ResponseEntityExceptionHandler and
     * re-deriving every one of its overridable methods (a much larger, separately-reviewable change), not a
     * single generic handler. Spring Boot's own default (non-leaking: see SEC-017 in
     * docs/security/VAPT_READINESS_REGISTER.md) error response remains what any truly-unanticipated exception
     * gets - unchanged from before this remediation pass. AccessDeniedException/DataIntegrityViolationException
     * above are untouched by this decision: each matches a specific, narrow type with no shadowing risk.
     */
}
