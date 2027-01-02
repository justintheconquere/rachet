package chat.simplex.common.platform

// Xipchat Monero wallet bridge. Android actual uses Molly's
// monero-wallet-sdk (sandboxed wallet2); desktop is a stub for now.
// Amounts are piconero (1 XMR = 1_000_000_000_000).
data class XipWalletInfo(
  val address: String,
  val totalPico: Long,
  val unlockedPico: Long,
  val syncedHeight: Long
)

expect object XipWallet {
  val available: Boolean
  suspend fun exists(): Boolean
  // Creates a new wallet, returns the 25-word seed for backup display.
  // The seed is generated on-device and never leaves it.
  suspend fun create(): String
  suspend fun restore(words: String, restoreHeight: Long)
  suspend fun open()
  suspend fun info(): XipWalletInfo?
  // Fresh subaddress for receiving (per-contact zap addresses).
  suspend fun receiveAddress(): String
  // Sends amount; returns fee in piconero. No txid is returned to the
  // chat layer by design (no-txid zap design).
  suspend fun send(address: String, pico: Long): Long
  fun node(): String
  fun setNode(url: String)
}

fun picoToXmr(pico: Long): String {
  val whole = pico / 1_000_000_000_000L
  val frac = (pico % 1_000_000_000_000L).toString().padStart(12, '0').trimEnd('0')
  return if (frac.isEmpty()) "$whole" else "$whole.$frac"
}

fun xmrToPico(xmr: String): Long? {
  val parts = xmr.trim().split(".")
  if (parts.size > 2) return null
  val whole = parts[0].toLongOrNull() ?: return null
  val frac = if (parts.size == 2) parts[1].padEnd(12, '0').take(12).toLongOrNull() ?: return null else 0L
  return whole * 1_000_000_000_000L + frac
}
