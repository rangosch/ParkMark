package com.example.parkmark;

import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory;

final class AppCheckInstaller {
    static void install() {
        FirebaseAppCheck appCheck = FirebaseAppCheck.getInstance();
        appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance());
        android.util.Log.i("ParkMarkCheck", "Debug provider installed");

appCheck.getAppCheckToken(true)
    .addOnSuccessListener(token ->
        android.util.Log.i("ParkMarkCheck", "App Check successful"))
    .addOnFailureListener(error ->
        android.util.Log.e("ParkMarkCheck", "App Check failed", error));
    }
}
