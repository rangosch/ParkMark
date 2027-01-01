package com.example.parkmark;

import androidx.room.Room;
import com.example.parkmark.data.*;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

// Two in-memory phones share one fake cloud.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class CloudMergeTest {
    private final Map<String, String> cloud = new HashMap<>();

    private static ParkDao phone() {
        return Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), ParkDatabase.class)
                .allowMainThreadQueries().build().dao();
    }

    private CloudMerge.Result sync(ParkDao dao, String kind) {
        CloudMerge.Result result = CloudMerge.merge(dao, kind, new HashMap<>(cloud), 1_000);
        result.writes.forEach((id, data) -> {
            if (data == null) cloud.remove(id); else cloud.put(id, data);
        });
        return result;
    }

    private static long park(ParkDao dao, long savedAt) {
        if (dao.getUser() == null) dao.insertUser(new UserProfile());
        dao.endCurrent();
        ParkingLocation location = new ParkingLocation();
        location.savedAt = savedAt;
        return dao.insertLocation(location);
    }

    @Test public void newPhoneRestoresParkingAndTimerWithoutErasingTheCloud() {
        ParkDao first = phone(), second = phone();
        ParkingTimer timer = new ParkingTimer();
        timer.locationId = park(first, 10);
        timer.expirationTime = 5_000;
        first.insertTimer(timer);
        sync(first, CloudMerge.PARKINGS);
        CloudMerge.Result restored = sync(second, CloudMerge.PARKINGS);
        assertTrue(restored.writes.isEmpty());
        assertEquals(1, cloud.size());
        assertEquals(5_000, second.timer(second.current().id).expirationTime);
        assertTrue(sync(second, CloudMerge.PARKINGS).writes.isEmpty());
    }

    @Test public void editsAndDeletionsTravelBetweenPhones() {
        ParkDao first = phone(), second = phone();
        first.insertUser(new UserProfile());
        ParkingPermit permit = new ParkingPermit();
        permit.name = "Campus";
        permit.id = first.insertPermit(permit);
        sync(first, CloudMerge.PERMITS);
        sync(second, CloudMerge.PERMITS);
        ParkingPermit copy = second.permits().get(0);
        copy.name = "Garage C";
        second.updatePermit(copy);
        sync(second, CloudMerge.PERMITS);
        sync(first, CloudMerge.PERMITS);
        assertEquals("Garage C", first.permit(permit.id).name);
        first.deletePermit(permit.id);
        sync(first, CloudMerge.PERMITS);
        assertTrue(cloud.isEmpty());
        assertEquals(1, sync(second, CloudMerge.PERMITS).cancelled.size());
        assertTrue(second.permits().isEmpty());
    }

    @Test public void onlyTheNewestParkingStaysActive() {
        ParkDao first = phone(), second = phone();
        park(first, 10);
        park(second, 20);
        sync(first, CloudMerge.PARKINGS);
        sync(second, CloudMerge.PARKINGS);
        sync(first, CloudMerge.PARKINGS);
        assertEquals(20, first.current().savedAt);
        assertEquals(20, second.current().savedAt);
        assertEquals(1, first.locations().stream().filter(item -> item.active).count());
        assertEquals(2, second.locations().size());
    }

    @Test public void unreadableCloudDocumentChangesNothing() {
        ParkDao dao = phone();
        cloud.put("broken", "not json");
        assertTrue(sync(dao, CloudMerge.PARKINGS).writes.isEmpty());
        assertTrue(dao.locations().isEmpty());
        assertEquals("not json", cloud.get("broken"));
    }
}
