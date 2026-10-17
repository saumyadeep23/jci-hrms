package in.gov.jci.hrms.service;
import org.springframework.stereotype.Service;
import java.util.*;
/** Applies the approved 1:3 / 1:2 sliding-window rule to an already seniority-ordered list. */
@Service
public class RpZoneOfConsiderationService {
    public ZoneResult calculate(int vacancies, List<Candidate> seniorityOrdered) {
        if (vacancies < 1) throw new IllegalArgumentException("At least one substantive vacancy is required");
        int required = vacancies == 1 ? 3 : 3 + ((vacancies - 1) * 2);
        List<Candidate> zone = new ArrayList<>();
        for (Candidate c : seniorityOrdered) { if (zone.size() >= required) break; zone.add(c); }
        int eligible = (int) zone.stream().filter(Candidate::eligible).count();
        for (int i = zone.size(); eligible < required && i < seniorityOrdered.size(); i++) {
            Candidate next = seniorityOrdered.get(i); zone.add(next); if (next.eligible()) eligible++;
        }
        List<Candidate> rankedEligible = zone.stream().filter(Candidate::eligible).toList();
        int reserveSize = Math.max(1, vacancies / 2);
        List<Candidate> reserve = rankedEligible.size() <= vacancies ? List.of() : rankedEligible.subList(vacancies, Math.min(rankedEligible.size(), vacancies + reserveSize));
        return new ZoneResult(List.copyOf(zone), List.copyOf(reserve), required);
    }
    public record Candidate(long employeeId, int seniorityRank, boolean eligible, String exclusionReason) { }
    public record ZoneResult(List<Candidate> zone, List<Candidate> reserve, int requiredEligibleCount) { }
}
