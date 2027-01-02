package com.example.parkmark.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.example.parkmark.R;
import com.example.parkmark.data.ParkRepository;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class ParkingNotesAi {
    public static final int MAX_AI_PHOTOS = 3;
    public enum TestMode { MOCK, FREE, PAID }
    // Reset to the free test route when the debug process restarts.
    private static volatile TestMode testMode = TestMode.FREE;
    private static volatile String paidConsentAccount;

    public static boolean testingControlsAvailable(Context context) {
        return availableInBuild(context) && (context.getApplicationInfo().flags
                & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    public static TestMode testingMode(Context context) {
        return testingControlsAvailable(context) ? testMode : TestMode.FREE;
    }

    public static boolean isMockTesting(Context context) {
        return testingControlsAvailable(context) && testMode == TestMode.MOCK;
    }

    public static boolean isPaidTesting(Context context) {
        return testingControlsAvailable(context) && testMode == TestMode.PAID;
    }

    public static void setTestingMode(Context context, TestMode mode) {
        if (testingControlsAvailable(context) && mode != null) {
            testMode = mode;
            allowance = null;
            if (mode != TestMode.PAID) paidConsentAccount = null;
        }
    }

    private static String endpoint(TestMode mode, String action) {
        return (mode == TestMode.PAID ? "/v1/paid/" : "/v1/") + action;
    }

    public static List<String> selectedPhotos(List<String> photos) {
        return new ArrayList<>(photos.subList(0, Math.min(photos.size(), MAX_AI_PHOTOS)));
    }
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    public enum Status {
        OK, NO_RELEVANT_PHOTOS, NO_DETAILS, DAILY_LIMIT, COOLDOWN, CLOUD_LIMIT, DISABLED, MOCK, UNAVAILABLE
    }

    public static final class Result {
        public final Status status;
        public final String notes;
        public final int relevantCount;
        public final int total;
        public final boolean cached;

        Result(Status status, String notes, int relevantCount, int total, boolean cached) {
            this.status = status;
            this.notes = notes;
            this.relevantCount = relevantCount;
            this.total = total;
            this.cached = cached;
        }

        Result withCache() {
            return new Result(status, notes, relevantCount, total, true);
        }
    }

    public interface Completion {
        void done(Result result);
    }

    private ParkingNotesAi() { }

    private static volatile Allowance allowance;
    private static final class Allowance {
        final String key;
        final int remaining;
        final TestMode mode;
        Allowance(String key, int remaining, TestMode mode) {
            this.key = key; this.remaining = remaining; this.mode = mode;
        }
    }

    public static boolean availableInBuild(Context context) {
        return ParkingAiCloud.allowed(context);
    }

    public static int remainingCloudRequests(ParkRepository repository) {
        Allowance current = allowance;
        return repository.isAvailableForAi() && current != null && current.key.equals(repository.getAccountKey()) && current.mode == testMode
                ? current.remaining : -1;
    }

    private static void updateAllowance(ParkRepository repository, JSONObject response, TestMode mode) {
        if (!repository.isAvailableForAi()) return;
        int count = response.optInt("remaining", -1);
        allowance = new Allowance(repository.getAccountKey(), count >= 0 && count <= 3 ? count : -1, mode);
    }

    public static void refreshAllowance(Context context, ParkRepository repository, Runnable completion) {
        if (!availableInBuild(context) || isMockTesting(context) || !repository.isAvailableForAi()) return;
        TestMode mode = testingMode(context);
        IO.execute(() -> {
            try { updateAllowance(repository, ParkingAiCloud.request(context, repository, endpoint(mode, "allowance"), null), mode); }
            catch (Exception error) {
                if (repository.isAvailableForAi()) allowance = new Allowance(repository.getAccountKey(), -1, mode);
            }
            new Handler(Looper.getMainLooper()).post(completion);
        });
    }

    public static boolean skipConsentNotice(Context context, ParkRepository repository) {
        return isPaidTesting(context)
                ? repository.isAvailableForAi() && repository.getAccountKey().equals(paidConsentAccount)
                : ParkingAiUsage.skipConsentNotice(context, repository);
    }

    public static void rememberConsent(Context context, ParkRepository repository) {
        if (isPaidTesting(context)) {
            if (repository.isAvailableForAi()) paidConsentAccount = repository.getAccountKey();
        } else ParkingAiUsage.rememberConsent(context, repository);
    }

    public static void clearAccountData(Context context, String accountKey) {
        if (accountKey.equals(paidConsentAccount)) paidConsentAccount = null;
        ParkingAiUsage.clear(context, accountKey);
    }

    private static Result unavailable(Status status, int total) {
        return new Result(status, "", 0, total, false);
    }

    public static void generate(Context context, List<String> photos,
                                ParkRepository repository, Completion completion) {
        generate(context, photos, repository, null, completion);
    }

    public static void generate(Context context, List<String> photos, ParkRepository repository,
                                VehicleStore.Vehicle vehicle, Completion completion) {
        List<String> selected = selectedPhotos(photos);
        TestMode mode = testingMode(context);
        if (mode == TestMode.MOCK) {
            Result demo = repository.isAvailableForAi() && !selected.isEmpty()
                    ? new Result(Status.OK, context.getString(R.string.ai_mock_example), 0, selected.size(), false)
                    : unavailable(Status.UNAVAILABLE, selected.size());
            new Handler(Looper.getMainLooper()).post(() -> completion.done(
                    repository.isAvailableForAi() ? demo : unavailable(Status.UNAVAILABLE, selected.size())));
            return;
        }
        IO.execute(() -> {
            Result result = unavailable(Status.UNAVAILABLE, selected.size());
            try {
                result = analyze(context, selected, repository, vehicle, mode);
            } catch (Exception error) {
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
                if (repository.isAvailableForAi()) allowance = new Allowance(repository.getAccountKey(), -1, mode);
                Log.w("ParkMarkAI", "AI request unavailable");
            }
            Result finalResult = result;
            new Handler(Looper.getMainLooper()).post(() -> completion.done(
                    repository.isAvailableForAi() ? finalResult
                            : unavailable(Status.UNAVAILABLE, selected.size())));
        });
    }

    private static Result analyze(Context context, List<String> photos,
                                  ParkRepository repository, VehicleStore.Vehicle vehicle, TestMode mode) throws Exception {
        int total = photos.size();
        if (!availableInBuild(context)) return unavailable(Status.DISABLED, total);
        if (!repository.isAvailableForAi() || total < 1 || total > MAX_AI_PHOTOS) {
            return unavailable(Status.UNAVAILABLE, total);
        }

        JSONArray images = new JSONArray();
        List<String> hashes = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            Bitmap bitmap = PhotoStorage.decode(context, photos.get(i), 1200);
            try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] image = null;
                for (int quality : new int[]{80, 65, 50, 35}) {
                    output.reset();
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) {
                        throw new IOException("Could not encode image");
                    }
                    if (output.size() <= 500000) { image = output.toByteArray(); break; }
                }
                if (image == null) return unavailable(Status.UNAVAILABLE, total);
                hashes.add(hash(image));
                images.put(android.util.Base64.encodeToString(image, android.util.Base64.NO_WRAP));
            } finally { bitmap.recycle(); }
        }

        JSONObject vehicleContext = vehicle == null ? null : vehicle.aiContext();
        String fingerprint = hash(("cloud-v1-parking-v7:" + mode + ":" + hashes + (vehicleContext == null ? "" : ":vehicle:" + vehicleContext))
                .getBytes(StandardCharsets.UTF_8));
        Result cached = ParkingAiUsage.cached(context, repository, fingerprint, total);
        if (cached != null) return cached;
        if (!repository.isAvailableForAi()) return unavailable(Status.UNAVAILABLE, total);
        JSONObject body = new JSONObject().put("photos", images);
        if (vehicleContext != null) body.put("vehicle", vehicleContext);
        JSONObject response = ParkingAiCloud.request(context, repository, endpoint(mode, "notes"), body);
        updateAllowance(repository, response, mode);
        Status status;
        try { status = Status.valueOf(response.getString("status")); }
        catch (Exception error) { return unavailable(Status.UNAVAILABLE, total); }
        if (status != Status.OK) return unavailable(status, total);
        if (response.optBoolean("mock")) return unavailable(Status.MOCK, total);
        String raw = response.getJSONObject("result").toString();
        Result result = parse(raw, total);
        if (result.status == Status.OK || result.status == Status.NO_RELEVANT_PHOTOS || result.status == Status.NO_DETAILS) {
            ParkingAiUsage.remember(context, repository, fingerprint, raw);
        }
        return result;
    }

    static Result parse(String response, int total) throws Exception {
        if (response == null || total < 1 || total > MAX_AI_PHOTOS) {
            throw new IllegalArgumentException("No response or invalid photo count");
        }
        JSONObject parsed = new JSONObject(response);
        JSONArray indexes = parsed.getJSONArray("relevantPhotos");
        if (!(parsed.get("notes") instanceof String)) {
            throw new IllegalArgumentException("Invalid notes");
        }
        Set<Integer> relevant = new HashSet<>();
        for (int i = 0; i < indexes.length(); i++) {
            Object value = indexes.get(i);
            if (!(value instanceof Number)) throw new IllegalArgumentException("Invalid photo index");
            double number = ((Number) value).doubleValue();
            int index = ((Number) value).intValue();
            if (number != index || index < 1 || index > total || !relevant.add(index)) {
                throw new IllegalArgumentException("Invalid photo index");
            }
        }
        String notes = parsed.getString("notes").trim().replaceAll("\\s+", " ");
        if (relevant.isEmpty()) {
            return unavailable(Status.NO_RELEVANT_PHOTOS, total);
        }
        if (notes.isEmpty()) {
            return new Result(Status.NO_DETAILS, "", relevant.size(), total, false);
        }
        if (notes.length() > 250) throw new IllegalArgumentException("Notes too long");
        return new Result(Status.OK, notes, relevant.size(), total, false);
    }

    private static String hash(byte[] data) throws Exception {
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder result = new StringBuilder(64);
        for (byte value : bytes) {
            result.append(Character.forDigit((value & 0xff) >>> 4, 16));
            result.append(Character.forDigit(value & 0xf, 16));
        }
        return result.toString();
    }
}
