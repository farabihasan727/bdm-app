# Rules for the release build. R8 removes everything that is not used, which makes the APK smaller and the app faster.
# Names stay as they are: the source code is public, and an error report can be read as it is.
# Room, DataStore, OkHttp, Coil, Media3, coroutines, serialization and Compose bring their own rules inside the library.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

# ---- Needed by libraries that look at types and annotations while the app runs
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions
-keepattributes *Annotation*

# ---- yt-dlp, FFmpeg and aria2c. The library has no rules of its own.
-keep class com.yausername.** { *; }
# It reads JSON into classes by their names.
-keep class com.fasterxml.jackson.** { *; }
-keepnames class * implements com.fasterxml.jackson.databind.Module
# It unpacks Python with this. The zip classes are created by name, and without them no download can start.
-keep class org.apache.commons.compress.archivers.zip.** { *; }
# Optional parts that these libraries mention but Android does not have.
-dontwarn java.beans.**
-dontwarn org.w3c.dom.bootstrap.**
-dontwarn org.tukaani.xz.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**

# ---- Subtitle maker. The speech library reads the settings objects from C++ by the names of their fields.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# ---- Web pages: the bridge for video detection, ad blocking and the incognito profile.
# The bridge is WebViewCompat.addWebMessageListener, which calls normal code. The first rule covers the older kind of
# bridge as well, in case a library uses it.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class org.chromium.support_lib_boundary.** { *; }
-keep class androidx.webkit.WebViewCompat$* { *; }

# ---- Player. The layout file res/layout/video_view.xml names this class, and Android creates it by that name.
-keep class app.bulls.downloadmanager.player.VideoView { <init>(android.content.Context, android.util.AttributeSet); }
# Media3 finds its stream types by class name.
-keep class androidx.media3.exoplayer.hls.HlsMediaSource$Factory { *; }

# ---- Pictures. Coil finds its network part through a service file.
-keep class * implements coil3.util.FetcherServiceLoaderTarget { *; }
-keep class * implements coil3.util.DecoderServiceLoaderTarget { *; }

# ---- Database: Room looks for the class "<name>_Impl". Tables and queries are real code in there.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { <fields>; <init>(...); }
-keep @androidx.room.Dao interface * { *; }

# ---- Private Vault: Android's own fingerprint dialog calls back into these.
-keep class * extends android.hardware.biometrics.BiometricPrompt$AuthenticationCallback { *; }

# ---- Android itself
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclasseswithmembernames class * {
    native <methods>;
}

# ---- Optional security providers that OkHttp can use when they are there
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.graalvm.nativeimage.**
-dontwarn com.oracle.svm.core.annotate.**
-dontwarn org.slf4j.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# ---- Remove debug messages. Warnings and errors stay. The app's own error report does not use Log at all.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

-allowaccessmodification

# ---- Password manager. Its bridge to web pages is a WebMessageListener as well, not a @JavascriptInterface, its messages
# are read field by field, and its tables fall under the Room rules above. So it needs no rule of its own.
