# Keep kotlinx.serialization serializers and metadata
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.cherry.app.**$$serializer { *; }
-keepclassmembers class com.cherry.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.cherry.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room entities and DAOs
-keep class com.cherry.app.data.local.** { *; }

# Keep Glance widget receivers & WorkManager workers
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }
-keep class com.cherry.app.reminders.** { *; }
-keep class com.cherry.app.tiles.** { *; }

# OkHttp / Coil safe warnings suppression
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
