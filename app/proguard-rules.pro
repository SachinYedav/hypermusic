# ProGuard / R8 configuration for HyperMusic

# Compose, Kotlin & Stack Trace Mapping
-keepattributes *Annotation*,InnerClasses,EnclosingMethod,Signature,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-dontwarn androidx.compose.**
-dontwarn androidx.lifecycle.**

# Kotlin Coroutines (consumer rules bundled; preserve ServiceLoader interface names)
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**

# Room Database (KSP generates *_Impl looked up via Class.forName in Room.getGeneratedImplementation)
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-dontwarn androidx.room.paging.**

# Media3 (module AAR consumer rules bundled; HyperMediaService preserved via aapt_rules.txt)
-dontwarn androidx.media3.**

# YouTube Extractor, Protobuf JavaLite, Mozilla Rhino & Jsoup
# Protobuf JavaLite MessageSchema looks up generated proto fields via Class.getDeclaredField
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
-dontwarn org.schabi.newpipe.extractor.**
-dontwarn sun.misc.Unsafe
-dontwarn libcore.io.**

# Keep Mozilla Rhino JavaScript engine intact for YouTube sig cipher & n-param decryption
-keep class org.mozilla.javascript.** { *; }
-keep interface org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn java.beans.**
-dontwarn javax.script.**

-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**

# OkHttp & Okio (PublicSuffixDatabase loads a relative classpath resource)
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase
-dontwarn okhttp3.**
-dontwarn okio.**

# WorkManager (DownloadWorker instantiated reflectively via WorkerFactory)
-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Koin, Coil & AboutLibraries warning configuration
-dontwarn org.koin.**
-dontwarn coil.**
-dontwarn com.mikepenz.aboutlibraries.**

# Release Performance Optimizations (Strip verbose/debug/info logs; keep Log.w/Log.e for Logger.fatal)
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
