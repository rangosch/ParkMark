package com.example.parkmark.util;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import com.example.parkmark.R;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.remoteconfig.FirebaseRemoteConfig;

import java.util.concurrent.TimeUnit;

final class ParkingAiGate {
    private static final String ENABLED = "parkmark_ai_enabled";
    private static final long FRESHNESS_MS = 30L * 60 * 1000;

    static boolean buildAllowed(Context context) {
        return debug(context) || context.getResources().getBoolean(R.bool.parkmark_ai_production_allowed);
    }

    private static boolean debug(Context context) {
        return (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    // Run on the AI executor, never on the UI thread.
    static boolean cloudAllowed(Context context) throws InterruptedException {
        if (!buildAllowed(context)) return false;
        boolean debugBuild = debug(context);
        boolean fetchSucceeded = false;
        FirebaseRemoteConfig config;
        try {
            config = FirebaseRemoteConfig.getInstance();
        } catch (RuntimeException error) {
            return debugBuild;
        }
        try {
            Tasks.await(config.fetch(900), 5, TimeUnit.SECONDS);
            Tasks.await(config.activate(), 3, TimeUnit.SECONDS);
            fetchSucceeded = true;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw error;
        } catch (Exception ignored) {
            // Never open production access when the config could not be refreshed.
        }
        boolean present = config.getValue(ENABLED).getSource() == FirebaseRemoteConfig.VALUE_SOURCE_REMOTE;
        if (present && !config.getBoolean(ENABLED)) return false;
        if (debugBuild) return true;
        long fetchedAt = config.getInfo().getFetchTimeMillis();
        long age = System.currentTimeMillis() - fetchedAt;
        return fetchSucceeded && present && config.getBoolean(ENABLED)
                && fetchedAt > 0 && age >= 0 && age <= FRESHNESS_MS;
    }
}
