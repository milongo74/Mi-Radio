# Add project specific ProGuard rules here.
-keepclassmembers class * {
    @androidx.room.* <methods>;
}

# Gson usa reflection sobre los modelos (backup de emisoras)
-keep class com.miradio.data.model.** { *; }

# Gson + Retrofit: StationResponse (respuesta JSON) y la interfaz de radio-browser
-keep class com.miradio.data.remote.** { *; }
# Gson: modelos de actualización automática desde GitHub Releases
-keep class com.miradio.update.** { *; }
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod