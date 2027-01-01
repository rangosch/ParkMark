package com.example.parkmark.data;

import android.content.Context;
import android.util.Base64;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

@Database(
        entities = {
                UserProfile.class,
                ParkingLocation.class,
                ParkingPhoto.class,
                ParkingTimer.class,
                ParkingPermit.class,
                SyncRecord.class
        },
        version = 3,
        exportSchema = true
)
public abstract class ParkDatabase extends RoomDatabase {

    private static final Map<String, ParkDatabase> databases =
            new HashMap<>();

    public static final Migration MIGRATION_1_2 =
            new Migration(1, 2) {

                @Override
                public void migrate(SupportSQLiteDatabase database) {
                    database.execSQL(
                            "ALTER TABLE parking_locations ADD COLUMN garageName TEXT NOT NULL DEFAULT ''"
                    );
                }
            };

    public static final Migration MIGRATION_2_3 =
            new Migration(2, 3) {

                @Override
                public void migrate(SupportSQLiteDatabase database) {
                    database.execSQL(
                            "CREATE TABLE IF NOT EXISTS `sync_records` (`kind` TEXT NOT NULL, "
                                    + "`cloudId` TEXT NOT NULL, `localId` INTEGER NOT NULL, "
                                    + "`base` TEXT NOT NULL, PRIMARY KEY(`kind`, `cloudId`))"
                    );
                }
            };

    public abstract ParkDao dao();

    public static String accountKey(String uid) {
        return Base64.encodeToString(
                uid.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING
        );
    }

    public static ParkDatabase get(Context context) {

        FirebaseUser user = com.example.parkmark.util.AuthSession.currentUser();

        if (user == null || !user.isEmailVerified()) {
            throw new IllegalStateException("No verified user");
        }

        return getForUser(context, user.getUid());
    }

    public static synchronized ParkDatabase getForUser(
            Context context, String uid) {

        ParkDatabase database = databases.get(uid);

        if (database == null) {

            database = Room.databaseBuilder(
                            context.getApplicationContext(),
                            ParkDatabase.class,
                            "parkmark_" + accountKey(uid) + ".db"
                    )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build();

            databases.put(uid, database);
        }

        return database;
    }
}