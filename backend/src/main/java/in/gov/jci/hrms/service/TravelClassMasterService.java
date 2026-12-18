package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.TravelClassMaster;
import in.gov.jci.hrms.repository.TravelClassMasterRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class TravelClassMasterService {
    private final TravelClassMasterRepository repository;
    public TravelClassMasterService(TravelClassMasterRepository repository) { this.repository = repository; }

    public record Option(Long id, String journeyMode, String travelCategory, String classCode,
                         String classLabel, Integer eligibilityRank) {}
    public record Comparison(String state, String reason) {}

    public List<Option> list() {
        return repository.findByActiveTrueOrderByJourneyModeAscTravelCategoryAscDisplayOrderAsc().stream()
                .map(c -> new Option(c.getId(), c.getJourneyMode(), c.getTravelCategory(),
                        c.getClassCode(), c.getClassLabel(), c.getEligibilityRank())).toList();
    }

    public static String category(String value) {
        String code = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        return "CONVENTIONAL".equals(code) ? "SLEEPER" : code;
    }

    /** Keep the current entitlement table's category constraint and historical LTC data compatible. */
    public static String entitlementCategory(String mode, String value) {
        return "RAIL".equals(mode) && "SLEEPER".equals(category(value)) ? "CONVENTIONAL" : value;
    }

    public static String classCode(String mode, String category, String value) {
        String canonical = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        String code = canonical.replaceAll("[^A-Z0-9]", "");
        if ("RAIL".equals(mode) && "SLEEPER".equals(category(category))) {
            return switch (code) {
                case "SL", "SLEEPER", "SLEEPERSL" -> "SL";
                case "2AC", "AC2", "ACII", "ACIITIER", "AC2TIER", "ACIITIER2AC" -> "2AC";
                case "3AC", "AC3", "ACIII", "ACIIITIER", "AC3TIER", "ACIIITIER3AC" -> "3AC";
                case "1AC", "AC1", "ACFIRST", "FIRSTAC", "ACFIRSTCLASS", "ACFIRSTCLASS1AC" -> "1AC";
                default -> canonical;
            };
        }
        if ("RAIL".equals(mode) && "CHAIR_CAR".equals(category(category))) {
            return switch (code) {
                case "ACCHAIRCAR", "ACCHAIRCARCC" -> "CC";
                case "SECONDSITTING", "SECONDSITTING2S" -> "2S";
                case "EXECUTIVECHAIRCAR", "EXECUTIVECHAIRCAREC" -> "EC";
                case "VISTADOME", "VISTADOMEEV" -> "EV";
                default -> canonical;
            };
        }
        if ("AIR".equals(mode)) {
            return switch (code) {
                case "ECONOMYCLASS" -> "ECONOMY";
                case "PREMIUMECONOMY", "PREMIUMECONOMYCLASS" -> "PREMIUM_ECONOMY";
                case "BUSINESSCLASS" -> "BUSINESS";
                case "FIRSTCLASS" -> "FIRST";
                default -> canonical;
            };
        }
        return canonical;
    }

    public Option find(List<Option> rows, String mode, String group, String value) {
        String canonical = classCode(mode, group, value);
        return rows.stream().filter(c -> c.journeyMode().equals(mode) && c.travelCategory().equals(category(group))
                && c.classCode().equals(canonical)).findFirst().orElse(null);
    }

    public Comparison compare(String mode, String group, String actual, String entitled, String entitledLabel) {
        List<Option> rows = list();
        Option travelled = find(rows, mode, group, actual);
        Option maximum = find(rows, mode, group, entitled);
        Option labelMatch = find(rows, mode, group, entitledLabel);
        if (maximum != null && labelMatch != null && !maximum.classCode().equals(labelMatch.classCode())) {
            return new Comparison("UNRESOLVED", "Entitlement class code and label identify different master classes; verify policy configuration");
        }
        if (maximum == null) maximum = labelMatch;
        if (travelled == null || maximum == null) return new Comparison("UNRESOLVED",
                "Actual or entitled travel class is missing, inactive, or unmapped in the selected mode/category");
        if (travelled.eligibilityRank() == null || maximum.eligibilityRank() == null) return new Comparison("UNRESOLVED",
                "Travel-class rank is not configured; policy verification is required");
        String reason = "Travelled " + travelled.classLabel() + " (rank " + travelled.eligibilityRank()
                + "); entitlement " + maximum.classLabel() + " (rank " + maximum.eligibilityRank() + ")";
        return travelled.eligibilityRank() > maximum.eligibilityRank()
                ? new Comparison("ABOVE_ENTITLED_CLASS", reason + ". Higher-class travel requires scrutiny; reimbursement is pending verification")
                : new Comparison("WITHIN_ENTITLEMENT", reason);
    }
}
