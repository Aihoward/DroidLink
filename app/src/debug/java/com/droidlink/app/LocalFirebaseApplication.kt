package com.droidlink.app

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.FirebaseDatabase

/** Debug uses adb reverse for both emulators. It never falls back to a live Firebase project. */
class LocalFirebaseApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        check(FirebaseApp.getInstance().options.projectId == "demo-droidlink")
        FirebaseAuth.getInstance().useEmulator("127.0.0.1", 9099)
        FirebaseDatabase.getInstance().useEmulator("127.0.0.1", 9000)
    }
}
