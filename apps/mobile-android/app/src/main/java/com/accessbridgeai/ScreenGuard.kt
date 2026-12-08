package com.accessbridgeai

object ScreenGuard {
    fun permits(token: String, expectedToken: String, revision: Long, capturedRevision: Long,
                elapsed: Long, expectedPackage: String, actualPackage: String): Boolean =
        token.isNotBlank() && token == expectedToken && revision == capturedRevision &&
        elapsed in 0..30000 && expectedPackage.isNotBlank() && expectedPackage == actualPackage
}
