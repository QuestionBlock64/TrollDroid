package com.trolldroid.helper.adb

import android.util.Log
import com.trolldroid.helper.adb.AdbProtocol.ADB_AUTH_RSAPUBLICKEY
import com.trolldroid.helper.adb.AdbProtocol.ADB_AUTH_SIGNATURE
import com.trolldroid.helper.adb.AdbProtocol.ADB_AUTH_TOKEN
import com.trolldroid.helper.adb.AdbProtocol.A_AUTH
import com.trolldroid.helper.adb.AdbProtocol.A_CLSE
import com.trolldroid.helper.adb.AdbProtocol.A_CNXN
import com.trolldroid.helper.adb.AdbProtocol.A_MAXDATA
import com.trolldroid.helper.adb.AdbProtocol.A_OKAY
import com.trolldroid.helper.adb.AdbProtocol.A_OPEN
import com.trolldroid.helper.adb.AdbProtocol.A_STLS
import com.trolldroid.helper.adb.AdbProtocol.A_STLS_VERSION
import com.trolldroid.helper.adb.AdbProtocol.A_VERSION
import com.trolldroid.helper.adb.AdbProtocol.A_WRTE
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket

private const val TAG = "AdbClient"

class AdbClient(private val host: String, private val port: Int, private val key: AdbKey) : Closeable {

    init {
        require(port in 1..65535) { "Invalid Wireless Debugging connect port: $port" }
    }

    private lateinit var socket: Socket
    private lateinit var plainInputStream: DataInputStream
    private lateinit var plainOutputStream: DataOutputStream

    private var useTls = false

    private lateinit var tlsSocket: SSLSocket
    private lateinit var tlsInputStream: DataInputStream
    private lateinit var tlsOutputStream: DataOutputStream

    private val inputStream get() = if (useTls) tlsInputStream else plainInputStream
    private val outputStream get() = if (useTls) tlsOutputStream else plainOutputStream
    private var nextLocalId = 1

    fun connect() {
        Log.i(TAG, "Connecting to Wireless Debugging at $host:$port")
        socket = Socket(host, port)
        socket.soTimeout = 8_000
        Log.i(TAG, "ADB TCP connected local=${socket.localSocketAddress} remote=${socket.remoteSocketAddress}")
        socket.tcpNoDelay = true
        plainInputStream = DataInputStream(socket.getInputStream())
        plainOutputStream = DataOutputStream(socket.getOutputStream())

        write(A_CNXN, A_VERSION, A_MAXDATA, "host::")

        var message = read()
        if (message.command == A_STLS) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                error("Connect to adb with TLS is not supported before Android 9")
            }
            write(A_STLS, A_STLS_VERSION, 0)

            val sslContext = key.adbSslContext
            Log.i(TAG, "Using platform ADB TLS provider ${sslContext.provider.name}")
            tlsSocket = sslContext.socketFactory.createSocket(socket, host, port, true) as SSLSocket
            Log.i(TAG, "ADB TLS socket remote=${tlsSocket.remoteSocketAddress}")
            tlsSocket.soTimeout = 8_000
            tlsSocket.startHandshake()
            Log.d(TAG, "Handshake succeeded.")

            tlsInputStream = DataInputStream(tlsSocket.inputStream)
            tlsOutputStream = DataOutputStream(tlsSocket.outputStream)
            useTls = true

            message = read()
        } else if (message.command == A_AUTH) {
            if (message.arg0 != ADB_AUTH_TOKEN) error("not A_AUTH ADB_AUTH_TOKEN")
            write(A_AUTH, ADB_AUTH_SIGNATURE, 0, key.sign(message.data))

            message = read()
            if (message.command == A_AUTH && message.arg0 == ADB_AUTH_TOKEN) {
                write(A_AUTH, ADB_AUTH_RSAPUBLICKEY, 0, key.adbPublicKey)
                message = read()
            }
        }

        if (message.command != A_CNXN) error("not A_CNXN")
    }

    fun shellCommand(command: String, listener: ((ByteArray) -> Unit)?) {
        // Keep stream IDs distinct for the lifetime of this transport.
        val localId = nextLocalId
        nextLocalId = if (nextLocalId == Int.MAX_VALUE) 1 else nextLocalId + 1
        write(A_OPEN, localId, 0, "shell:$command")

        var message = read()
        when (message.command) {
            A_OKAY -> {
                while (true) {
                    message = read()
                    val remoteId = message.arg0
                    if (message.command == A_WRTE) {
                        if (message.data_length > 0) {
                            listener?.invoke(message.data!!)
                        }
                        write(A_OKAY, localId, remoteId)
                    } else if (message.command == A_CLSE) {
                        write(A_CLSE, localId, remoteId)
                        break
                    } else {
                        error("not A_WRTE or A_CLSE")
                    }
                }
            }
            A_CLSE -> {
                val remoteId = message.arg0
                write(A_CLSE, localId, remoteId)
            }
            else -> {
                error("not A_OKAY or A_CLSE")
            }
        }
    }

    private fun write(command: Int, arg0: Int, arg1: Int, data: ByteArray? = null) = write(AdbMessage(command, arg0, arg1, data))

    private fun write(command: Int, arg0: Int, arg1: Int, data: String) = write(AdbMessage(command, arg0, arg1, data))

    private fun write(message: AdbMessage) {
        outputStream.write(message.toByteArray())
        outputStream.flush()
        Log.d(TAG, "write ${message.toStringShort()}")
    }

    private fun read(): AdbMessage {
        val buffer = ByteBuffer.allocate(AdbMessage.HEADER_LENGTH).order(ByteOrder.LITTLE_ENDIAN)

        inputStream.readFully(buffer.array(), 0, 24)

        val command = buffer.int
        val arg0 = buffer.int
        val arg1 = buffer.int
        val dataLength = buffer.int
        if (dataLength < 0 || dataLength > A_MAXDATA) {
            error("Invalid ADB packet payload length $dataLength (maximum $A_MAXDATA)")
        }
        val checksum = buffer.int
        val magic = buffer.int
        val data = ByteArray(dataLength).also { inputStream.readFully(it) }
        val message = AdbMessage(command, arg0, arg1, dataLength, checksum, magic, data)
        message.validateOrThrow()
        Log.d(TAG, "read ${message.toStringShort()}")
        return message
    }

    override fun close() {
        try {
            plainInputStream.close()
        } catch (e: Throwable) {
        }
        try {
            plainOutputStream.close()
        } catch (e: Throwable) {
        }
        try {
            socket.close()
        } catch (e: Exception) {
        }

        if (useTls) {
            try {
                tlsInputStream.close()
            } catch (e: Throwable) {
            }
            try {
                tlsOutputStream.close()
            } catch (e: Throwable) {
            }
            try {
                tlsSocket.close()
            } catch (e: Exception) {
            }
        }
    }
}
