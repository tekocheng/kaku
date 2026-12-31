# Keep kotlinx.serialization serializers & data models intact under AGP 9 R8 Full Mode.
-keepattributes *Annotation*, Signature, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.dev.kaku.data.model.** { *; }
-keep,includedescriptorclasses class com.dev.kaku.data.model.**$$serializer { *; }
-keepclassmembers class com.dev.kaku.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.dev.kaku.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep ViewModel and WorkManager reflection constructors under R8 Full Mode.
-keep class com.dev.kaku.ui.KakuViewModel {
    public <init>(android.app.Application);
}
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * implements androidx.startup.Initializer {
    <init>();
}
-keep class * extends androidx.work.InputMerger {
    <init>();
}
