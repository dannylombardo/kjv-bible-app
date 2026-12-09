# LiteRT-LM's native code looks up Kotlin classes, fields and methods by name over JNI.
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**

# MapLibre native code does the same.
-keep class org.maplibre.** { *; }
-dontwarn org.maplibre.**
