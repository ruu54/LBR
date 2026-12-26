# Keep rules for LBR M0 compact R8-shrunk builds
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Preserve enum values/valueOf for persisted domain enums (e.g. ProximityBand.valueOf in SharedPreferences)
-keepclassmembers enum com.lbr.app.domain.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keep enum com.lbr.app.domain.model.** { *; }
