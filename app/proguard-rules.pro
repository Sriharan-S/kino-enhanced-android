# Kino keeps its protocol types (kotlinx.serialization) and libmpv bindings.
-keepattributes *Annotation*, InnerClasses
-keep class me.sriharan.kino.core.protocol.** { *; }
-keep class dev.jdtech.mpv.** { *; }

# NewPipe Extractor (native YouTube): it reads YouTube's player JavaScript with Mozilla Rhino and parses its answers by
# reflection in places; keep it whole, as NewPipe's own app does.
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-keep class com.google.protobuf.** { *; }
-dontwarn org.mozilla.javascript.tools.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn jdk.dynalink.**
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**
-dontwarn javax.annotation.**
