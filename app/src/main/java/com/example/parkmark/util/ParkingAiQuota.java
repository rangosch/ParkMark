package com.example.parkmark.util;

import java.util.ArrayList;
import java.util.List;

final class ParkingAiQuota {
    static final int ACCOUNT_LIMIT = 3;
    static final int DEVICE_LIMIT = 6;
    static final long WINDOW = 24L * 60 * 60 * 1000;
    static final long COOLDOWN = 60L * 1000;

    enum Decision { ALLOW, DAILY_LIMIT, COOLDOWN }

    static List<Long> recent(List<Long> requests, long now) {
        List<Long> result = new ArrayList<>();
        long boundary = now - WINDOW;
        for (long request : requests) {
            if (request > boundary) result.add(request);
        }
        return result;
    }

    static int remaining(List<Long> account, List<Long> device, long now) {
        return Math.max(0, Math.min(
                ACCOUNT_LIMIT - recent(account, now).size(),
                DEVICE_LIMIT - recent(device, now).size()));
    }

    static Decision evaluate(List<Long> account, List<Long> device, long now) {
        if (remaining(account, device, now) == 0) return Decision.DAILY_LIMIT;
        long boundary = now - COOLDOWN;
        for (long request : account) {
            if (request > boundary) return Decision.COOLDOWN;
        }
        for (long request : device) {
            if (request > boundary) return Decision.COOLDOWN;
        }
        return Decision.ALLOW;
    }
}
