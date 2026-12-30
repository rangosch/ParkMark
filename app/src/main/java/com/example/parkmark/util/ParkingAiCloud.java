package com.example.parkmark.util;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import com.example.parkmark.R;
import com.example.parkmark.data.ParkRepository;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

final class ParkingAiCloud {
    static boolean allowed(Context context) {
        return (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0
                && context.getString(R.string.parkmark_ai_backend_url).matches("https://[a-z0-9.-]+\\.workers\\.dev");
    }

    static JSONObject request(Context context, ParkRepository repository, String route, JSONObject body) throws Exception {
        if (!allowed(context) || !repository.isAvailableForAi()) throw new IllegalStateException("AI disabled");
        FirebaseUser user = com.example.parkmark.util.AuthSession.currentUser();
        if (user == null || !user.isEmailVerified() || !repository.ownsCurrentUser()) throw new IllegalStateException("Not signed in");
        android.util.Log.i("ParkMarkCloud", "Requesting Firebase Auth token");
        String auth = Tasks.await(user.getIdToken(false), 10, TimeUnit.SECONDS).getToken();
        android.util.Log.i("ParkMarkCloud", "Requesting App Check token");
        String check = Tasks.await(FirebaseAppCheck.getInstance().getAppCheckToken(false), 15, TimeUnit.SECONDS).getToken();
        if (auth == null || check == null || !repository.isAvailableForAi()
                || !repository.ownsCurrentUser()) throw new IllegalStateException("Account changed");

        android.util.Log.i("ParkMarkCloud", "Connecting to backend");
        HttpURLConnection connection = (HttpURLConnection) new URL(context.getString(R.string.parkmark_ai_backend_url) + route).openConnection();
        try {
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(55000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(body == null ? "GET" : "POST");
            connection.setRequestProperty("Authorization", "Bearer " + auth);
            connection.setRequestProperty("X-Firebase-AppCheck", check);
            connection.setRequestProperty("Accept", "application/json");
            if (body != null) {
                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setFixedLengthStreamingMode(data.length);
                try (java.io.OutputStream output = connection.getOutputStream()) { output.write(data); }
            }
            int code = connection.getResponseCode();
            android.util.Log.i("ParkMarkCloud", "Cloud HTTP status: " + code);
            if (code >= 300 && code < 400) throw new IllegalStateException("Redirect denied");
            try (InputStream input = code < 400 ? connection.getInputStream() : connection.getErrorStream();
                 ByteArrayOutputStream result = new ByteArrayOutputStream()) {
                if (input == null) throw new IllegalStateException("No response");
                byte[] buffer = new byte[2048];
                int n;
                while ((n = input.read(buffer)) != -1) {
                    if (result.size() + n > 16384) throw new IllegalStateException("Response too large");
                    result.write(buffer, 0, n);
                }
                if (!repository.isAvailableForAi()) throw new IllegalStateException("Account changed");
                return new JSONObject(result.toString("UTF-8"));
            }
        } finally { connection.disconnect(); }
    }
}
