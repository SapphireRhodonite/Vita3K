# this is necessary so that native functions can call Java ones using JNI
-keep class org.libsdl.app** { *; }
-keep class org.vita3k.emulator.Emulator { *; }
-keep class org.vita3k.emulator.overlay.InputOverlay { *; }
