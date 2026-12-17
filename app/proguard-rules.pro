# Add project specific ProGuard rules here.
-keepclassmembers class * {
    @androidx.room.* <methods>;
}

# Gson usa reflection sobre los modelos (backup de emisoras)
-keep class com.miradio.data.model.** { *; }

# Gson + Retrofit: StationResponse (respuesta JSON) y la interfaz de radio-browser
-keep class com.miradio.data.remote.** { *; }
# Gson + Retrofit: iTunes Search API y entidades de podcasts en backups JSON
-keep class com.miradio.podcast.data.remote.** { *; }
-keep class com.miradio.podcast.data.local.** { *; }
# Gson: modelos de actualización automática desde GitHub Releases
-keep class com.miradio.update.** { *; }
# Gson: modelos de sincronización en la nube (GitHub Gist)
-keep class com.miradio.sync.** { *; }
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod