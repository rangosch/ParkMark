package com.example.parkmark.util;

import android.app.Application;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class VehicleStoreTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private VehicleStore store(String key) {
        return new VehicleStore(context, key, () -> true);
    }

    @Test public void firstOfferAndNoticeStayDismissedAfterAddingAndRemoving() {
        VehicleStore a = store("account-a");
        assertTrue(a.shouldOffer());
        assertFalse(a.noticeAccepted());
        VehicleStore.Vehicle v = a.add("Toyota", "Corolla", "2022", "Silver", true);
        assertFalse(a.shouldOffer());
        assertTrue(a.noticeAccepted());
        assertEquals(v.id, a.defaultVehicle().id);
        a.remove(v.id);
        assertTrue(store("account-a").list().isEmpty());
        assertFalse(store("account-a").shouldOffer());
        assertTrue(store("account-a").noticeAccepted());
    }

    @Test public void skippingOfferDoesNotDismissNoticeForFutureMenuAdd() {
        VehicleStore a = store("account-a");
        a.dismissOffer();
        assertFalse(store("account-a").shouldOffer());
        assertFalse(a.noticeAccepted());
        a.add("Honda", "Civic", "", "Blue", false);
        assertTrue(a.noticeAccepted());
    }

    @Test public void accountsAreIsolatedAndDeletionClearsOnlyOne() {
        VehicleStore a = store("account-a"), b = store("account-b");
        VehicleStore.Vehicle one = a.add("Toyota", "Corolla", "", "Red", false);
        VehicleStore.Vehicle two = a.add("Honda", "Civic", "2021", "Blue", true);
        a.setDefault(two.id);
        assertEquals(two.id, store("account-a").defaultVehicle().id);
        a.remove(two.id);
        assertEquals(one.id, a.defaultVehicle().id);
        assertTrue(b.list().isEmpty());
        b.add("Ford", "Focus", "2017", "Gray", false);
        VehicleStore.clearAccountData(context, "account-a");
        assertTrue(a.shouldOffer());
        assertFalse(a.noticeAccepted());
        assertEquals(1, b.list().size());
        assertTrue(new VehicleStore(context, "account-b", () -> false).list().isEmpty());
    }

    @Test public void limitAndDuplicateProtectStoreAndAiContextContainsOnlyAttributes() {
        VehicleStore a = store("account-a");
        VehicleStore.Vehicle v = a.add("Toyota", "Corolla", "2022", "Silver", true);
        assertEquals(4, v.aiContext().length());
        assertFalse(v.aiContext().has("id"));
        assertFalse(v.aiContext().has("catalogMatch"));
        try { a.add("Toyota", "Corolla", "2022", "Silver", true); fail(); }
        catch (IllegalArgumentException expected) {}
        for (int i = 0; i < 4; i++) a.add("Honda", "Model " + i, "", "Blue", false);
        try { a.add("Ford", "Focus", "", "Red", false); fail(); }
        catch (IllegalArgumentException expected) {}
        assertEquals(5, a.list().size());
    }
    @Test public void editKeepsIdDefaultAndOrderEvenAtLimit() {
        VehicleStore a = store("edit-account");
        VehicleStore.Vehicle first = a.add("KIA", "Forte", "", "Other", false);
        VehicleStore.Vehicle second = a.add("Toyota", "Corolla", "2022", "Silver", true);
        a.setDefault(second.id);
        for (int i = 0; i < 3; i++) a.add("Honda", "Model " + i, "", "Blue", false);
        VehicleStore.Vehicle edited = a.update(second.id, "Toyota", "Corolla", "2023", "Black", true);
        assertEquals(second.id, edited.id);
        assertEquals(5, a.list().size());
        assertEquals(first.id, a.list().get(0).id);
        assertEquals(edited.label(), store("edit-account").defaultVehicle().label());
        assertEquals("Black", a.find(second.id).color);
        try { a.update(second.id, first.make, first.model, first.year, first.color, false); fail(); }
        catch (IllegalArgumentException expected) {}
        assertEquals("Black", a.find(second.id).color);
        try { a.update("missing", "Ford", "Focus", "", "Red", false); fail(); }
        catch (IllegalArgumentException expected) {}
        assertEquals(5, a.list().size());
    }
}
