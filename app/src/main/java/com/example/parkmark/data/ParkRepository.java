package com.example.parkmark.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.example.parkmark.reminders.Reminders;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ParkRepository {

    public static final ExecutorService IO =
            Executors.newSingleThreadExecutor();

    private static final Map<String, ParkRepository> repositories =
            new HashMap<>();

    private final ParkDatabase database;
    private final Context context;
    private final String uid;

    private volatile boolean closing = false;

    private final MutableLiveData<ParkingState> state =
            new MutableLiveData<>();

    private final Handler main =
            new Handler(Looper.getMainLooper());

    public interface Operation {
        void run(ParkDao dao) throws Exception;
    }

    public interface Completion {
        void done(Exception error);
    }

    private ParkRepository(Context context, String uid) {
        this.context = context.getApplicationContext();
        this.uid = uid;
        database = ParkDatabase.getForUser(context, uid);
    }

    public static synchronized ParkRepository get(Context context) {

        FirebaseUser user = com.example.parkmark.util.AuthSession.currentUser();

        if (user == null || !user.isEmailVerified()) {
            throw new IllegalStateException("No verified user");
        }

        String uid = user.getUid();

        ParkRepository repository = repositories.get(uid);

        if (repository == null) {
            repository = new ParkRepository(context, uid);
            repositories.put(uid, repository);
        }

        return repository;
    }

    public String getAccountKey() {
        return ParkDatabase.accountKey(uid);
    }

    public boolean ownsCurrentUser() {

        FirebaseUser user = com.example.parkmark.util.AuthSession.currentUser();

        return user != null
                && user.isEmailVerified()
                && uid.equals(user.getUid());
    }

    public boolean isAvailableForAi() {
        return !closing && ownsCurrentUser();
    }

    public ParkDao dao() {
        return database.dao();
    }

    public LiveData<ParkingState> state() {
        return state;
    }

    public void refresh(Completion completion) {
        change(dao -> {
            if (dao.getUser() == null) {
                dao.insertUser(new UserProfile());
            }
        }, completion);
    }

    public synchronized void change(
            Operation operation, Completion completion) {

        if (closing || !ownsCurrentUser()) {
            main.post(() -> {
                if (completion != null) {
                    completion.done(
                            new IllegalStateException("Account unavailable")
                    );
                }
            });
            return;
        }

        IO.execute(() -> {

            try {

                if (!ownsCurrentUser()) {
                    throw new IllegalStateException("Account changed");
                }

                database.runInTransaction(() -> {
                    try {

                        ParkDao dao = database.dao();

                        if (dao.getUser() == null) {
                            dao.insertUser(new UserProfile());
                        }

                        operation.run(dao);

                    } catch (Exception error) {
                        throw new OperationException(error);
                    }
                });

                try {
                    Reminders.reconcile(context, database.dao());
                } catch (RuntimeException error) {
                    android.util.Log.e(
                            "ParkMark",
                            "Could not reconcile reminders",
                            error
                    );
                }

                ParkingState snapshot =
                        new ParkingState(database.dao());

                main.post(() -> {

                    if (ownsCurrentUser() && !closing) {
                        state.setValue(snapshot);
                    }

                    if (completion != null) {
                        completion.done(null);
                    }
                });

            } catch (Exception error) {

                main.post(() -> {
                    if (completion != null) {
                        completion.done(error);
                    }
                });
            }
        });
    }

    private void cancelReminders() {

        ParkDao dao = database.dao();

        for (ParkingTimer timer : dao.allTimers()) {
            Reminders.cancel(
                    context, "timer", timer.locationId
            );
        }

        for (ParkingPermit permit : dao.permits()) {
            Reminders.cancel(
                    context, "permit", permit.id
            );
        }

        Reminders.cancel(context, "cleanup", 0);
    }

    public synchronized void prepareSignOut(
            Completion completion) {

        if (closing) {
            main.post(() -> completion.done(
                    new IllegalStateException("Account busy")
            ));
            return;
        }

        closing = true;

        IO.execute(() -> {
            try {

                if (!ownsCurrentUser()) {
                    throw new IllegalStateException("Account changed");
                }

                cancelReminders();

                main.post(() -> completion.done(null));

            } catch (Exception error) {

                closing = false;
                main.post(() -> completion.done(error));
            }
        });
    }

    public synchronized void clearAccountData(
            Completion completion) {

        if (closing) {
            main.post(() -> completion.done(
                    new IllegalStateException("Account busy")
            ));
            return;
        }

        closing = true;

        IO.execute(() -> {

            try {

                if (!ownsCurrentUser()) {
                    throw new IllegalStateException("Account changed");
                }

                cancelReminders();

                com.example.parkmark.util.PhotoStorage
                        .deleteAccountPhotos(
                                context, getAccountKey()
                        );

                com.example.parkmark.util.ParkingNotesAi
                        .clearAccountData(context, getAccountKey());

                com.example.parkmark.util.VehicleStore.clearAccountData(context, getAccountKey());

                database.clearAllTables();

                main.post(() -> completion.done(null));

            } catch (Exception error) {
                closing = false;
                main.post(() -> completion.done(error));
            }
        });
    }

    public void resumeAccount() {
        closing = false;
    }

    public void releaseAccount() {
        synchronized (ParkRepository.class) {

            if (repositories.get(uid) == this) {
                repositories.remove(uid);
            }
        }
    }

    private static class OperationException
            extends RuntimeException {

        OperationException(Exception cause) {
            super(cause);
        }
    }
}