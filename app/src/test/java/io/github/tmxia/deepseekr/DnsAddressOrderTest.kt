package io.github.tmxia.deepseekr

import io.github.tmxia.deepseekr.api.orderAddressFamilies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

class DnsAddressOrderTest {

    private fun v4(a: String): InetAddress = InetAddress.getByName(a)
    private fun v6(a: String): InetAddress = InetAddress.getByName(a)

    @Test
    fun `v4 排在 v6 前面且各自保持相对顺序`() {
        val a = v6("::1")
        val b = v4("127.0.0.1")
        val c = v6("::2")
        val d = v4("127.0.0.2")
        val result = orderAddressFamilies(listOf(a, b, c, d))

        assertEquals(listOf(b, d, a, c), result)
        assertTrue(result.take(2).all { it is Inet4Address })
        assertTrue(result.drop(2).all { it is Inet6Address })
    }

    @Test
    fun `纯 v6 网络地址全部保留兜底`() {
        val a = v6("::1")
        val b = v6("::2")
        val result = orderAddressFamilies(listOf(a, b))
        assertEquals(listOf(a, b), result)
        assertTrue(result.all { it is Inet6Address })
    }

    @Test
    fun `纯 v4 顺序不变`() {
        val a = v4("127.0.0.2")
        val b = v4("127.0.0.1")
        assertEquals(listOf(a, b), orderAddressFamilies(listOf(a, b)))
    }

    @Test
    fun `空列表返回空`() {
        assertTrue(orderAddressFamilies(emptyList()).isEmpty())
    }
}
