# Add project specific ProGuard rules here.
# Room / ML Kit / Media3 ship their own consumer rules.

# Keep Kotlin serialization generated serializers for the backup manifest.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

-keepclassmembers class com.syntaxerror.readingstamp.data.backup.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.syntaxerror.readingstamp.data.backup.**$$serializer { *; }
