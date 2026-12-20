# Add project specific ProGuard rules here.
# Keep kotlinx-serialization classes.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.dworek.app.**$$serializer { *; }
-keepclassmembers class com.dworek.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.dworek.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
