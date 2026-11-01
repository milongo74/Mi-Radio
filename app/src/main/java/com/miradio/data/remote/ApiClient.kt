package com.miradio.data.remote

import android.util.Log
import com.miradio.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object ApiClient {

    private const val BASE_URL = "https://all.api.radio-browser.info/"
    private const val TAG = "ApiClient"

    /**
     * Cliente HTTP único compartido por toda la aplicación (Radio Browser, StreamResolver,
     * iTunes Search API, RSS y descargas de podcasts). El logging de red solo se activa en DEBUG.
     */
    val sharedHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .apply {
            if (BuildConfig.DEBUG) {
                addInterceptor(
                    HttpLoggingInterceptor { message -> Log.d(TAG, message) }
                        .apply { level = HttpLoggingInterceptor.Level.BASIC }
                )
            }
        }
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(sharedHttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val radioBrowserApi: RadioBrowserApi = retrofit.create(RadioBrowserApi::class.java)
}
