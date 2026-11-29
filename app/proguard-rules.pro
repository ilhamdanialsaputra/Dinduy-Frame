# ---- Dinduy Frame release rules ----
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**

# kotlinx.serialization: keep generated serializers of the project model (project files must keep decoding after R8).
-keep,includedescriptorclasses class app.dinduy.frame.**$$serializer { *; }
-keepclassmembers class app.dinduy.frame.** { *** Companion; }
-keepclasseswithmembers class app.dinduy.frame.** { kotlinx.serialization.KSerializer serializer(...); }
-keep class app.dinduy.frame.model.** { *; }

# Media3 (Transformer + Effects use reflection for codecs/effects factories) and graphics-shapes.
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep class androidx.graphics.shapes.** { *; }

# Guava and annotation processors referenced by Media3.
-dontwarn com.google.common.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**
-dontwarn com.google.j2objc.annotations.**

# Android components created by the system.
-keep class app.dinduy.frame.ExportService { *; }
-keep class app.dinduy.frame.FrameApp { *; }

# Project storage uses plain JSON files (no Room, no reflection beyond serialization above).
