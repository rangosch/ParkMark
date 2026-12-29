package com.example.parkmark.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.parkmark.data.ParkRepository;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

final class ParkingAiUsage {
    static final int DAILY_LIMIT = 5;
    static final long WINDOW = 24L * 60 * 60 * 1000;
    static final long COOLDOWN = 60L * 1000;

    private static SharedPreferences preferences(Context context, String accountKey) {
        return context.getSharedPreferences("parking_ai_" + accountKey, Context.MODE_PRIVATE);
    }

    static synchronized boolean skipConsentNotice(Context context, ParkRepository repository) {
        return repository.isAvailableForAi()
                && preferences(context, repository.getAccountKey())
                .getBoolean("skip_consent_notice_v1", false);
    }

    static synchronized void rememberConsent(Context context, ParkRepository repository) {
        if (repository.isAvailableForAi()) {
            preferences(context, repository.getAccountKey()).edit()
                    .putBoolean("skip_consent_notice_v1", true).apply();
        }
    }

    static synchronized void clear(Context context, String accountKey) {
        if (!preferences(context, accountKey).edit().clear().commit()) {
            throw new IllegalStateException("Could not clear AI data");
        }
    }

    static synchronized ParkingNotesAi.Result cached(Context context, ParkRepository repository,
                                                      String fingerprint, int total) throws Exception {
        if (!repository.isAvailableForAi()) return null;
        SharedPreferences prefs = preferences(context, repository.getAccountKey());
        String raw = prefs.getString("cache", "{}");
        JSONObject cache = new JSONObject(raw);
        JSONObject entry = cache.optJSONObject(fingerprint);
        if (entry == null) return null;
        long age = System.currentTimeMillis() - entry.getLong("time");
        if (age < 0 || age >= WINDOW) return null;
        ParkingNotesAi.Result result = ParkingNotesAi.parse(entry.getString("response"), total);
        return result.withCache();
    }

    static synchronized ParkingNotesAi.Status reserve(Context context, ParkRepository repository,
                                                       long now) throws Exception {
        if (!repository.isAvailableForAi()) return ParkingNotesAi.Status.UNAVAILABLE;
        SharedPreferences prefs = preferences(context, repository.getAccountKey());
        if (prefs.getLong("cloud_retry_after", 0L) > now) return ParkingNotesAi.Status.CLOUD_LIMIT;
        JSONArray old = new JSONArray(prefs.getString("requests", "[]"));
        List<Long> recent = new ArrayList<>();
        long latest = Long.MIN_VALUE;
        for (int i = 0; i < old.length(); i++) {
            long time = old.getLong(i);
            if (time > now || now - time < WINDOW) {
                recent.add(time);
                latest = Math.max(latest, time);
            }
        }
        if (recent.size() >= DAILY_LIMIT) return ParkingNotesAi.Status.DAILY_LIMIT;
        if (latest != Long.MIN_VALUE && (latest > now || now - latest < COOLDOWN)) {
            return ParkingNotesAi.Status.COOLDOWN;
        }
        if (!repository.isAvailableForAi()) return ParkingNotesAi.Status.UNAVAILABLE;
        recent.add(now);
        JSONArray times = new JSONArray();
        for (long time : recent) times.put(time);
        if (!prefs.edit().putString("requests", times.toString()).commit()) {
            return ParkingNotesAi.Status.UNAVAILABLE;
        }
        return ParkingNotesAi.Status.OK;
    }

    static synchronized void pauseAfterCloudLimit(Context context, ParkRepository repository) {
        if (repository.isAvailableForAi()) {
            preferences(context, repository.getAccountKey()).edit()
                    .putLong("cloud_retry_after", System.currentTimeMillis() + 15 * 60 * 1000L)
                    .commit();
        }
    }

    static synchronized void remember(Context context, ParkRepository repository,
                                       String fingerprint, String response) throws Exception {
        if (!repository.isAvailableForAi()) return;
        SharedPreferences prefs = preferences(context, repository.getAccountKey());
        JSONObject cache = new JSONObject(prefs.getString("cache", "{}"));
        JSONObject fresh = new JSONObject();
        long now = System.currentTimeMillis();
        java.util.Iterator<String> keys = cache.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            JSONObject entry = cache.optJSONObject(key);
            if (entry != null && entry.optLong("time") <= now
                    && now - entry.optLong("time") < WINDOW && fresh.length() < DAILY_LIMIT) {
                fresh.put(key, entry);
            }
        }
        fresh.put(fingerprint, new JSONObject().put("time", now).put("response", response));
        prefs.edit().putString("cache", fresh.toString()).commit();
    }
}
