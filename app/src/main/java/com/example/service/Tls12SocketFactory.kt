package com.example.service

import java.net.InetAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Custom SSLSocketFactory to enable TLSv1.2 on Android 5.1.1 devices.
 */
class Tls12SocketFactory(private val delegate: SSLSocketFactory) : SSLSocketFactory() {

    override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites

    override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

    override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
        return patch(delegate.createSocket(s, host, port, autoClose))
    }

    override fun createSocket(host: String, port: Int): Socket {
        return patch(delegate.createSocket(host, port))
    }

    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket {
        return patch(delegate.createSocket(host, port, localHost, localPort))
    }

    override fun createSocket(host: InetAddress, port: Int): Socket {
        return patch(delegate.createSocket(host, port))
    }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket {
        return patch(delegate.createSocket(address, port, localAddress, localPort))
    }

    private fun patch(socket: Socket): Socket {
        if (socket is SSLSocket) {
            val supportedProtocols = socket.supportedProtocols
            val enabledProtocols = socket.enabledProtocols.toMutableSet()
            
            if (supportedProtocols.contains("TLSv1.3")) {
                enabledProtocols.add("TLSv1.3")
            }
            if (supportedProtocols.contains("TLSv1.2")) {
                enabledProtocols.add("TLSv1.2")
            }
            if (supportedProtocols.contains("TLSv1.1")) {
                enabledProtocols.add("TLSv1.1")
            }
            if (supportedProtocols.contains("TLSv1.0")) {
                enabledProtocols.add("TLSv1.0")
            }
            
            socket.enabledProtocols = enabledProtocols.toTypedArray()
        }
        return socket
    }
}
