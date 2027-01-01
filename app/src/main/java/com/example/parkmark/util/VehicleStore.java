package com.example.parkmark.util;

import android.content.Context;
import android.content.SharedPreferences;
import com.example.parkmark.data.ParkRepository;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class VehicleStore {
    public static final int MAX = 5;
    public static final String[] COLORS = {"White", "Black", "Silver", "Gray", "Blue", "Red", "Green", "Brown", "Beige", "Yellow", "Orange", "Purple", "Other"};
    private final SharedPreferences prefs;
    private final java.util.function.BooleanSupplier accountAvailable;
    private final String prefix;
    private String cloudUid; // Null in local tests.

    public VehicleStore(Context context, ParkRepository repository) {
        this(context, repository.getAccountKey(), repository::isAvailableForAi);
        com.google.firebase.auth.FirebaseUser user = AuthSession.currentUser();
        if (user != null && repository.ownsCurrentUser()) cloudUid = user.getUid();
    }

    VehicleStore(Context context, String accountKey, java.util.function.BooleanSupplier accountAvailable) {
        this.accountAvailable = accountAvailable;
        prefix = accountKey + ".";
        prefs = preferences(context);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("parkmark_vehicles", Context.MODE_PRIVATE);
    }

    public static synchronized void clearAccountData(Context context, String key) {
        SharedPreferences prefs = preferences(context);
        SharedPreferences.Editor editor = prefs.edit();
        for (String name : prefs.getAll().keySet()) if (name.startsWith(key + ".")) editor.remove(name);
        if (!editor.commit()) throw new IllegalStateException("Vehicle data not cleared");
    }

    public static final class Vehicle {
        public final String id, make, model, year, color;
        public final boolean catalogMatch;
        Vehicle(String id, String make, String model, String year, String color, boolean catalogMatch) {
            this.id = id; this.make = make; this.model = model; this.year = year; this.color = color;
            this.catalogMatch = catalogMatch;
        }
        public String title() { return (year.isEmpty() ? "" : year + " ") + make + " " + model; }
        public String label() { return title() + " · " + color; }
        public JSONObject aiContext() {
            try { return new JSONObject().put("make", make).put("model", model).put("year", year).put("color", color); }
            catch (Exception e) { throw new IllegalStateException(e); }
        }
        JSONObject json() {
            try { return aiContext().put("id", id).put("catalogMatch", catalogMatch); }
            catch (Exception e) { throw new IllegalStateException(e); }
        }
    }

    public boolean available() { return accountAvailable.getAsBoolean(); }

    public List<Vehicle> list() {
        synchronized (VehicleStore.class) {
            List<Vehicle> result = new ArrayList<>();
            if (!available()) return result;
            try {
                JSONArray array = new JSONArray(prefs.getString(prefix + "vehicles", "[]"));
                for (int i = 0; i < array.length(); i++) {
                    JSONObject v = array.getJSONObject(i);
                    result.add(new Vehicle(v.getString("id"), v.getString("make"), v.getString("model"),
                            v.getString("year"), v.getString("color"), v.optBoolean("catalogMatch")));
                }
            } catch (Exception e) { throw new IllegalStateException("Could not read vehicles", e); }
            return result;
        }
    }

    public Vehicle find(String id) {
        if (id == null) return null;
        for (Vehicle v : list()) if (v.id.equals(id)) return v;
        return null;
    }

    public Vehicle defaultVehicle() {
        List<Vehicle> all = list();
        String id = prefs.getString(prefix + "default", "");
        for (Vehicle v : all) if (v.id.equals(id)) return v;
        return all.isEmpty() ? null : all.get(0);
    }

    public boolean shouldOffer() { return available() && list().isEmpty(); }
    public boolean noticeAccepted() { return available() && prefs.getBoolean(prefix + "noticeAccepted", false); }

    public static boolean validName(String value) {
        return value != null && value.length() >= 1 && value.length() <= 48
                && value.matches("[\\p{L}\\p{N} .&'()+/_-]+");
    }

    public static boolean validYear(String year) {
        if (year.isEmpty()) return true;
        if (!year.matches("[0-9]{4}")) return false;
        int n = Integer.parseInt(year);
        return n >= 1900 && n <= java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 2;
    }

    public Vehicle add(String make, String model, String year, String color, boolean matched) {
        synchronized (VehicleStore.class) {
            if (!available() || !validName(make) || !validName(model) || !validYear(year)
                    || !java.util.Arrays.asList(COLORS).contains(color)) throw new IllegalArgumentException("Check your vehicle details.");
            List<Vehicle> all = list();
            if (all.size() >= MAX) throw new IllegalArgumentException("You can save up to 5 vehicles.");
            Vehicle v = new Vehicle(UUID.randomUUID().toString(), make, model, year, color, matched);
            for (Vehicle old : all) if (old.label().equalsIgnoreCase(v.label())) throw new IllegalArgumentException("This vehicle is already saved.");
            Vehicle preferred = defaultVehicle();
            all.add(v);
            save(all, preferred == null ? v.id : preferred.id, true);
            return v;
        }
    }

    public Vehicle update(String id, String make, String model, String year, String color, boolean matched) {
        synchronized (VehicleStore.class) {
            if (!available() || !validName(make) || !validName(model) || !validYear(year)
                    || !java.util.Arrays.asList(COLORS).contains(color)) throw new IllegalArgumentException("Check your vehicle details.");
            List<Vehicle> all = list();
            Vehicle updated = new Vehicle(id, make, model, year, color, matched);
            int index = -1;
            for (int i = 0; i < all.size(); i++) {
                Vehicle old = all.get(i);
                if (old.id.equals(id)) index = i;
                else if (old.label().equalsIgnoreCase(updated.label()))
                    throw new IllegalArgumentException("This vehicle is already saved.");
            }
            if (index < 0) throw new IllegalArgumentException("This vehicle is no longer saved.");
            Vehicle preferred = defaultVehicle();
            all.set(index, updated);
            save(all, preferred == null ? id : preferred.id, noticeAccepted());
            return updated;
        }
    }

    public void remove(String id) {
        synchronized (VehicleStore.class) {
            if (!available()) return;
            List<Vehicle> all = list();
            String selected = prefs.getString(prefix + "default", "");
            all.removeIf(v -> v.id.equals(id));
            if (selected.equals(id)) selected = all.isEmpty() ? "" : all.get(0).id;
            save(all, selected, noticeAccepted());
        }
    }

    public void setDefault(String id) {
        synchronized (VehicleStore.class) {
            if (available() && find(id) != null) {
                prefs.edit().putString(prefix + "default", id).apply();
                push();
            }
        }
    }

    private void save(List<Vehicle> all, String selected, boolean accepted) {
        JSONArray array = new JSONArray();
        for (Vehicle v : all) array.put(v.json());
        if (!prefs.edit().putString(prefix + "vehicles", array.toString()).putString(prefix + "default", selected)
                .putBoolean(prefix + "noticeAccepted", accepted).commit())
            throw new IllegalStateException("Could not save vehicle.");
        push();
    }

    private void push() {
        if (cloudUid != null && available()) VehicleCloud.push(cloudUid,
                prefs.getString(prefix + "vehicles", "[]"), prefs.getString(prefix + "default", ""),
                prefs.getBoolean(prefix + "noticeAccepted", false));
    }

    // Replace the local copy with the cloud one, without writing it back.
    void applyCloud(String vehicles, String selected, boolean accepted) {
        synchronized (VehicleStore.class) {
            if (!available()) return;
            try { new JSONArray(vehicles); }
            catch (org.json.JSONException invalid) { return; }
            prefs.edit().putString(prefix + "vehicles", vehicles).putString(prefix + "default", selected)
                    .putBoolean(prefix + "noticeAccepted", accepted).apply();
        }
    }

    void uploadExisting() {
        synchronized (VehicleStore.class) {
            if (!list().isEmpty()) push();
        }
    }
}
