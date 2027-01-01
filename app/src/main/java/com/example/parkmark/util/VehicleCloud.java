package com.example.parkmark.util;

import android.app.Activity;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.MetadataChanges;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

// Mirror the signed-in user's vehicles to users/{uid}/settings/vehicles.
// The local copy in VehicleStore keeps the screens working without a connection.
public final class VehicleCloud {
    private VehicleCloud() { }

    private static DocumentReference document(String uid) {
        return FirebaseFirestore.getInstance()
                .collection("users").document(uid)
                .collection("settings").document("vehicles");
    }

    // Firestore queues this write and sends it when the phone is online.
    static void push(String uid, String vehicles, String selected, boolean noticeAccepted) {
        Map<String, Object> data = new HashMap<>();
        data.put("vehicles", vehicles);
        data.put("default", selected);
        data.put("noticeAccepted", noticeAccepted);
        document(uid).set(data).addOnFailureListener(error ->
                android.util.Log.w("ParkMarkCloud", "Could not save vehicles", error));
    }

    // Keep this screen up to date. The listener is removed automatically when the activity stops.
    public static void listen(Activity activity, VehicleStore store, Runnable changed) {
        FirebaseUser user = AuthSession.currentUser();
        if (user == null || !user.isEmailVerified() || !store.available()) return;
        String uid = user.getUid();
        // Refresh the token so the security rules see a recently verified email.
        user.getIdToken(false).continueWithTask(task -> {
            boolean stale = task.isSuccessful()
                    && !Boolean.TRUE.equals(task.getResult().getClaims().get("email_verified"));
            return stale ? user.getIdToken(true) : task;
        }).addOnCompleteListener(activity, task -> {
            if (activity.isFinishing() || activity.isDestroyed() || !store.available()) return;
            document(uid).addSnapshotListener(activity, MetadataChanges.INCLUDE, (snapshot, error) -> {
                if (error != null || snapshot == null) {
                    android.util.Log.w("ParkMarkCloud", "Could not load vehicles", error);
                    return;
                }
                if (snapshot.exists()) {
                    String vehicles = snapshot.getString("vehicles");
                    String selected = snapshot.getString("default");
                    if (vehicles == null) return;
                    store.applyCloud(vehicles, selected == null ? "" : selected,
                            Boolean.TRUE.equals(snapshot.getBoolean("noticeAccepted")));
                    changed.run();
                } else if (!snapshot.getMetadata().isFromCache()) {
                    store.uploadExisting(); // First run: move vehicles already on this phone.
                }
            });
        });
    }

    // Account deletion needs the server to confirm, so this fails when offline.
    public static Task<Void> delete(String uid) {
        return Tasks.withTimeout(document(uid).delete(), 15, TimeUnit.SECONDS);
    }
}
