package com.orbytedev.tvtimer.app

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.InetAddress

/** Địa chỉ trang điện thoại theo IPv4 đầu tiên dùng được, hoặc null. */
internal fun phoneUrl(addresses: List<InetAddress>, port: Int = 8080): String? =
    addresses
        .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isAnyLocalAddress }
        ?.let { "http://${it.hostAddress}:$port" }

/** Theo dõi mạng của TV, để mã QR đổi theo khi TV đổi IP hoặc mất Wi-Fi. [start] và [stop] gọi lại được. */
class LanAddress(private val connectivity: ConnectivityManager) {
    private val mutableUrl = MutableStateFlow<String?>(null)
    val url = mutableUrl.asStateFlow()

    private val networks = LinkedHashMap<Network, String>()
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Synchronized
    fun start() {
        if (callback != null) return
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                update(this, network, phoneUrl(linkProperties.linkAddresses.map { it.address }))

            override fun onLost(network: Network) = update(this, network, null)
        }
        callback = listener
        // Yêu cầu trống bắt cả Wi-Fi lẫn dây mạng, kể cả mạng trong nhà không ra được Internet.
        connectivity.registerNetworkCallback(NetworkRequest.Builder().build(), listener)
    }

    @Synchronized
    fun stop() {
        callback?.let(connectivity::unregisterNetworkCallback)
        callback = null
        networks.clear()
        mutableUrl.value = null
    }

    /** [from] đã bị [stop] thì bỏ qua: lời gọi về có thể tới muộn. */
    @Synchronized
    private fun update(from: ConnectivityManager.NetworkCallback, network: Network, url: String?) {
        if (from !== callback) return
        if (url == null) networks.remove(network) else networks[network] = url
        mutableUrl.value = networks.values.firstOrNull()
    }
}
