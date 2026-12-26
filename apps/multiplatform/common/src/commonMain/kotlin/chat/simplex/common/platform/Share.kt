package chat.simplex.common.platform

import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.UriHandler
import chat.simplex.common.model.CryptoFile

expect fun UriHandler.sendEmail(subject: String, body: CharSequence)

expect fun ClipboardManager.shareText(text: String)
expect fun copyToPrimarySelection(text: String)
expect fun shareFile(text: String, fileSource: CryptoFile)
expect fun openFile(fileSource: CryptoFile)

/** Rachet: open the platform SMS composer prefilled with [text]. No SMS permission is requested. */
expect fun sendSmsInvite(text: String)
