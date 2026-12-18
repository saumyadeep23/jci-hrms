package in.gov.jci.hrms.service;

import in.gov.jci.hrms.dto.TadaOutstationResolution;
import in.gov.jci.hrms.dto.TravelClaimAccommodationDayCalculation;
import in.gov.jci.hrms.entity.TravelClaimOvernightStay;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/** Pure calculation over actual occupied nights. Checkout dates never create another night. */
public final class TravelAccommodationCalculator {
    private TravelAccommodationCalculator() {}
    public record Result(List<TravelClaimAccommodationDayCalculation> nights, boolean incomplete, boolean policyGap) {}

    public static String fingerprint(List<TravelClaimOvernightStay> stays, Predicate<TravelClaimOvernightStay> hasBill) {
        String facts = stays.stream().sorted(Comparator.comparingInt(TravelClaimOvernightStay::getSequenceNo))
                .map(s -> List.of(String.valueOf(s.getId()), String.valueOf(s.getStayDate()), String.valueOf(s.getCheckInDateTime()),
                        String.valueOf(s.getCheckOutDateTime()), String.valueOf(s.getNumberOfNights()),
                        String.valueOf(s.getTourLocation() == null ? null : s.getTourLocation().getId()),
                        String.valueOf(s.getTourLocation() == null ? null : s.getTourLocation().tadaCityClass()),
                        String.valueOf(s.getClaimedAmount() == null ? null : s.getClaimedAmount().stripTrailingZeros()),
                        String.valueOf(s.isOfficeProvided()), String.valueOf(!s.isOfficeProvided() && hasBill.test(s))).toString())
                .collect(java.util.stream.Collectors.joining("|"));
        try {
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(facts.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public static Result calculate(List<TravelClaimOvernightStay> stays,
            BiFunction<String, LocalDate, TadaOutstationResolution> policy,
            Predicate<TravelClaimOvernightStay> hasBill) {
        List<TravelClaimAccommodationDayCalculation> rows = new ArrayList<>();
        boolean incomplete = false, policyGap = false;
        for (var stay : stays) {
            LocalDate start = stay.getCheckInDateTime() == null ? stay.getStayDate() : stay.getCheckInDateTime().toLocalDate();
            LocalDate end = stay.getCheckOutDateTime() == null ? null : stay.getCheckOutDateTime().toLocalDate();
            long nights = start == null || end == null ? 0 : ChronoUnit.DAYS.between(start, end);
            String city = stay.getTourLocation() == null ? null : stay.getTourLocation().tadaCityClass();
            boolean office = stay.isOfficeProvided();
            boolean bill = !office && hasBill.test(stay);
            BigDecimal amount = stay.getClaimedAmount();
            boolean invalid = nights < 1 || stay.getNumberOfNights() == null || nights != stay.getNumberOfNights()
                    || !Objects.equals(start, stay.getStayDate()) || (amount != null && amount.signum() < 0);
            if (invalid) {
                incomplete = true;
                rows.add(new TravelClaimAccommodationDayCalculation(start, city, "UNRESOLVED",
                        "Stay dates, night count, or claimed amount are inconsistent; correct the overnight stay",
                        null, null, null, false, stay.getId(), amount, null, office, bill));
                continue;
            }
            BigDecimal nightly = amount == null ? null : amount.divide(BigDecimal.valueOf(nights), 2, RoundingMode.DOWN);
            for (int i = 0; i < nights; i++) {
                LocalDate date = start.plusDays(i);
                BigDecimal claimed = amount == null ? null : i == nights - 1
                        ? amount.subtract(nightly.multiply(BigDecimal.valueOf(nights - 1))) : nightly;
                boolean overlap = stays.stream().anyMatch(other -> other != stay && other.getCheckInDateTime() != null
                        && other.getCheckOutDateTime() != null && !date.isBefore(other.getCheckInDateTime().toLocalDate())
                        && date.isBefore(other.getCheckOutDateTime().toLocalDate()));
                TadaOutstationResolution rate = city == null ? null : policy.apply(city, date);
                boolean resolved = rate != null && rate.resolvable();
                Long rowId = resolved ? rate.outstationRowId() : null;
                String basis = resolved ? rate.roomRentBasis() : null;
                BigDecimal ceiling = resolved && "CEILING".equals(basis) ? rate.roomRentAmount() : null;
                String state, reason;
                BigDecimal eligible;
                if (overlap) {
                    state = "UNRESOLVED"; reason = "Overlapping accommodation nights require correction"; eligible = null; incomplete = true;
                } else if (office) {
                    state = "OFFICE_ARRANGED"; reason = "Accommodation arranged / paid by office; no employee reimbursement"; eligible = BigDecimal.ZERO;
                } else if (!bill) {
                    state = "BILL_REQUIRED"; reason = "Attach an accommodation bill to this stay; no reimbursement without evidence"; eligible = BigDecimal.ZERO; incomplete = true;
                } else if (claimed == null) {
                    state = "CLAIM_AMOUNT_REQUIRED"; reason = "Enter the total employee-paid accommodation amount"; eligible = BigDecimal.ZERO; incomplete = true;
                } else if (!resolved || (!"ACTUAL".equals(basis) && !("CEILING".equals(basis) && ceiling != null))) {
                    state = "UNRESOLVED"; reason = "Accommodation rate is not configured for this night and destination"; eligible = null; policyGap = true;
                } else {
                    state = "RESOLVED"; reason = "Provisional reimbursement against the attached bill, subject to verification";
                    eligible = "ACTUAL".equals(basis) ? claimed : claimed.min(ceiling);
                }
                rows.add(new TravelClaimAccommodationDayCalculation(date, city, state, reason, rowId, basis,
                        ceiling, false, stay.getId(), office ? BigDecimal.ZERO : claimed, eligible, office, bill));
            }
        }
        return new Result(List.copyOf(rows), incomplete, policyGap);
    }
}
