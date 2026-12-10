# Moonshine binds native methods through JNI and reflection-backed event classes.
-keep class ai.moonshine.voice.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
