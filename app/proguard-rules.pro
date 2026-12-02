# ---- Dinduy Frame release rules ----
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**

# kotlinx.serialization: keep generated serializers of the project model (project files must keep decoding after R8).
-keep,includedescriptorclasses class app.dinduy.frame.**$$serializer { *; }
-keepclassmembers class app.dinduy.frame.** { *** Companion; }
-keepclasseswithmembers class app.dinduy.frame.** { kotlinx.serialization.KSerializer serializer(...); }
-keep class app.dinduy.frame.model.** { *; }

# Media3 membawa consumer-rules sendiri; tidak perlu keep seluruh paket (itu bikin R8 tidak bisa mengecilkan APK).
-dontwarn androidx.media3.**
-keep class androidx.graphics.shapes.** { *; }

# ONNX Runtime dipanggil dari JNI lewat nama kelas/metode.
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Lottie membaca JSON lewat refleksi ringan; consumer rules bawaan sudah cukup, ini hanya jaring pengaman.
-dontwarn com.airbnb.lottie.**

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
