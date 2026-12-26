package chat.simplex.common.views.rachet

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import chat.simplex.common.model.*
import chat.simplex.common.platform.sendSmsInvite
import chat.simplex.common.views.helpers.withBGApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/**
 * Xipchat Phase 1: per-profile broadcast announcements, a contacts-only
 * feed, and SMS invites. See docs/RACHET_PLAN.md.
 *
 * Announcements are ordinary direct messages carrying the custom
 * message type [ANNOUNCE_TYPE]. Stock SimpleX clients render the
 * plain-text fallback; Xipchat clients collect them into the feed.
 * No relay, protocol, or Haskell core changes are involved.
 */
const val ANNOUNCE_TYPE = "x.announce"

fun announceContent(text: String): MsgContent.MCUnknown =
  MsgContent.MCUnknown(
    type = ANNOUNCE_TYPE,
    text = text,
    json = buildJsonObject {
      put("type", ANNOUNCE_TYPE)
      put("text", text)
    }
  )

fun ChatItem.isAnnouncement(): Boolean {
  val mc = content.msgContent
  return mc is MsgContent.MCUnknown && mc.type == ANNOUNCE_TYPE
}

/** Direct chats of the active profile that can receive an announcement. */
fun announceRecipients(excludedContactIds: Set<Long> = emptySet()): List<Chat> =
  ChatModel.chats.value.filter { chat ->
    val info = chat.chatInfo
    info is ChatInfo.Direct && info.ready && !info.contact.chatDeleted &&
      info.contact.contactId !in excludedContactIds
  }

/**
 * Sends [text] as an announcement to every ready direct contact of the
 * active profile, minus [excludedContactIds]. Returns how many sends
 * the core accepted. Client-side loop over the existing per-contact
 * send API, mirroring what the CLI broadcast command does with plain
 * text, but tagged so receivers can file it in the feed.
 */
suspend fun sendAnnouncement(text: String, excludedContactIds: Set<Long> = emptySet()): Int {
  var sent = 0
  for (chat in announceRecipients(excludedContactIds)) {
    val contact = (chat.chatInfo as ChatInfo.Direct).contact
    val items = ChatModel.controller.apiSendMessages(
      rh = chat.remoteHostId,
      type = ChatType.Direct,
      id = contact.contactId,
      scope = null,
      composedMessages = listOf(ComposedMessage(null, null, announceContent(text), emptyMap()))
    )
    if (items != null) sent++
  }
  return sent
}

data class FeedPost(val chat: Chat, val item: ChatItem) {
  val senderName: String get() = chat.chatInfo.displayName
  val text: String get() = item.text
}

/**
 * Contacts-only feed: announcements from direct contacts of the active
 * profile, newest first. Reads each direct chat filtered to the
 * announcement content type; nothing public is ever fetched.
 */
suspend fun loadFeed(perChatLimit: Int = 50): List<FeedPost> {
  val posts = mutableListOf<FeedPost>()
  for (chat in ChatModel.chats.value) {
    val info = chat.chatInfo
    if (info !is ChatInfo.Direct) continue
    val loaded = ChatModel.controller.apiGetChat(
      rh = chat.remoteHostId,
      type = ChatType.Direct,
      id = info.contact.contactId,
      scope = null,
      contentTag = MsgContentTag.Unknown(ANNOUNCE_TYPE),
      pagination = ChatPagination.Last(perChatLimit)
    ) ?: continue
    loaded.first.chatItems
      .filter { it.isAnnouncement() }
      .forEach { posts.add(FeedPost(chat, it)) }
  }
  return posts.sortedByDescending { it.item.meta.itemTs }
}

/**
 * Creates a one-time invitation link and opens the phone's SMS app
 * prefilled with it. The user picks the recipient and sends it
 * themselves: no SMS permission, no default-handler takeover.
 * One-time only, because the text is plaintext to the carrier.
 */
fun smsInvite() {
  withBGApi {
    val (r, alert) = ChatModel.controller.apiAddContact(
      rh = null,
      incognito = ChatController.appPrefs.incognito.get()
    )
    if (r != null) {
      val link = r.first.simplexChatUri(short = true)
      withContext(Dispatchers.Main) {
        sendSmsInvite("Message me privately on Xipchat (SimpleX-compatible): $link")
      }
    } else {
      alert?.invoke()
    }
  }
}

@Composable
fun AnnounceView(close: () -> Unit) {
  var text by remember { mutableStateOf("") }
  var sending by remember { mutableStateOf(false) }
  var result by remember { mutableStateOf<String?>(null) }
  val recipients = remember { announceRecipients() }
  val excluded = remember { mutableStateListOf<Long>() }

  Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("Announce to your contacts", style = MaterialTheme.typography.h2)
    Text(
      "Sent as a direct message from this profile to " +
        "${recipients.size - excluded.size} of ${recipients.size} contacts. " +
        "Xipchat users see it in their feed; stock SimpleX users see a normal message."
    )
    OutlinedTextField(
      value = text,
      onValueChange = { text = it },
      label = { Text("Announcement") },
      modifier = Modifier.fillMaxWidth()
    )
    LazyColumn(Modifier.weight(1f)) {
      items(recipients) { chat ->
        val contact = (chat.chatInfo as ChatInfo.Direct).contact
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(contact.localDisplayName)
          Checkbox(
            checked = contact.contactId !in excluded,
            onCheckedChange = { include ->
              if (include) excluded.remove(contact.contactId) else excluded.add(contact.contactId)
            }
          )
        }
      }
    }
    result?.let { Text(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(
        enabled = text.isNotBlank() && !sending,
        onClick = {
          sending = true
          withBGApi {
            val sent = sendAnnouncement(text.trim(), excluded.toSet())
            withContext(Dispatchers.Main) {
              sending = false
              result = "Announcement sent to $sent contacts."
              if (sent > 0) text = ""
            }
          }
        }
      ) { Text(if (sending) "Sending..." else "Send announcement") }
      OutlinedButton(onClick = close) { Text("Close") }
    }
  }
}

@Composable
fun FeedView(close: () -> Unit) {
  var posts by remember { mutableStateOf<List<FeedPost>?>(null) }
  LaunchedEffect(Unit) {
    withBGApi {
      val loaded = loadFeed()
      withContext(Dispatchers.Main) { posts = loaded }
    }
  }
  Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("Feed", style = MaterialTheme.typography.h2)
    Text("Announcements from your contacts only. Nobody else can reach this feed.")
    val current = posts
    when {
      current == null -> Text("Loading...")
      current.isEmpty() -> Text("No announcements yet. When a contact announces, it lands here.")
      else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(current) { post ->
          Column {
            Text(post.senderName, style = MaterialTheme.typography.subtitle1)
            Text(post.text)
            Text(post.item.timestampText, style = MaterialTheme.typography.caption)
          }
          Divider()
        }
      }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedButton(onClick = { smsInvite() }) { Text("Invite via text") }
      OutlinedButton(onClick = { connectSimplexDirectory() }) { Text("SimpleX Directory") }
      OutlinedButton(onClick = close) { Text("Close") }
    }
  }
}
