package com.trolldroid.helper.adb

open class AdbException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)

class AdbInvalidPairingCodeException : AdbException("Invalid Wireless Debugging pairing code")
