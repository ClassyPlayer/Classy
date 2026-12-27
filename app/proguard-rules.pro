# R8 / ProGuard rules for the release build. The release build is not shrunk today
# (minifyEnabled = false in app/build.gradle), so there are none. If shrinking is
# turned on, keep at least the JNI classes of the native libraries here, for example
# com.themoon.y1.games.FliwheelBridge, whose symbols liblitewheel_android.so binds by name.
