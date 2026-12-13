# Keep UZ Antiradar and MapLibre/GMS classes safely during R8 shrinking
-keep class uz.nukus.antiradar.** { *; }
-keepattributes SourceFile,LineNumberTable
-dontwarn org.maplibre.**
-dontwarn com.google.android.gms.**
-keep class org.maplibre.** { *; }
-keep class com.google.android.gms.** { *; }
