package com.droidlink.app

import com.google.firebase.FirebaseApp
import com.google.firebase.database.FirebaseDatabase

/** Keep the configured instance instead of resolving the original URL again after useEmulator. */
internal object DroidLinkFirebase {
    val database by lazy {
        if (BuildConfig.SPARK_PILOT) {
            val options = FirebaseApp.getInstance().options
            check(options.projectId == "droidlink-friends-test" &&
                options.databaseUrl == "https://droidlink-friends-test-default-rtdb.firebaseio.com") {
                "Device test build requires the isolated Spark project."
            }
        }
        FirebaseDatabase.getInstance().apply {
            if (BuildConfig.FRIENDS_LOCAL) {
                check(FirebaseApp.getInstance().options.projectId == "demo-droidlink")
                useEmulator("127.0.0.1", 9000)
            }
        }
    }
}
