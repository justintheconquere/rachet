# Xipchat

A SimpleX-compatible messenger with a Monero wallet, in-chat zaps,
broadcast announcements with a contacts-only feed, SMS invites,
Telegram-style mini apps, and an offline Bluetooth mesh transport.

Xipchat is a fork of [SimpleX Chat](https://github.com/simplex-chat/simplex-chat)
(AGPL-3.0). It is not affiliated with or endorsed by SimpleX Chat Ltd.
Electric purple theme, Tor by default. Licensed under the GNU Affero
General Public License v3.0 (AGPL-3.0) — same as upstream SimpleX;
the Monero wallet SDK (Molly) is GPL-3.0.

## What this fork adds

Stock SimpleX relays (SMP/XFTP) and stock SimpleX users keep working
throughout: no relay or protocol changes, new message types degrade to
readable text in stock clients, and features live in client modules so
upstream merges stay cheap. The fork tracks upstream `stable`.

| Feature | Status |
|---|---|
| Per-profile broadcast announcements (Announce composer) | Built, device test pending |
| Contacts-only broadcast feed | Built, device test pending |
| SMS invite (one-time contact link via your texting app) | Built, device test pending |
| Monero wallet (on-device, non-custodial) | Built, device test pending |
| Nostr-style zaps, settled in XMR (no txid in messages) | Built, device test pending |
| Tor by default (chat + wallet node via Orbot SOCKS) | Built |
| GIF button in attachment picker | Built |
| SimpleX directory preloaded | Built (Xipchat directory at ship) |
| Telegram-style mini apps (bot + WebView, paid in XMR) | Planned |
| Bluetooth mesh transport (Bitchat-style) | Planned |
| Full SMS/RCS | Dropped — see below |

### Broadcast announcements + contacts feed

SimpleX core already supports customer broadcasts (announce to all
connected contacts of a profile), but only via CLI or the in-app chat
console — there is no composer UI. This fork adds:

- A per-profile **Announce** composer: contact-count preview,
  select/exclude list, send progress. Each profile announces only to
  its own contacts, from that profile.
- Announcements carry a custom `x.announce` message type (plain-text
  fallback for stock SimpleX) so receivers can tell a broadcast from a DM.
- A **Feed** tab aggregating announcements from all your contacts
  across all your profiles, chronological, with profile chips and
  per-profile/per-contact filters. Contacts only — no public feed, no
  discovery, so feed spam is structurally impossible. Replies happen
  in the existing DM thread; posts are zappable once the wallet lands.

### SMS invite

"Invite via text" opens your phone's own SMS app prefilled with a
one-time, expiring contact link. You pick the person and send it
yourself: no SMS permission, no default-handler takeover, works on
iOS. Links are one-time because the text is plaintext and the carrier
sees it — a leaked link dies after first use.

Full SMS/RCS support was considered and dropped: RCS has no
third-party API (US carrier RCS runs on Google's Jibe backend, usable
only by Google Messages), and SMS is plaintext with phone-number
identity — the opposite of this app's model.

### Monero wallet + zaps (planned, Android first)

- Embedded Monero `wallet2` on-device (Cake Wallet model), remote node
  for chain data. Non-custodial: the seed is generated and stored
  on-device only, never on a server.
- One wallet, one Monero account per chat profile, separate
  PIN/biometric gate for spending. Node choice includes your own node
  and Tor routing.
- Zaps: fresh subaddress per contact exchanged inside the E2E chat;
  a zap is an on-chain XMR payment plus an in-chat zap card (amount,
  txid, note, zapped message) that the recipient's wallet verifies
  itself. No public receipt by default.

### Mini apps (planned)

Telegram-style mini apps, SimpleX-native: a bot plus a WebView UI.
No global user ID — identity is the per-contact pseudonym, via a
one-time launch code issued inside the E2E chat. Payments are XMR
through the native wallet confirm sheet; a mini app never sees keys,
seed, or balance, and there is no platform cut. Stock SimpleX users
can still use the same bots with text commands.

Tor onion services are a hard requirement: mini apps can be hosted
as `.onion` services and load natively, routed through the same
SOCKS proxy (Orbot/Tor) the chat core uses. Onion apps fail closed
if Tor is unavailable — never a clearnet fallback — and may only
load subresources from their own onion. Clearnet mini apps warn
that the operator sees your IP unless Tor routing is on.

### Bluetooth mesh (planned)

Bitchat-style BLE mesh as an additive transport: controlled flood
with TTL, dedupe, store-and-forward couriers, Noise sessions between
known contacts (mesh keys exchanged through existing SimpleX
contacts). The same message arriving by mesh and by SMP relay
collapses to one chat item. Text-only v1.

## Compatibility rules

1. No SMP/XFTP relay or protocol changes.
2. No Haskell core changes if avoidable; features are client modules.
3. New message types use a custom namespace with plain-text fallback
   for stock SimpleX clients.
4. AGPL-3.0, same as upstream. SimpleX branding is removed.
5. Non-custodial money only. Seeds never leave the device.

## Building

Upstream build instructions apply (see `apps/multiplatform` and
`apps/ios`); build from the `stable`-based branch, not upstream
`master`, whose database migrations can change before release.

## License

AGPL-3.0, inherited from SimpleX Chat. See [LICENSE](./LICENSE).
