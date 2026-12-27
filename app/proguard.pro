# The app's classes stay as they are, so the tests run on the released app and error reports are readable.
-dontobfuscate
-keep class app.treinos.** { *; }
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keepattributes SourceFile,LineNumberTable,*Annotation*
