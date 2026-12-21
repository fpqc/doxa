# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
-renamesourcefileattribute SourceFile

# Fix for Firestore crash in release builds.
# This prevents ProGuard from removing the default constructor and fields
# that Firestore needs for data serialization and deserialization.
-keepattributes Signature
-keep class com.google.firebase.firestore.** { *; }
-keepnames class com.google.protobuf.** { *; }

# IMPORTANT: Keep all your data model classes that you use with Firestore.
# The following rule covers all classes in your 'data' package.
-keep class io.github.fpqc.doxa.data.** {
    <init>();
    *;
}

# Keep MobiParser inner classes that are accessed from JNI.
# ProGuard/R8 can't detect this usage, so we must keep them explicitly
# to prevent renaming/removal in release builds.
-keep class io.github.fpqc.doxa.epub.MobiParser$* {
    <init>(...);
    *;
}

# Keep classes for Google Sign In and Credential Manager
-keep class com.google.android.libraries.identity.googleid.** { *; }
-keep class com.google.android.gms.auth.api.identity.** { *; }
-keep class androidx.credentials.** { *; }

# Keep classes for Firebase Auth
-keep class com.google.firebase.auth.** { *; }

# These rules can help prevent gRPC-related issues in release builds.
-keep class io.grpc.** { *; }
-dontwarn com.squareup.okhttp.**

#noinspection ShrinkerUnresolvedReference
-dontwarn com.google.protobuf.GeneratedMessageV3
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageV3 {
    <fields>;
}

# Keep GSON TypeToken for proper JSON serialization/deserialization in release builds.
# This prevents R8 from stripping generic type information needed by Gson.
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

-keep class io.github.fpqc.doxa.paginatedreader.Woff2Converter { *; }

# Keep the large EPUB Compose host out of optimizer folding to avoid oversized ART methods.
-keep class io.github.fpqc.doxa.epubreader.EpubReaderScreenKt { *; }
-keep class io.github.fpqc.doxa.epubreader.EpubReaderScreenKt$* { *; }

# The PDF reader is another very large Compose surface. Keeping its file facade
# out of release optimizer folding avoids ART's compiler instruction-limit path
# and preserves the private pdfium wrapper fields read for native pointer access.
-keep class io.github.fpqc.doxa.pdf.PdfViewerScreenKt { *; }
-keep class io.github.fpqc.doxa.pdf.PdfViewerScreenKt$* { *; }
-keep class io.github.fpqc.doxa.pdf.PdfPageComposableKt { *; }
-keep class io.github.fpqc.doxa.pdf.PdfPageComposableKt$* { *; }
-keep class io.legere.pdfiumandroid.** { *; }

-dontwarn com.gemalto.jp2.**

# Apache HttpClient's optional Kerberos implementation references JGSS APIs that
# are not available on Android. The app does not use Kerberos authentication.
-dontwarn org.ietf.jgss.**

-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn javax.imageio.**

-keepattributes Signature, EnclosingMethod, InnerClasses, *Annotation*

-keep class io.github.fpqc.doxa.pdf.NativePdfiumBridge {
    *;
}

# Preserve ONNX Runtime Java classes
-keep class ai.onnxruntime.** { *; }
-keepnames class ai.onnxruntime.** { *; }
-keepclassmembers class ai.onnxruntime.** { *; }

# md4c JNI bridge: native method names must match the JNI symbols in native-lib.
-keepclasseswithmembers class io.github.fpqc.doxa.shared.docparse.Md4cJni {
    native <methods>;
}

# office_oxide_bridge JNI bridge: same constraint, symbols live in
# app/src/main/cpp/office_oxide_bridge_jni.cpp.
-keepclasseswithmembers class io.github.fpqc.doxa.shared.office.SharedOfficeOxideJni {
    native <methods>;
}

# JSch looks up SSH algorithms and authentication handlers by class name.
-keep,allowoptimization class com.jcraft.jsch.** { public <init>(); }
# Optional desktop agent sockets, external logging backends and crypto providers.
-dontwarn com.sun.jna.**
-dontwarn org.newsclub.net.unix.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**

# Native Zstandard entry points are resolved by their JVM names.
-keep class com.github.luben.zstd.** { *; }
