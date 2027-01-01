package com.example.parkmark.util;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class VehicleCatalog {
    public static final ExecutorService IO = Executors.newFixedThreadPool(2);
    private static final String BASE = "https://vpic.nhtsa.dot.gov/api/vehicles/";
    private static final long TTL = 7L * 24 * 60 * 60 * 1000;
    private VehicleCatalog() {}

    public static Map<String, Integer> makes(Context context) throws Exception {
        JSONArray result = request(context, "GetAllMakes", "makes");
        Map<String, Integer> makes = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < result.length(); i++) {
            JSONObject item = result.getJSONObject(i);
            String name = item.optString("Make_Name").trim();
            int id = item.optInt("Make_ID", -1);
            if (VehicleStore.validName(name) && id > 0) makes.put(name, id);
        }
        return makes;
    }

    public static List<String> models(Context context, int makeId, String year) throws Exception {
        boolean useYear = !year.isEmpty() && VehicleStore.validYear(year) && Integer.parseInt(year) > 1995;
        String route = useYear ? "GetModelsForMakeIdYear/makeId/" + makeId + "/modelyear/" + year
                : "GetModelsForMakeId/" + makeId;
        JSONArray result = request(context, route, "models_" + makeId + "_" + (useYear ? year : "all"));
        java.util.Set<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < result.length(); i++) {
            String name = result.getJSONObject(i).optString("Model_Name").trim();
            if (VehicleStore.validName(name)) names.add(name);
        }
        return new ArrayList<>(names);
    }

    private static JSONArray request(Context context, String route, String key) throws Exception {
        java.io.File dir = new java.io.File(context.getCacheDir(), "vehicle_catalog");
        if (!dir.exists()) dir.mkdirs();
        java.io.File file = new java.io.File(dir, key + ".json");
        if (file.isFile() && System.currentTimeMillis() - file.lastModified() < TTL) {
            try (InputStream in = new java.io.FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) != -1) { if (out.size() + n > 4_000_000) throw new java.io.IOException("Cache too large"); out.write(b, 0, n); } return new JSONArray(out.toString("UTF-8")); }
            catch (Exception ignored) { }
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + route + "?format=json").openConnection();
        try {
            conn.setConnectTimeout(8000); conn.setReadTimeout(10000);
            conn.setInstanceFollowRedirects(false); conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) throw new java.io.IOException("Catalog unavailable");
            try (InputStream in = conn.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192]; int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > 4_000_000) throw new java.io.IOException("Catalog too large");
                    out.write(buffer, 0, n);
                }
                JSONArray results = new JSONObject(out.toString("UTF-8")).getJSONArray("Results");
                if (results.length() > 0) {
                    try (java.io.FileOutputStream cache = new java.io.FileOutputStream(file)) { cache.write(results.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                    catch (Exception ignored) { }
                }
                return results;
            }
        } finally { conn.disconnect(); }
    }
}
