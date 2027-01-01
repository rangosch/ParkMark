package com.example.parkmark.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;

// Remember which cloud document matches a local row and what both held at the last sync.
@Entity(tableName = "sync_records", primaryKeys = {"kind", "cloudId"})
public class SyncRecord {
    @NonNull public String kind = "";
    @NonNull public String cloudId = "";
    public long localId;
    @NonNull public String base = "";
}
