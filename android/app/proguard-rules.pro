# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class site.learnfastacademy.app.**$$serializer { *; }
-keepclassmembers class site.learnfastacademy.app.** { *** Companion; }
-keepclasseswithmembers class site.learnfastacademy.app.** { kotlinx.serialization.KSerializer serializer(...); }
# Retrofit
-keepattributes Signature, Exceptions
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
# PdfBox-Android optional deps
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
