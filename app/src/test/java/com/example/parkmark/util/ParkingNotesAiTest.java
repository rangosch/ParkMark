package com.example.parkmark.util;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE)
public class ParkingNotesAiTest {

    @Test public void usesOneRelevantPhotoOutOfThree() throws Exception {
        ParkingNotesAi.Result result = ParkingNotesAi.parse(
                "{\"relevantPhotos\":[2],\"notes\":\"Near the orange B3 pillar.\"}", 3);
        assertEquals(ParkingNotesAi.Status.OK, result.status);
        assertEquals(1, result.relevantCount);
        assertEquals(3, result.total);
        assertEquals("Near the orange B3 pillar.", result.notes);
    }

    @Test public void onlyFirstThreePhotosAreSelectedWithoutMutatingDraft() {
        java.util.List<String> draft = new java.util.ArrayList<>(java.util.Arrays.asList("a", "b", "c", "d", "e"));
        java.util.List<String> selected = ParkingNotesAi.selectedPhotos(draft);
        assertEquals(java.util.Arrays.asList("a", "b", "c"), selected);
        assertEquals(5, draft.size());
        draft.remove(0);
        assertEquals(java.util.Arrays.asList("b", "c", "d"), ParkingNotesAi.selectedPhotos(draft));
        assertEquals(java.util.Arrays.asList("a", "b", "c"), selected);
        assertEquals(java.util.Collections.emptyList(), ParkingNotesAi.selectedPhotos(java.util.Collections.emptyList()));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsProviderResultForFourPhotos() throws Exception {
        ParkingNotesAi.parse("{\"relevantPhotos\":[1],\"notes\":\"Example\"}", 4);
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
        ParkingNotesAi.parse("{\"relevantPhotos\":[4],\"notes\":\"Invalid\"}", 3);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsDuplicatePhotoIndex() throws Exception {
        ParkingNotesAi.parse("{\"relevantPhotos\":[1,1],\"notes\":\"Invalid\"}", 2);
    }
}
