# Tinta R8 / ProGuard rules

# Preserve kotlinx.serialization generated serializers and DTOs
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.tinta.**$$serializer { *; }
-keepclassmembers class com.tinta.** {
    *** Companion;
}
-keepclasseswithmembers class com.tinta.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class tinta.jayrinaldi.me.**$$serializer { *; }
-keepclassmembers class tinta.jayrinaldi.me.** {
    *** Companion;
}
-keepclasseswithmembers class tinta.jayrinaldi.me.** {
    kotlinx.serialization.KSerializer serializer(...);
}
