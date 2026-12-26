package chat.simplex.common.views.rachet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import chat.simplex.common.model.*
import chat.simplex.common.platform.*
import chat.simplex.common.views.helpers.withBGApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import kotlin.random.Random

/**
 * Xipchat Phase 2: Monero wallet + zaps.
 *
 * Zap design (amended 2026-12-26, NKIP-0002 style): the zap message
 * carries amount + note only — never a txid, tx key, or proof. The
 * on-chain amount is dusted with random piconero so the recipient's
 * wallet can match the incoming payment unambiguously. Zap addresses
 * are per-contact subaddresses exchanged inside the E2E chat
 * ([ZAP_ADDR_TYPE]).
 */
const val ZAP_TYPE = "x.zap"
const val ZAP_ADDR_TYPE = "x.zapaddr"

// Official SimpleX directory bot (docs/DIRECTORY.md), preloaded so new
// users can discover groups immediately. Xipchat directory joins it
// at ship time.
const val SIMPLEX_DIRECTORY_LINK = "https://smp4.simplex.im/a#lXUjJW5vHYQzoLYgmi8GbxkGP41_kjefFvBrdwg-0Ok"

fun zapContent(pico: Long, note: String): MsgContent.MCUnknown {
  val text = "⚡ Zapped ${picoToXmr(pico)} XMR" + if (note.isNotBlank()) " — $note" else ""
  return MsgContent.MCUnknown(
    type = ZAP_TYPE,
    text = text,
    json = buildJsonObject {
      put("type", ZAP_TYPE)
      put("pico", pico)
      put("note", note)
    }
  )
}

fun zapAddrContent(address: String): MsgContent.MCUnknown =
  MsgContent.MCUnknown(
    type = ZAP_ADDR_TYPE,
    text = "My Xipchat zap address: $address",
    json = buildJsonObject {
      put("type", ZAP_ADDR_TYPE)
      put("address", address)
    }
  )

private suspend fun sendDirect(chat: Chat, content: MsgContent): Boolean {
  val contact = (chat.chatInfo as ChatInfo.Direct).contact
  val items = ChatModel.controller.apiSendMessages(
    rh = chat.remoteHostId,
    type = ChatType.Direct,
    id = contact.contactId,
    scope = null,
    composedMessages = listOf(ComposedMessage(null, null, content, emptyMap()))
  )
  return items != null
}

/** Latest zap address each contact has shared with us, by contactId. */
suspend fun loadZapAddresses(): Map<Long, String> {
  val result = mutableMapOf<Long, String>()
  for (chat in ChatModel.chats.value) {
    val info = chat.chatInfo
    if (info !is ChatInfo.Direct) continue
    val loaded = ChatModel.controller.apiGetChat(
      rh = chat.remoteHostId,
      type = ChatType.Direct,
      id = info.contact.contactId,
      scope = null,
      contentTag = MsgContentTag.Unknown(ZAP_ADDR_TYPE),
      pagination = ChatPagination.Last(20)
    ) ?: continue
    val latest = loaded.first.chatItems
      .filter { !it.chatDir.sent }
      .mapNotNull { item ->
        val mc = item.content.msgContent
        if (mc is MsgContent.MCUnknown && mc.type == ZAP_ADDR_TYPE) {
          mc.json?.jsonObject?.get("address")?.jsonPrimitive?.contentOrNull
        } else null
      }
      .lastOrNull()
    if (latest != null) result[info.contact.contactId] = latest
  }
  return result
}

/**
 * Zaps [chat]'s contact: dusted on-chain payment to their zap address,
 * then an E2E zap message with amount + note only. Returns fee pico.
 */
suspend fun zapContact(chat: Chat, address: String, pico: Long, note: String): Long {
  val dust = Random.nextLong(1, 1_000_000) // 1..999,999 piconero
  val total = pico + dust
  val fee = XipWallet.send(address, total)
  sendDirect(chat, zapContent(total, note))
  return fee
}

fun connectSimplexDirectory() {
  withBGApi {
    ChatModel.controller.apiConnect(
      rh = null,
      incognito = true,
      connLink = CreatedConnLink(SIMPLEX_DIRECTORY_LINK, null)
    )
  }
}

@Composable
fun WalletView(close: () -> Unit) {
  var status by remember { mutableStateOf<String?>(null) }
  var info by remember { mutableStateOf<XipWalletInfo?>(null) }
  var seed by remember { mutableStateOf<String?>(null) }
  var exists by remember { mutableStateOf<Boolean?>(null) }
  var restoreWords by remember { mutableStateOf("") }
  var restoreHeight by remember { mutableStateOf("") }
  var sendAddress by remember { mutableStateOf("") }
  var sendAmount by remember { mutableStateOf("") }
  var node by remember { mutableStateOf(XipWallet.node()) }
  var busy by remember { mutableStateOf(false) }
  var zapAddresses by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
  var zapAmount by remember { mutableStateOf("0.01") }
  val contacts = remember { announceRecipients() }

  fun refresh() {
    withBGApi {
      val ex = XipWallet.exists()
      if (ex) {
        try { XipWallet.open() } catch (e: Exception) {
          withContext(Dispatchers.Main) { status = "Open failed: ${e.message}" }
        }
      }
      val inf = try { XipWallet.info() } catch (e: Exception) { null }
      val addrs = try { loadZapAddresses() } catch (e: Exception) { emptyMap() }
      withContext(Dispatchers.Main) {
        exists = ex
        info = inf
        zapAddresses = addrs
      }
    }
  }

  LaunchedEffect(Unit) {
    refresh()
    while (true) {
      delay(15_000)
      val inf = try { XipWallet.info() } catch (e: Exception) { null }
      if (inf != null) info = inf
    }
  }

  LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    item {
      Text("Wallet", style = MaterialTheme.typography.h2)
      Text("Non-custodial Monero wallet. Seed lives on this device only — back it up, it is not in your SimpleX database export.")
    }
    if (!XipWallet.available) {
      item { Text("Wallet is Android-only for now.") }
    } else if (exists == null) {
      item { Text("Loading...") }
    } else if (exists == false) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(enabled = !busy, onClick = {
            busy = true
            withBGApi {
              try {
                val words = XipWallet.create()
                withContext(Dispatchers.Main) { seed = words; status = "Wallet created. Write down your seed now." }
                refresh()
              } catch (e: Exception) {
                withContext(Dispatchers.Main) { status = "Create failed: ${e.message}" }
              }
              withContext(Dispatchers.Main) { busy = false }
            }
          }) { Text("Create new wallet") }
          OutlinedTextField(restoreWords, { restoreWords = it }, label = { Text("Restore: 25 seed words") }, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(restoreHeight, { restoreHeight = it }, label = { Text("Restore height (block)") }, modifier = Modifier.fillMaxWidth())
          OutlinedButton(enabled = !busy && restoreWords.isNotBlank(), onClick = {
            busy = true
            withBGApi {
              try {
                XipWallet.restore(restoreWords, restoreHeight.toLongOrNull() ?: 0)
                withContext(Dispatchers.Main) { status = "Wallet restored, syncing." }
                refresh()
              } catch (e: Exception) {
                withContext(Dispatchers.Main) { status = "Restore failed: ${e.message}" }
              }
              withContext(Dispatchers.Main) { busy = false }
            }
          }) { Text("Restore wallet") }
        }
      }
    } else {
      item {
        val inf = info
        if (inf == null) Text("Opening wallet...")
        else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Balance: ${picoToXmr(inf.totalPico)} XMR", style = MaterialTheme.typography.h3)
          Text("Unlocked: ${picoToXmr(inf.unlockedPico)} XMR · synced to block ${inf.syncedHeight}")
          Text("Address: ${inf.address}", style = MaterialTheme.typography.caption)
        }
      }
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Send XMR", style = MaterialTheme.typography.h3)
          OutlinedTextField(sendAddress, { sendAddress = it }, label = { Text("Recipient address") }, modifier = Modifier.fillMaxWidth())
          OutlinedTextField(sendAmount, { sendAmount = it }, label = { Text("Amount (XMR)") }, modifier = Modifier.fillMaxWidth())
          Button(enabled = !busy && sendAddress.isNotBlank() && sendAmount.isNotBlank(), onClick = {
            val pico = xmrToPico(sendAmount)
            if (pico == null || pico <= 0) { status = "Invalid amount"; return@Button }
            busy = true
            withBGApi {
              try {
                val fee = XipWallet.send(sendAddress, pico)
                withContext(Dispatchers.Main) { status = "Sent ${picoToXmr(pico)} XMR (fee ${picoToXmr(fee)} XMR)." }
                refresh()
              } catch (e: Exception) {
                withContext(Dispatchers.Main) { status = "Send failed: ${e.message}" }
              }
              withContext(Dispatchers.Main) { busy = false }
            }
          }) { Text("Send") }
        }
      }
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Zaps", style = MaterialTheme.typography.h3)
          Text("Share your zap address with a contact, zap contacts who shared theirs. Zap messages carry amount only — never a txid.")
          OutlinedTextField(zapAmount, { zapAmount = it }, label = { Text("Zap amount (XMR)") }, modifier = Modifier.fillMaxWidth())
        }
      }
      items(contacts) { chat ->
        val contact = (chat.chatInfo as ChatInfo.Direct).contact
        val theirAddr = zapAddresses[contact.contactId]
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(contact.localDisplayName, Modifier.weight(1f))
          OutlinedButton(enabled = !busy, onClick = {
            busy = true
            withBGApi {
              try {
                val addr = XipWallet.receiveAddress()
                val ok = sendDirect(chat, zapAddrContent(addr))
                withContext(Dispatchers.Main) {
                  status = if (ok) "Zap address shared with ${contact.localDisplayName}." else "Could not send zap address."
                }
              } catch (e: Exception) {
                withContext(Dispatchers.Main) { status = "Failed: ${e.message}" }
              }
              withContext(Dispatchers.Main) { busy = false }
            }
          }) { Text("Share addr") }
          Button(enabled = !busy && theirAddr != null, onClick = {
            val pico = xmrToPico(zapAmount)
            if (pico == null || pico <= 0 || theirAddr == null) { status = "Invalid zap amount"; return@Button }
            busy = true
            withBGApi {
              try {
                val fee = zapContact(chat, theirAddr, pico, "")
                withContext(Dispatchers.Main) {
                  status = "Zapped ${contact.localDisplayName} ${picoToXmr(pico)} XMR (fee ${picoToXmr(fee)} XMR)."
                }
                refresh()
              } catch (e: Exception) {
                withContext(Dispatchers.Main) { status = "Zap failed: ${e.message}" }
              }
              withContext(Dispatchers.Main) { busy = false }
            }
          }) { Text("⚡ Zap") }
        }
      }
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Node", style = MaterialTheme.typography.h3)
          OutlinedTextField(node, { node = it }, label = { Text("Monero node URL") }, modifier = Modifier.fillMaxWidth())
          OutlinedButton(onClick = {
            XipWallet.setNode(node)
            status = "Node saved: $node"
          }) { Text("Save node") }
        }
      }
    }
    seed?.let { words ->
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Your seed — write it down offline now. Anyone with these words owns the wallet.", color = MaterialTheme.colors.error)
          Text(words)
          OutlinedButton(onClick = { seed = null }) { Text("I wrote it down") }
        }
      }
    }
    status?.let { item { Text(it) } }
    item { OutlinedButton(onClick = close) { Text("Close") } }
  }
}
