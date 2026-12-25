# Keep kotlinx.serialization runtime and generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.odriew3j.meetp.data.protocol.**$$serializer { *; }
-keepclassmembers class io.github.odriew3j.meetp.data.protocol.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.odriew3j.meetp.data.protocol.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp optional platform warnings
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
