package com.example.parkmark.util;

import android.content.Context;

import com.example.parkmark.data.CloudMerge;
import com.example.parkmark.data.ParkDatabase;
import com.example.parkmark.data.ParkRepository;
import com.example.parkmark.reminders.Reminders;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.WriteBatch;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

// Keep parkings, timers and permits in users/{uid} while the main screen is visible.
// Nothing is merged until the server has answered, so offline or new phones cannot erase data.
public final class ParkingCloud {
    private static final String[] KINDS = {CloudMerge.PARKINGS, CloudMerge.PERMITS};
    private static final ExecutorService DELETION = Executors.newSingleThreadExecutor();

    private final Context context;
    private final ParkRepository repository;
    private final List<ListenerRegistration> listeners = new ArrayList<>();
    private final Map<String, Boolean> ready = new HashMap<>(); // Main thread writes, IO reads.
    private final AtomicBoolean queued = new AtomicBoolean();
    private String uid;
    private volatile boolean stopped = true;

    public ParkingCloud(Context context, ParkRepository repository) {
        this.context = context.getApplicationContext();
        this.repository = repository;
    }

    private static CollectionReference collection(String uid, String kind) {
        return FirebaseFirestore.getInstance().collection("users").document(uid).collection(kind);
    }

    public void start() {
        FirebaseUser user = AuthSession.currentUser();
        if (!stopped || user == null || !user.isEmailVerified() || !repository.ownsCurrentUser()) return;
        stopped = false;
        uid = user.getUid();
        // Refresh the token so the security rules see a recently verified email.
        user.getIdToken(false).continueWithTask(task -> {
            boolean stale = task.isSuccessful()
                    && !Boolean.TRUE.equals(task.getResult().getClaims().get("email_verified"));
            return stale ? user.getIdToken(true) : task;
        }).addOnCompleteListener(task -> {
            if (stopped || !listeners.isEmpty()) return;
            for (String kind : KINDS) {
                listeners.add(collection(uid, kind).addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
                    if (error != null || snapshot == null) {
                        android.util.Log.w("ParkMarkCloud", "Could not load " + kind, error);
                        return;
                    }
                    synchronized (ready) { ready.put(kind, !snapshot.getMetadata().isFromCache()); }
                    sync();
                }));
            }
        });
    }

    public void stop() {
        stopped = true;
        for (ListenerRegistration listener : listeners) listener.remove();
        listeners.clear();
        synchronized (ready) { ready.clear(); }
    }

    // Safe to call after every local change; repeated calls are combined.
    public void sync() {
        if (stopped || !queued.compareAndSet(false, true)) return;
        ParkRepository.IO.execute(() -> {
            queued.set(false);
            boolean changed = false;
            for (String kind : KINDS) {
                try { changed |= sync(kind); }
                catch (Exception error) { android.util.Log.w("ParkMarkCloud", "Could not sync " + kind, error); }
            }
            if (changed) repository.refresh(null);
        });
    }

    private boolean sync(String kind) throws Exception {
        synchronized (ready) {
            if (stopped || !Boolean.TRUE.equals(ready.get(kind))) return false;
        }
        if (!repository.isAvailableForAi()) return false;
        CollectionReference documents = collection(uid, kind);
        // The listener keeps this cache current, including writes that are still pending.
        Map<String, String> remote = new HashMap<>();
        for (DocumentSnapshot document : Tasks.await(documents.get(Source.CACHE)).getDocuments()) {
            String data = document.getString("data");
            if (data != null) remote.put(document.getId(), data);
        }
        ParkDatabase database = ParkDatabase.getForUser(context, uid);
        boolean[] changed = new boolean[1];
        database.runInTransaction(() -> {
            CloudMerge.Result result = CloudMerge.merge(database.dao(), kind, remote, System.currentTimeMillis());
            for (Map.Entry<String, String> write : result.writes.entrySet()) {
                if (write.getValue() == null) documents.document(write.getKey()).delete();
                else documents.document(write.getKey()).set(Collections.singletonMap("data", write.getValue()));
            }
            String type = CloudMerge.PARKINGS.equals(kind) ? "timer" : "permit";
            for (long id : result.cancelled) Reminders.cancel(context, type, id);
            changed[0] = result.localChanged;
        });
        return changed[0];
    }

    // Account deletion needs the server to confirm, so this fails when offline.
    public static Task<Void> deleteAll(String uid) {
        return Tasks.withTimeout(Tasks.call(DELETION, () -> {
            for (String kind : KINDS) {
                List<DocumentSnapshot> documents = Tasks.await(collection(uid, kind).get(Source.SERVER)).getDocuments();
                for (int start = 0; start < documents.size(); start += 400) {
                    WriteBatch batch = FirebaseFirestore.getInstance().batch();
                    for (DocumentSnapshot document : documents.subList(start, Math.min(start + 400, documents.size())))
                        batch.delete(document.getReference());
                    Tasks.await(batch.commit());
                }
            }
            return null;
        }), 30, TimeUnit.SECONDS);
    }
}
