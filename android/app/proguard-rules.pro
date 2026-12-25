# Keep PDFBox, Apache POI, and ML Kit classes intact
-keep class com.tom_roush.pdfbox.** { *; }
-keep class org.apache.poi.** { *; }
-keep class com.google.mlkit.** { *; }
-dontwarn org.apache.poi.**
-dontwarn com.tom_roush.pdfbox.**
