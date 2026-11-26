# Keep kotlinx.serialization runtime & metadata under R8
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Mozilla Rhino JavaScript engine and host bridge intact under R8
-keep class org.mozilla.javascript.** { *; }
-keep class com.appextender.app.runtime.** { *; }
-keep class com.appextender.app.model.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn java.lang.invoke.**
