package in.gov.jci.hrms.service;

import in.gov.jci.hrms.entity.ShiftMaster;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** Shift attribution of a punch to a business date (overnight shifts), and the pure biometric-template helpers (malformed input fails safe). */
class PunchAttributionAndFaceTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private static Instant ist(LocalDate d, int h, int m) {
        return d.atTime(h, m).atZone(IST).toInstant();
    }

    private static final ShiftMaster DAY = new ShiftMaster("HO-RO", "Day", LocalTime.of(9, 45), LocalTime.of(18, 15), 30, false, true);
    private static final ShiftMaster NIGHT = new ShiftMaster("NIGHT", "Night", LocalTime.of(22, 0), LocalTime.of(6, 0), 30, true, true);

    @Test
    void aDayShiftPunchKeepsItsOwnDate() {
        LocalDate d = LocalDate.of(2026, 8, 20);
        assertThat(PunchAttributionService.attribute(ist(d, 9, 30), 240, date -> PunchAttributionService.ShiftWindow.of(date, DAY))).isEqualTo(d);
        assertThat(PunchAttributionService.attribute(ist(d, 18, 20), 240, date -> PunchAttributionService.ShiftWindow.of(date, DAY))).isEqualTo(d);
    }

    @Test
    void anOvernightShiftsAfterMidnightOutBelongsToTheDateTheShiftStarted() {
        LocalDate d = LocalDate.of(2026, 8, 20);
        var window = (java.util.function.Function<LocalDate, PunchAttributionService.ShiftWindow>) date -> PunchAttributionService.ShiftWindow.of(date, NIGHT);
        assertThat(PunchAttributionService.attribute(ist(d, 21, 55), 240, window)).isEqualTo(d);                      // the IN, before the shift starts (inside the margin)
        assertThat(PunchAttributionService.attribute(ist(d.plusDays(1), 2, 10), 240, window)).isEqualTo(d);            // 02:10 next calendar day -> still the 20th's shift
        assertThat(PunchAttributionService.attribute(ist(d.plusDays(1), 6, 5), 240, window)).isEqualTo(d);             // the OUT just after the shift ends
    }

    @Test
    void aPunchOutsideEveryShiftWindowKeepsItsCalendarDate() {
        LocalDate d = LocalDate.of(2026, 8, 20);
        assertThat(PunchAttributionService.attribute(ist(d, 3, 0), 60, date -> PunchAttributionService.ShiftWindow.of(date, DAY))).isEqualTo(d);
    }

    @Test
    void theAttributionWindowIsPolicyDriven() {
        LocalDate d = LocalDate.of(2026, 8, 20);
        var window = (java.util.function.Function<LocalDate, PunchAttributionService.ShiftWindow>) date -> PunchAttributionService.ShiftWindow.of(date, NIGHT);
        // with a tiny margin the 06:05 OUT (5 minutes after the shift) still attributes back; with margin 0 it falls outside the window -> its own calendar date
        assertThat(PunchAttributionService.attribute(ist(d.plusDays(1), 6, 5), 10, window)).isEqualTo(d);
        assertThat(PunchAttributionService.attribute(ist(d.plusDays(1), 6, 5), 0, window)).isEqualTo(d.plusDays(1));
    }

    // ---- face template helpers ----

    private static float[] vector(long seed, int dim) {
        Random r = new Random(seed);
        float[] v = new float[dim];
        for (int i = 0; i < dim; i++) v[i] = r.nextFloat() - 0.5f;
        return v;
    }

    @Test
    void aWellFormedTemplateRoundTripsAndComparesToItselfAsAPerfectMatch() {
        float[] v = vector(1, 128);
        float[] decoded = FaceTemplateService.decode(FaceTemplateService.encode(v));
        assertThat(decoded).containsExactly(v);
        assertThat(FaceTemplateService.cosine(v, decoded)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void differentPeopleScoreFarBelowTheThreshold() {
        assertThat(FaceTemplateService.cosine(vector(1, 128), vector(2, 128))).isLessThan(0.85);
    }

    @Test
    void malformedTemplatesFailSafe() {
        assertThat(FaceTemplateService.decode(null)).isNull();
        assertThat(FaceTemplateService.decode("   ")).isNull();
        assertThat(FaceTemplateService.decode("not base64 !!!")).isNull();
        assertThat(FaceTemplateService.decode(FaceTemplateService.encode(new float[8]))).as("too short and all-zero").isNull();
        assertThat(FaceTemplateService.decode(FaceTemplateService.encode(new float[FaceTemplateService.MAX_DIMENSION + 1]))).isNull();
        float[] nan = vector(3, 64);
        nan[5] = Float.NaN;
        assertThat(FaceTemplateService.decode(FaceTemplateService.encode(nan))).as("non-finite value").isNull();
        assertThat(FaceTemplateService.decode(java.util.Base64.getEncoder().encodeToString(new byte[130]))).as("length not a multiple of 4").isNull();
        assertThat(FaceTemplateService.decode(FaceTemplateService.encode(new float[64]))).as("all zero").isNull();
    }
}
