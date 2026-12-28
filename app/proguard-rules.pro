# ONNX Runtime and CameraX use reflection/JNI; keep their public APIs.
-keep class ai.onnxruntime.** { *; }
-keep class androidx.camera.** { *; }
-dontwarn ai.onnxruntime.**
-dontwarn androidx.camera.**
