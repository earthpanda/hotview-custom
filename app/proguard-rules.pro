# Serialization is reflection-free, but keep model names if minification is enabled later.
-keepclassmembers class com.earthpanda.hotview.model.** {
    *** Companion;
}
