package com.example.parkmark.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.parkmark.data.ParkRepository;

import org.json.JSONObject;


final class ParkingAiUsage {
    private static final int CACHE_LIMIT = 5;
    static final long WINDOW = 24L * 60 * 60 * 1000;

    private static SharedPreferences preferences(Context context, String accountKey) {
        return context.getSharedPreferences("parking_ai_" + accountKey, Context.MODE_PRIVATE);
    }

    static synchronized boolean skipConsentNotice(Context context, ParkRepository repository) {
        return repository.isAvailableForAi() && skipConsentNotice(context, repository.getAccountKey());
    }

    static synchronized void rememberConsent(Context context, ParkRepository repository) {
        if (repository.isAvailableForAi()) {
            rememberConsent(context, repository.getAccountKey());
        }
    }

    // New version: earlier consent did not include the selected vehicle details.
    static synchronized boolean skipConsentNotice(Context context, String accountKey) {
        return preferences(context, accountKey).getBoolean("skip_cloud_consent_vehicle_v2", false);
    }

    static synchronized void rememberConsent(Context context, String accountKey) {
        preferences(context, accountKey).edit().putBoolean("skip_cloud_consent_vehicle_v2", true).apply();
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
                    && now - entry.optLong("time") < WINDOW && fresh.length() < CACHE_LIMIT) {
                fresh.put(key, entry);
            }
        }
        fresh.put(fingerprint, new JSONObject().put("time", now).put("response", response));
        prefs.edit().putString("cache", fresh.toString()).commit();
    }
}
