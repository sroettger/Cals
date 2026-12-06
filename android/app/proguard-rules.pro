-keepattributes *Annotation*,InnerClasses,Signature,RuntimeVisibleAnnotations
-dontnote kotlinx.serialization.AnnotationsKt

# Keep kotlinx.serialization generated serializers
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.tsuro.cals.**$$serializer { *; }
-keepclassmembers class com.tsuro.cals.** {
    *** Companion;
}
-keepclasseswithmembers class com.tsuro.cals.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Room entities & database implementation
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }

# Keep WorkManager CoroutineWorker & BroadcastReceiver entry points
-keep class com.tsuro.cals.sync.OutboxSyncWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.tsuro.cals.notifications.HydrationReminderReceiver { *; }
-keep class com.tsuro.cals.health.PermissionsRationaleActivity { *; }

# OkHttp / Okio platform warnings
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
