# App rules. :ocr and :tesseract4android ship their own consumer rules (JNI keep rules).
-keepattributes SourceFile,LineNumberTable
-keep class app.ebook.codecs.** { *; }
-keep class com.github.junrar.** { *; }
# Readium's tap listener list is private. Release builds must keep the names
# so the word-tap listener can be moved to the front of the list.
-keepclassmembers class org.readium.r2.navigator.epub.EpubNavigatorFragment {
    private org.readium.r2.navigator.input.CompositeInputListener inputListener;
}
-keepclassmembers class org.readium.r2.navigator.input.CompositeInputListener {
    private java.util.List listeners;
}
# The navigator fragment has no zero-arg constructor. R8 must not rename it,
# or a rotation restore looks up the obfuscated name and crash-loops.
-keep class org.readium.r2.navigator.** extends androidx.fragment.app.Fragment { *; }
-keep class org.readium.r2.navigator.epub.EpubNavigatorFragment { *; }
