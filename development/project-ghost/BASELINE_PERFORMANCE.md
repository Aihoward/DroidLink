# Baseline performance
Source: v3.7, e551bf9a01324ce7100227bbb1ba75ce4ea9754a.
No gameplay measurements. No Android device connected when ADB checked. Unknown values must remain unavailable, never zero.
Build requires Gradle 9.5.0 (wrapper), AGP 9.3.1, API 37, NDK 27.0.12077973, WebRTC 144.7559.12 and Compose BOM 2026.02.01. Windows toolchain uses verified Temurin 21. Unit suite and APK baseline pending completion of SDK installation.
Latency targets in the request remain aspirational. A successful JVM utility test says nothing about Android responsiveness.

Toolchain correction: gradle/gradle-daemon-jvm.properties pins daemon Java 25; wrapper provisioned Temurin 25.0.3 automatically. JAVA_HOME 21 is the launcher and standalone-check JDK. AGP selected Build Tools 36.0.0 automatically in addition to installed 37.0.0. Run Android builds sequentially to avoid shared SDK/cache contention.

Build verified: pristine v3.7 and instrumentation branch both assembleDebug and testDebugUnitTest successful, 78 tests each. No physical latency values available.
