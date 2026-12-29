package com.example.parkmark.util;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class ParkingNotesAiTest {

    @Test public void usesOneRelevantPhotoOutOfFour() throws Exception {
        ParkingNotesAi.Result result = ParkingNotesAi.parse(
                "{\"relevantPhotos\":[2],\"notes\":\"Near the orange B3 pillar.\"}", 4);
        assertEquals(ParkingNotesAi.Status.OK, result.status);
        assertEquals(1, result.relevantCount);
        assertEquals(4, result.total);
        assertEquals("Near the orange B3 pillar.", result.notes);
    }

    @Test public void rejectsEntirelyIrrelevantSet() throws Exception {
        ParkingNotesAi.Result result = ParkingNotesAi.parse(
                "{\"relevantPhotos\":[],\"notes\":\"A pizza and a cat.\"}", 3);
        assertEquals(ParkingNotesAi.Status.NO_RELEVANT_PHOTOS, result.status);
        assertEquals("", result.notes);
    }

    @Test public void relevantPhotoWithoutLandmarksDoesNotInventDetails() throws Exception {
        ParkingNotesAi.Result result = ParkingNotesAi.parse(
                "{\"relevantPhotos\":[1],\"notes\":\"\"}", 1);
        assertEquals(ParkingNotesAi.Status.NO_DETAILS, result.status);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInvalidPhotoIndex() throws Exception {
        ParkingNotesAi.parse("{\"relevantPhotos\":[6],\"notes\":\"Invalid\"}", 5);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsDuplicatePhotoIndex() throws Exception {
        ParkingNotesAi.parse("{\"relevantPhotos\":[1,1],\"notes\":\"Invalid\"}", 2);
    }
}
