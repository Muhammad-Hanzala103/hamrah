# Release builds hide the names of classes and methods, to make reverse
# engineering harder. R8 still writes app/build/outputs/mapping/release/mapping.txt;
# that mapping is kept with the signing key, outside the repository, so a report
# of a crash can be turned back into names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# The JNI bridge: the Rust library (libhamrah_core) finds these by their exact
# names, so the class and its native methods must keep them.
-keep,includedescriptorclasses class app.hamrah.prayer.core.Native {
    native <methods>;
    *;
}

# Enums that are read back from a stored name, e.g. AzanVoice.valueOf(...).
-keepclassmembers enum app.hamrah.prayer.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# kotlinx.serialization: keep the generated serializers reachable.
-keepclassmembers class app.hamrah.prayer.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class app.hamrah.prayer.**
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
