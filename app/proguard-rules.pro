# Filament / SceneView use reflection-heavy JNI bindings; keep their classes intact.
-keep class com.google.android.filament.** { *; }
-keep class io.github.sceneview.** { *; }
-dontwarn com.google.android.filament.**
