-keep class com.sun.jna.* { *; }
-keepclassmembers class * extends com.sun.jna.* { public *; }

# JNA references java.awt (desktop-only), safe to ignore on Android
-dontwarn java.awt.**
-dontwarn com.sun.jna.**
