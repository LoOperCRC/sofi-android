-keep class com.sun.jna.* { *; }
-keepclassmembers class * extends com.sun.jna.* { public *; }

# JNA references java.awt (desktop-only), safe to ignore on Android
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# protobuf-lite reflects on generated message fields by name
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite$Builder { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
-keep class org.stypox.dicio.settings.datastore.** { *; }
