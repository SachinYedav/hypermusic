package com.hypermusic.core.extractor.network

import com.hypermusic.core.extractor.engine.StreamHttpHeaders
import okhttp3.Interceptor
import okhttp3.Response

/** Sets fixed web-client headers on requests made through NetworkClient. */
class HeadersInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()

        val requestBuilder = original.newBuilder()
            .header("User-Agent", StreamHttpHeaders.CHROME_USER_AGENT)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .header("Content-Type", "application/json")

        return chain.proceed(requestBuilder.build())
    }
}

