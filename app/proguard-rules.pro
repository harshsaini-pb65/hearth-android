# Keep the JNI bridge — its method names are referenced from native code.
-keep class ai.hearth.app.LlamaBridge { *; }
-keep interface ai.hearth.app.TokenSink { *; }
