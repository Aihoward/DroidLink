# v4 development changelog
Unreleased, incomplete. Created isolated feat/v4.0-project-ghost branch from exact v3.7 source. Added bounded local controller-handler percentile instrumentation with standalone JVM correctness checks. Clarified ACK estimate log field. Added initial audit, recovery notes and benchmark procedure. No profile/codec/transport defaults changed. No published APK, device measurements or verified recomp support.

Debug test APK now installs separately as DroidLink Ghost Test (com.droidlink.app.ghost). Installed and launched on Odin 3 with user permission; original v3.7 verified present. All 78 unit tests pass. Remote gameplay tests pending.

Retain and flush final analog state after the rate-limit window; cancel pending state on reset/change/cleanup. Added scheduler regression tests and Odin instrumented tests. Local results in ODIN_LOCAL_RESULTS.md.
