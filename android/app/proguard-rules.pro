# Museio release rules (R8)

# Cast reads this class by name from the manifest meta-data
-keep class app.aiomusic.CastOptionsProvider { *; }

# Content provider and services are declared in the manifest
-keep class app.aiomusic.ArtProvider { *; }
-keep class app.aiomusic.PlaybackService { *; }

# Encrypted storage (Tink) uses reflection and protobuf
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# Keep useful stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Optional dependencies referenced by libraries
-dontwarn javax.annotation.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
