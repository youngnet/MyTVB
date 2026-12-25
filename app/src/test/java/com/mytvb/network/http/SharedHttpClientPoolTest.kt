package com.mytvb.network.http

import okhttp3.Dns
import org.junit.Assert.*
import org.junit.Test
import java.net.Inet4Address
import java.util.concurrent.TimeUnit

class SharedHttpClientPoolTest {
    @Test fun sharesResourcesWithoutSharingBusinessSettings() {
        val client = SharedHttpClientPool.newBuilder().readTimeout(1, TimeUnit.SECONDS)
            .addInterceptor { it.proceed(it.request()) }.dns(SharedHttpClientPool.ipv4Only).build()
        val other = SharedHttpClientPool.newBuilder().build()
        assertSame(client.connectionPool, other.connectionPool)
        assertSame(client.dispatcher, other.dispatcher)
        assertTrue(other.interceptors.isEmpty())
        assertSame(Dns.SYSTEM, other.dns)
        assertNotEquals(client.readTimeoutMillis, other.readTimeoutMillis)
        assertTrue(client.dns.lookup("127.0.0.1").single() is Inet4Address)
    }
}
