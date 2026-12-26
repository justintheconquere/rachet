package chat.simplex.common.platform

import android.util.AtomicFile
import im.molly.monero.sdk.*
import im.molly.monero.sdk.loadbalancer.FirstRule
import im.molly.monero.sdk.mnemonics.MoneroMnemonic
import im.molly.monero.sdk.service.SandboxedWalletService
import java.time.Instant
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Proxy
import okhttp3.OkHttpClient

private class FileWalletDataStore(private val file: File) : WalletDataStore {
  override suspend fun load(): InputStream = file.inputStream()
  override suspend fun save(writer: (OutputStream) -> Unit, overwrite: Boolean) {
    file.parentFile?.mkdirs()
    val atomic = AtomicFile(file)
    val out = atomic.startWrite()
    try {
      writer(out)
      atomic.finishWrite(out)
    } catch (e: Exception) {
      atomic.failWrite(out)
      throw e
    }
  }
}

actual object XipWallet {
  actual val available: Boolean = true

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var provider: WalletProvider? = null
  private var wallet: MoneroWallet? = null
  private var syncJob: Job? = null
  private val nodeFlow = MutableStateFlow(loadNode())

  private fun walletFile(): File = File(androidAppContext.filesDir, "xipchat_wallet/wallet.wallet")
  private fun nodeFile(): File = File(androidAppContext.filesDir, "xipchat_wallet/node.txt")

  private fun loadNode(): String = try {
    nodeFile().takeIf { it.exists() }?.readText()?.trim()?.ifEmpty { null }
  } catch (e: Exception) { null } ?: "https://node.sethforprivacy.com:443"

  actual fun node(): String = nodeFlow.value

  actual fun setNode(url: String) {
    nodeFlow.value = url.trim()
    scope.launch {
      try {
        nodeFile().parentFile?.mkdirs()
        nodeFile().writeText(url.trim())
      } catch (e: Exception) { }
    }
  }

  private fun nodeClient(): MoneroNodeClient {
    // Xipchat: Tor by default — node traffic via Orbot SOCKS5.
    // If the user set a .onion node this is required; for clearnet
    // nodes it keeps the phone IP from the node operator.
    val torClient = OkHttpClient.Builder()
      .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", 9050)))
      .build()
    return MoneroNodeClient.create(
      MoneroNetwork.Mainnet,
      nodeFlow.map { listOf(RemoteNode(it, MoneroNetwork.Mainnet)) },
      FirstRule,
      torClient
    )
  }

  private suspend fun ensureProvider(): WalletProvider {
    provider?.let { return it }
    val p = SandboxedWalletService.connect(androidAppContext)
    provider = p
    return p
  }

  private fun startSync(w: MoneroWallet) {
    syncJob?.cancel()
    syncJob = scope.launch {
      while (isActive) {
        try {
          w.awaitRefresh()
          w.save()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          // node unreachable etc; retry after delay
        }
        delay(30_000)
      }
    }
  }

  actual suspend fun exists(): Boolean = walletFile().exists()

  actual suspend fun create(): String {
    // Generate the spend key on-device so we can show the seed for
    // backup; SDK 1.0.0 has no spend-key export from an existing
    // wallet. randomSecretKey() returns a properly reduced scalar —
    // raw random bytes are not a valid Monero spend key.
    val key = randomSecretKey()
    val words = String(MoneroMnemonic.generateMnemonic(key.bytes).words)
    try {
      val p = ensureProvider()
      val w = p.restoreWallet(
        MoneroNetwork.Mainnet,
        FileWalletDataStore(walletFile()),
        nodeClient(),
        key,
        RestorePoint.creationTime(Instant.now())
      )
      wallet = w
      w.save()
      startSync(w)
      return words
    } catch (e: Exception) {
      walletFile().delete()
      throw e
    }
  }

  actual suspend fun restore(words: String, restoreHeight: Long) {
    val p = ensureProvider()
    val entropy = MoneroMnemonic.recoverEntropy(words.trim())
      ?: throw IllegalArgumentException("Invalid seed words")
    val w = entropy.use {
      p.restoreWallet(
        MoneroNetwork.Mainnet,
        FileWalletDataStore(walletFile()),
        nodeClient(),
        SecretKey(it.entropy),
        RestorePoint.blockHeight(restoreHeight.toInt())
      )
    }
    wallet = w
    w.save()
    startSync(w)
  }

  actual suspend fun open() {
    if (wallet != null) return
    val p = ensureProvider()
    val w = p.openWallet(MoneroNetwork.Mainnet, FileWalletDataStore(walletFile()), nodeClient())
    wallet = w
    startSync(w)
  }

  actual suspend fun info(): XipWalletInfo? {
    val w = wallet ?: return null
    val ledger = w.ledger().first()
    val balance = ledger.getBalance()
    return XipWalletInfo(
      address = w.publicAddress.address,
      totalPico = balance.totalAmount.atomicUnits,
      unlockedPico = balance.unlockedAmountAt(ledger.checkedAt).atomicUnits,
      syncedHeight = ledger.checkedAt.height.toLong()
    )
  }

  actual suspend fun receiveAddress(): String {
    val w = wallet ?: throw IllegalStateException("Wallet not open")
    val unused = w.findUnusedSubAddress(0)
    val addr = unused ?: w.createSubAddressForAccount(0)
    w.save()
    return addr.publicAddress.address
  }

  actual suspend fun send(address: String, pico: Long): Long {
    val w = wallet ?: throw IllegalStateException("Wallet not open")
    val request = PaymentRequest(
      paymentDetails = listOf(PaymentDetail(MoneroAmount(pico), PublicAddress.parse(address.trim()))),
      spendingAccountIndex = 0
    )
    val pending = w.createTransfer(request)
    val ok = pending.commit()
    if (!ok) throw IllegalStateException("Transaction broadcast failed")
    w.save()
    return pending.fee.atomicUnits
  }
}
