# JNI methods are accessed from native code.
-keepclasseswithmembernames class * { native <methods>; }
-keep class com.gikoko.glocal.core.engine.** { *; }
-keep class androidx.room.** { *; }
