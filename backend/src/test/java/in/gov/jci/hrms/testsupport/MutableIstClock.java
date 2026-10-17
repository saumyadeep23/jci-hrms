package in.gov.jci.hrms.testsupport;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicReference;

/** Test-only controllable business clock for exact Release 09 IST boundary scenarios. */
public final class MutableIstClock extends Clock {
    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private final AtomicReference<Instant> instant;
    public MutableIstClock(Instant initial) { instant = new AtomicReference<>(initial); }
    public void set(Instant value) { instant.set(value); }
    @Override public ZoneId getZone() { return IST; }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return instant.get(); }
}
