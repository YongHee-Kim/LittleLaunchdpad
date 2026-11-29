# LibVLC uses JNI callbacks into its Java API; keep it intact if minification is enabled.
-keep class org.videolan.libvlc.** { *; }
