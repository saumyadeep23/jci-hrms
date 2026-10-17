package in.gov.jci.hrms.exception;

/** A recoverable data/configuration fault while resolving a leave authority route.
 * Deliberately separate from generic business validation so bulk diagnostics never
 * disguise programming, persistence, or infrastructure failures as bad data. */
public class LeaveRouteConfigurationException extends BusinessRuleViolationException {
    private final String reasonCode;
    private final String diagnosticMessage;
    private final String configurationArea;

    public LeaveRouteConfigurationException(String reasonCode, String message, String configurationArea) {
        this(reasonCode, message, configurationArea, reasonCode);
    }

    public LeaveRouteConfigurationException(String reasonCode, String message, String configurationArea, String legacyMessage) {
        super(legacyMessage);
        this.reasonCode = reasonCode;
        this.diagnosticMessage = message;
        this.configurationArea = configurationArea;
    }

    public String getReasonCode() { return reasonCode; }
    public String getDiagnosticMessage() { return diagnosticMessage; }
    public String getConfigurationArea() { return configurationArea; }
}
