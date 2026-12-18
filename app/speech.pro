-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
# ML Kit loads these registrars by manifest string and reflectively invokes no-arg constructors.
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_translate.** { *; }
-dontwarn java.awt.**
-dontwarn javax.swing.**
