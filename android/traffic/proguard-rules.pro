-keep public class com.geoiphub.traffic.* { public protected *; }
-keep public interface com.geoiphub.traffic.* { *; }
-keep public enum com.geoiphub.traffic.* { *; }
-keep class com.geoiphub.traffic.internal.block.BlockActivity
-keep class kotlin.Metadata { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions,RuntimeVisibleAnnotations,KotlinMetadata
-repackageclasses com.geoiphub.traffic.internal
-dontwarn com.google.android.play.core.integrity.**
-dontwarn com.google.android.gms.tasks.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNull(...);
    public static void checkNotNullParameter(...);
    public static void checkNotNullExpressionValue(...);
    public static void checkExpressionValueIsNotNull(...);
    public static void checkParameterIsNotNull(...);
    public static void checkReturnedValueIsNotNull(...);
    public static void checkFieldIsNotNull(...);
    public static void throwUninitializedPropertyAccessException(...);
}
-allowaccessmodification
-optimizationpasses 5
