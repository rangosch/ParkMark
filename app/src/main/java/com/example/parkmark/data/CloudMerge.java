package com.example.parkmark.data;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

// Three-way merge between Room, the cloud and the last synced copy. It has no Firebase code,
// so it can be tested with a plain database. Photos and notification delivery stay on the phone.
public final class CloudMerge {
    public static final String PARKINGS = "parkings";
    public static final String PERMITS = "permits";

    public static final class Result {
        // Cloud writes: document id to new content, or null to delete the document.
        public final Map<String, String> writes = new LinkedHashMap<>();
        // Local ids whose alarms must be cancelled because the cloud removed them.
        public final List<Long> cancelled = new ArrayList<>();
        public boolean localChanged;
    }

    private CloudMerge() { }

    // Call inside a database transaction. "remote" holds every cloud document of this kind.
    public static Result merge(ParkDao dao, String kind, Map<String, String> remote, long now) {
        if (dao.getUser() == null) dao.insertUser(new UserProfile());
        Result result = new Result();
        Map<String, SyncRecord> records = new LinkedHashMap<>();
        Set<Long> known = new LinkedHashSet<>();
        for (SyncRecord record : dao.syncRecords(kind)) {
            records.put(record.cloudId, record);
            known.add(record.localId);
        }
        for (long id : localIds(dao, kind)) {
            if (known.contains(id)) continue;
            SyncRecord record = record(kind, UUID.randomUUID().toString(), id);
            records.put(record.cloudId, record);
        }
        Set<String> ids = new LinkedHashSet<>(records.keySet());
        ids.addAll(remote.keySet());

        // First take what changed in the cloud. An edit wins over a deletion on the other side.
        for (String cloudId : ids) {
            SyncRecord record = records.get(cloudId);
            if (record == null) record = record(kind, cloudId, 0);
            String base = record.base.isEmpty() ? null : record.base;
            String local = read(dao, kind, record.localId);
            String cloud = remote.get(cloudId);
            if (Objects.equals(local, cloud) || Objects.equals(cloud, base)
                    || (cloud == null && !Objects.equals(local, base))) continue;
            if (cloud == null) {
                delete(dao, kind, record.localId);
                result.cancelled.add(record.localId);
            } else {
                try { record.localId = write(dao, kind, record.localId, new JSONObject(cloud), now, result); }
                catch (JSONException invalid) { continue; } // Never overwrite data with a bad document.
                records.put(cloudId, record);
            }
            result.localChanged = true;
        }
        if (PARKINGS.equals(kind)) keepOneActive(dao, result);

        // Then send what is different on this phone.
        for (String cloudId : ids) {
            SyncRecord record = records.get(cloudId);
            if (record == null) continue;
            String local = read(dao, kind, record.localId);
            String cloud = remote.get(cloudId);
            if (!Objects.equals(local, cloud)) {
                if (local != null && cloud != null && !readable(cloud)) continue;
                result.writes.put(cloudId, local);
            }
            if (local == null) dao.deleteSyncRecord(kind, cloudId);
            else {
                record.base = local;
                dao.putSyncRecord(record);
            }
        }
        return result;
    }

    private static boolean readable(String json) {
        try { new JSONObject(json); return true; }
        catch (JSONException invalid) { return false; }
    }

    private static SyncRecord record(String kind, String cloudId, long localId) {
        SyncRecord record = new SyncRecord();
        record.kind = kind;
        record.cloudId = cloudId;
        record.localId = localId;
        return record;
    }

    private static List<Long> localIds(ParkDao dao, String kind) {
        List<Long> ids = new ArrayList<>();
        if (PARKINGS.equals(kind)) for (ParkingLocation item : dao.locations()) ids.add(item.id);
        else for (ParkingPermit item : dao.permits()) ids.add(item.id);
        return ids;
    }

    private static String read(ParkDao dao, String kind, long id) {
        try {
            if (PARKINGS.equals(kind)) {
                ParkingLocation item = dao.location(id);
                if (item == null) return null;
                ParkingTimer timer = dao.timer(id);
                return new JSONObject().put("latitude", item.latitude).put("longitude", item.longitude)
                        .put("address", item.address).put("garageName", item.garageName)
                        .put("garageLevel", item.garageLevel).put("parkingSpot", item.parkingSpot)
                        .put("notes", item.notes).put("savedAt", item.savedAt).put("active", item.active)
                        .put("timer", timer == null ? JSONObject.NULL : new JSONObject()
                                .put("expirationTime", timer.expirationTime).put("reminderTime", timer.reminderTime)
                                .put("notificationEnabled", timer.notificationEnabled))
                        .toString();
            }
            ParkingPermit item = dao.permit(id);
            if (item == null) return null;
            return new JSONObject().put("name", item.name).put("expirationDate", item.expirationDate)
                    .put("reminderDate", item.reminderDate).put("notificationEnabled", item.notificationEnabled)
                    .toString();
        } catch (JSONException error) { throw new IllegalStateException(error); }
    }

    private static void delete(ParkDao dao, String kind, long id) {
        if (PARKINGS.equals(kind)) dao.deleteLocation(id); // Photos and timer rows cascade.
        else dao.deletePermit(id);
    }

    // Parse everything before touching the database, so a bad document changes nothing.
    private static long write(ParkDao dao, String kind, long id, JSONObject data, long now, Result result)
            throws JSONException {
        if (PARKINGS.equals(kind)) {
            ParkingLocation item = dao.location(id);
            boolean exists = item != null;
            if (!exists) item = new ParkingLocation();
            item.latitude = data.getDouble("latitude");
            item.longitude = data.getDouble("longitude");
            item.address = data.getString("address");
            item.garageName = data.getString("garageName");
            item.garageLevel = data.getString("garageLevel");
            item.parkingSpot = data.getString("parkingSpot");
            item.notes = data.getString("notes");
            item.savedAt = data.getLong("savedAt");
            item.active = data.getBoolean("active");
            ParkingTimer incoming = null;
            if (!data.isNull("timer")) {
                JSONObject value = data.getJSONObject("timer");
                incoming = new ParkingTimer();
                incoming.expirationTime = value.getLong("expirationTime");
                incoming.reminderTime = value.getLong("reminderTime");
                incoming.notificationEnabled = value.getBoolean("notificationEnabled");
            }
            if (exists) dao.updateLocation(item); else item.id = dao.insertLocation(item);
            ParkingTimer old = dao.timer(item.id);
            if (incoming == null) {
                if (old != null) { dao.deleteTimer(item.id); result.cancelled.add(item.id); }
            } else if (old == null || old.expirationTime != incoming.expirationTime
                    || old.reminderTime != incoming.reminderTime
                    || old.notificationEnabled != incoming.notificationEnabled) {
                incoming.locationId = item.id;
                // Do not replay notifications for times that already passed on another phone.
                incoming.reminderDelivered = incoming.reminderTime <= now;
                incoming.expirationDelivered = incoming.expirationTime <= now;
                if (old == null) dao.insertTimer(incoming);
                else { incoming.id = old.id; dao.updateTimer(incoming); }
            }
            return item.id;
        }
        ParkingPermit item = dao.permit(id);
        boolean exists = item != null;
        if (!exists) item = new ParkingPermit();
        item.name = data.getString("name");
        item.expirationDate = data.getLong("expirationDate");
        item.reminderDate = data.getLong("reminderDate");
        item.notificationEnabled = data.getBoolean("notificationEnabled");
        item.reminderDelivered = item.reminderDate <= now;
        item.expirationDelivered = item.expirationDate <= now;
        if (exists) { dao.updatePermit(item); return item.id; }
        return dao.insertPermit(item);
    }

    // Two phones may each have had a current spot: keep only the newest one active.
    private static void keepOneActive(ParkDao dao, Result result) {
        boolean found = false;
        for (ParkingLocation item : dao.locations()) { // Newest first.
            if (!item.active) continue;
            if (!found) { found = true; continue; }
            item.active = false;
            dao.updateLocation(item);
            result.localChanged = true;
        }
    }
}
