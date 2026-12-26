# Keep rules for LBR M1 compact R8-shrunk builds
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Preserve enum values/valueOf for persisted domain enums (e.g. ProximityBand.valueOf in SharedPreferences)
-keepclassmembers enum com.lbr.app.domain.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep enum com.lbr.app.domain.model.** { *; }

# Preserve Room entities and generated database implementations
-keep class com.lbr.app.data.local.db.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Preserve kotlinx.serialization metadata
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.lbr.app.**$$serializer { *; }
-keepclassmembers class com.lbr.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.lbr.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Tink optional annotations
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# osmdroid
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**
-dontwarn org.slf4j.**

# WorkManager & Hilt Workers
-keep class androidx.work.** { *; }
-keep class androidx.hilt.work.** { *; }
-keep class * extends androidx.work.ListenableWorker { *; }
-keep class com.lbr.app.engine.tts.EscapePlanCacheWorker { *; }
