package chat.simplex.common.platform

actual object XipWallet {
  actual val available: Boolean = false
  actual suspend fun exists(): Boolean = false
  actual suspend fun create(): String = throw UnsupportedOperationException("Wallet is Android-only for now")
  actual suspend fun restore(words: String, restoreHeight: Long) = throw UnsupportedOperationException("Wallet is Android-only for now")
  actual suspend fun open() = throw UnsupportedOperationException("Wallet is Android-only for now")
  actual suspend fun info(): XipWalletInfo? = null
  actual suspend fun receiveAddress(): String = throw UnsupportedOperationException("Wallet is Android-only for now")
  actual suspend fun send(address: String, pico: Long): Long = throw UnsupportedOperationException("Wallet is Android-only for now")
  actual fun node(): String = ""
  actual fun setNode(url: String) {}
}
