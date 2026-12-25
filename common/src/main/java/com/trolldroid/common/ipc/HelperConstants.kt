package com.trolldroid.common.ipc

object HelperConstants {
    const val HELPER_PACKAGE = "com.trolldroid.helper"
    const val BINDER_AUTHORITY = "com.trolldroid.helper.binder"
    const val METHOD_SEND_BINDER = "sendBinder"
    const val METHOD_GET_BINDER = "getBinder"
    const val EXTRA_BINDER = "binder"
    /** Returned by sendBinder so the server can detect the helper app process dying. */
    const val EXTRA_APP_TOKEN = "appToken"
    const val HELPER_PROTOCOL_VERSION = 3
    const val PERMISSION_BIND_HELPER = "com.trolldroid.permission.BIND_HELPER"
}
