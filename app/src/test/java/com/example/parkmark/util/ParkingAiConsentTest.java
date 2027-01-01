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
public class ParkingAiConsentTest {
    @Test public void consentIsVersionedAccountScopedAndClearedWithAccount() {
        Context context = RuntimeEnvironment.getApplication();
        String a = "consent-test-a", b = "consent-test-b";
        ParkingAiUsage.clear(context, a);
        ParkingAiUsage.clear(context, b);
        context.getSharedPreferences("parking_ai_" + a, Context.MODE_PRIVATE).edit()
                .putBoolean("skip_cloud_consent_v1", true).commit();
        assertFalse(ParkingAiUsage.skipConsentNotice(context, a));
        ParkingAiUsage.rememberConsent(context, a);
        assertTrue(ParkingAiUsage.skipConsentNotice(context, a));
        assertFalse(ParkingAiUsage.skipConsentNotice(context, b));
        ParkingAiUsage.clear(context, a);
        assertFalse(ParkingAiUsage.skipConsentNotice(context, a));
    }
}
