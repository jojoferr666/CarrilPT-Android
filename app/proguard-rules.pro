# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class pt.carril.app.**$$serializer { *; }
-keepclassmembers class pt.carril.app.** { *** Companion; }
-keepclasseswithmembers class pt.carril.app.** { kotlinx.serialization.KSerializer serializer(...); }

# MapLibre
-keep class org.maplibre.** { *; }
-dontwarn org.maplibre.**

# OkHttp / Jsoup
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jspecify.annotations.**
-keeppackagenames org.jsoup.nodes
