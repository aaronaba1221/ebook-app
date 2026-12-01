# App rules. :ocr and :tesseract4android ship their own consumer rules (JNI keep rules).
-keepattributes SourceFile,LineNumberTable
-keep class app.ebook.codecs.** { *; }
-keep class com.github.junrar.** { *; }
