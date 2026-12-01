# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class ch.rolfwalker.wetter.** { *** Companion; }
-keepclasseswithmembers class ch.rolfwalker.wetter.** { kotlinx.serialization.KSerializer serializer(...); }
-dontwarn org.slf4j.**
