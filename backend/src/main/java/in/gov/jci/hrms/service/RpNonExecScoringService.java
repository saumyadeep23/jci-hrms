package in.gov.jci.hrms.service;
import org.springframework.stereotype.Service;
/** Approved non-executive matrix: written 50%, APAR 30%, service 20%. */
@Service
public class RpNonExecScoringService {
    public ScoreResult score(double written, double apar, double service) {
        validate(written); validate(apar); validate(service);
        double aggregate = written * .50 + apar * .30 + service * .20;
        boolean eligible = aggregate >= 50d && written >= 40d && apar >= 40d && service >= 40d;
        return new ScoreResult(written, apar, service, aggregate, eligible);
    }
    private void validate(double score) { if (score < 0 || score > 100) throw new IllegalArgumentException("Assessment score must be between 0 and 100"); }
    public record ScoreResult(double written, double apar, double service, double aggregate, boolean eligible) { }
}
