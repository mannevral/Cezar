# kotlinx.serialization и модели каталога
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations, EnclosingMethod
-keep class com.devicebase.domain.model.** { *; }
-keep class com.devicebase.data.source.** { *; }
-keep class com.devicebase.data.local.** { *; }
-keepclassmembers class com.devicebase.** {
    *** Companion;
}
-keepclasseswithmembers class com.devicebase.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.devicebase.data.sync.SyncWorker { *; }
-dontwarn kotlinx.serialization.**
