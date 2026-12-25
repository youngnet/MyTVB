package com.mytvb.network.http

import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** 共享底层资源，不把主站登录态、缓存、拦截器或 DNS 策略带给第三方站点。 */
internal object SharedHttpClientPool {
    private val base = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .build()

    fun newBuilder() = base.newBuilder()

    val ipv4Only = ipv4OnlyDns { true }

    fun ipv4OnlyDns(ipv4OnlyEnabled: () -> Boolean): Dns =
        object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                val host = hostname.trim()
                if (host.isBlank()) throw UnknownHostException("hostname is blank")
                val addresses = Dns.SYSTEM.lookup(host)
                if (!ipv4OnlyEnabled()) return addresses
                val ipv4 = addresses.filterIsInstance<Inet4Address>()
                if (ipv4.isNotEmpty()) return ipv4
                throw UnknownHostException("No IPv4 address for $host")
            }
        }
}
