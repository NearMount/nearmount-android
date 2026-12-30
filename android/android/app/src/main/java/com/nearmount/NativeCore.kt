package com.nearmount

class NativeCore {
    companion object {
        init {
            System.loadLibrary("dc_android_ffi")
        }
    }

    external fun startServer(storagePath: String, deviceName: String, port: Int)
    external fun stopServer()
    external fun clientCount(): Int
    external fun decideAccess(granted: Boolean, code: String?, trust: Boolean)
    external fun forgetTrustedClient(storagePath: String, clientId: String)
}

/** Process-wide server state, so activity recreation does not start it twice. */
object ServerState {
    @Volatile
    var running: Boolean = false
}
