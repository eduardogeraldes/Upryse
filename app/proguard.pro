# As classes da app ficam como estão: assim os testes correm sobre a app entregue e os relatórios de erro são legíveis.
-dontobfuscate
-keep class app.treinos.** { *; }
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keepattributes SourceFile,LineNumberTable,*Annotation*
