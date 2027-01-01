package com.example.parkmark;

import android.app.Application;
import com.google.firebase.FirebaseApp;

public class ParkMarkApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        FirebaseApp.initializeApp(this);
        AppCheckInstaller.install();
    }
}
