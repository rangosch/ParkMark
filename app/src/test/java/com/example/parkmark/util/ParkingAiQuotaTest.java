package com.example.parkmark.util;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.assertEquals;

public class ParkingAiQuotaTest {
    private final long now = 2 * ParkingAiQuota.WINDOW;
    private final List<Long> empty = Collections.emptyList();

    @Test public void freshAccountStartsAtThree() {
        assertEquals(3, ParkingAiQuota.remaining(empty, empty, now));
        assertEquals(ParkingAiQuota.Decision.ALLOW, ParkingAiQuota.evaluate(empty, empty, now));
    }

    @Test public void accountCannotUseFourthRequest() {
        List<Long> account = Arrays.asList(now-600000, now-400000, now-200000);
        assertEquals(ParkingAiQuota.Decision.DAILY_LIMIT, ParkingAiQuota.evaluate(account, account, now));
    }

    @Test public void deviceCannotUseSeventhRequestEvenWithNewAccount() {
        List<Long> device = Arrays.asList(now-600000,now-500000,now-400000,now-300000,now-200000,now-100000);
        assertEquals(0, ParkingAiQuota.remaining(empty, device, now));
    }

    @Test public void blocksRapidAccountSwitch() {
        assertEquals(ParkingAiQuota.Decision.COOLDOWN,
                ParkingAiQuota.evaluate(empty, Arrays.asList(now-1000), now));
    }

    @Test public void exactBoundariesExpire() {
        assertEquals(3, ParkingAiQuota.remaining(Arrays.asList(now-ParkingAiQuota.WINDOW), empty, now));
        assertEquals(ParkingAiQuota.Decision.ALLOW,
                ParkingAiQuota.evaluate(Arrays.asList(now-ParkingAiQuota.COOLDOWN), empty, now));
    }

    @Test public void clockRollbackDoesNotImmediatelyRefill() {
        assertEquals(ParkingAiQuota.Decision.COOLDOWN,
                ParkingAiQuota.evaluate(Arrays.asList(now+10000), empty, now));
    }
}
