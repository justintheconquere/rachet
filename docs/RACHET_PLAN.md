# Xipchat plan — SimpleX fork (`justintheconquere/rachet`)

Status: Phase 1 built on mothership 2026-12-26 (APK delivered, not device-tested). Name decided 2026-12-26: **Xipchat**. Electric purple theme. Phase 2 wallet+zaps building 2026-12-26 with no-txid zap design (below).

## Product in one line

A SimpleX-compatible messenger that adds: a Monero wallet with in-chat
zaps, per-profile broadcast announcements with a contacts-only feed,
SMS invites, and an offline Bluetooth mesh transport. Stock SimpleX
relays (SMP/XFTP) and stock SimpleX users keep working throughout.
Full SMS/RCS dropped 2026-12-25 (Justin's call: ship SMS invite instead).

## Ground rules (compatibility)

1. **No relay/protocol changes.** SMP/XFTP servers untouched; the fork
   talks to existing SimpleX relays, including Justin's own.
2. **No Haskell core changes if avoidable.** Features live in the
   multiplatform (Kotlin/Compose) client as separate modules, so upstream
   merges stay cheap. Track upstream `stable`, not `master` (master DB
   migrations can change pre-release).
3. **Graceful degradation with stock SimpleX.** New message types use a
   custom namespace in the SimpleX chat protocol (it is explicitly
   extensible; chat types live in `x.*`). A zap to a stock user arrives
   as a readable text note with amount only — **never a txid** (see Phase 2).
4. **AGPL-3.0.** Fork stays open source; SimpleX name/branding removed.
5. **Non-custodial money.** Seed generated and stored on-device only,
   never on mothership, never in chat. Same rule as the gate bots.

## Phase 0 — Fork hygiene

- Rebase fork onto upstream `stable`; set upstream remote + sync cadence.
- Rebrand: app name, icon, package ID (new package = installs alongside
  stock SimpleX, separate data — important for testing).
- CI: signed Android APK build (mothership is the Android build host).
- Compat test matrix: fork↔stock DM, group, channel, file, call.

## Phase 1 — Broadcast announcements + contacts feed + SMS invite

SimpleX already has "customer broadcasts" — announce to all connected
contacts, arriving as a normal DM from that profile — but only via CLI /
chat console. Channels (one-to-many via chat relays) also exist upstream.

Announce (sending):
- Build the missing mobile UI: per-profile "Announce" composer, contact
  count preview, select-all / exclude list, send progress.
- Each profile broadcasts only to its own contacts, from that profile.
- Announcements carry a custom message type (`x.announce`, text fallback
  for stock SimpleX) so receivers can tell a broadcast from a DM.
- Anti-spam posture: own contacts only, no discovery, rate-limit UI.

Feed (receiving) — Justin's ask 2026-12-25: one global feed of
broadcasts, but only from your contacts, not everyone on the app.
- A Feed tab aggregating `x.announce` posts from all contacts across
  all your profiles, chronological. No public feed, no discovery, no
  relay-wide anything — if they're not your contact, they can't reach
  your feed. That keeps spam structurally impossible.
- Each post shows sender + which of your profiles received it (profile
  chip); filter by profile or contact; mute a contact's announcements
  without blocking their DMs.
- Reply/react jumps into the existing DM thread with that contact.
  Once Phase 2 lands, zap a post straight from the feed — Nostr-style
  feed + zaps, but contacts-only and identifier-free.
- Media rides XFTP like normal attachments. Offline delivery is just
  SMP queueing, same as DMs. Own sent announcements appear in feed too.
- Caveats: stock SimpleX users' broadcasts arrive as plain DMs (no
  `x.announce` type), so they won't appear in the feed — acceptable,
  and an upgrade incentive. Cross-profile aggregation means one screen
  shows all your identities' contacts; profile chips + optional
  per-profile feed lock keep that deliberate, not accidental.
- Later: optionally fold in subscribed channel posts, clearly badged.

SMS invite (Justin's call 2026-12-25: ship this instead of full SMS):
- "Invite via text" opens the phone's own SMS app prefilled with a
  one-time contact link (Android `sms:` intent / iOS message composer).
  User picks the person and hits send themselves — no SMS permission,
  no default-handler takeover, works on iOS too.
- One-time, expiring links only: the text is plaintext and the carrier
  sees it, so a forwarded/leaked link must die after first use and
  never become a permanent address. Generic invite text, no profile
  details beyond what Justin chooses to include.
- Same link via share sheet / QR for non-SMS channels.

Effort: small-medium. Announce UI over an existing core command, feed
is a local query over stored announcements, invite is an intent.

## Phase 2 — Monero wallet + zaps (Android first)

Wallet:
- Embed Monero `wallet2` on-device (Cake Wallet model), remote node for
  chain data. Candidate: Molly's `monero-wallet-sdk` — Kotlin, embeds
  wallet2 in a sandboxed Android service, ~6.5 MB AAR, GPL-3.0
  (combinable with AGPL-3.0). Spike it before committing; fallback is
  `monero_c` bindings like Cake uses.
- One wallet, one Monero account per chat profile (isolation between
  profiles without multiple seeds). Seed backup flow + separate
  PIN/biometric gate for spending.
- Node choice: user's own node (mothership monerod), public nodes, Tor
  routing option so the node doesn't learn the phone's IP.

Zaps (Nostr-style, Monero-settled):
- Each contact gets a fresh subaddress from your profile account,
  exchanged inside the E2E chat; rotate per contact to avoid linkage.
- Zap = on-chain XMR payment + an in-chat zap message (custom type
  `x.zap`, text fallback for stock users) carrying amount and optional
  note. **No txid, tx key, or payment proof in the card, ever** —
  amended 2026-12-26 (NKIP-0002 design): a txid in the message ties
  chat identity to a specific on-chain tx for anyone who sees it.
- Amount is dusted with 1–999,999 random piconero (≤0.000001 XMR) so
  the recipient's wallet can match the incoming payment unambiguously.
  Payment proof, if sent at all, goes only inside the 1:1 E2E message
  to that contact — never in a group/feed card.
- Recipient wallet verifies the incoming payment itself; card shows
  pending until matched, confirmed as it locks (~10 conf / ~20 min to
  be spendable). Feed/group zaps get a txid-free confirmation.
- Honest limits vs Lightning zaps: fees and lock time make sub-cent
  zaps pointless; design presets around that (e.g. 0.001 / 0.01 XMR).

iOS wallet is a separate, later decision (Swift app, different bindings).

Directories (Justin's call 2026-12-26):
- Initial download preloads the **SimpleX directory** so new users can
  discover groups/contacts immediately.
- A **Xipchat directory** ships alongside it at launch (own listing,
  own rules); both listed, user picks.

## Phase 3 — Mini apps (Telegram-style, SimpleX-native)

Telegram mini apps are just web pages in a WebView, attached to a bot,
with a JS bridge and signed launch data identifying the user
(`initData`, HMAC-validated server-side against the bot token).
SimpleX bots already exist (bot profiles, command menus, business
addresses, CLI WebSocket API) — so a mini app here is: **bot + web UI**.

How ours differs from Telegram's:
- **No global user ID.** Telegram hands the app your real account ID.
  Here identity is the per-contact pseudonym the bot already knows:
  the bot issues a one-time launch code inside the E2E chat, the
  WebView presents it to the app backend, backend ties the session to
  that contact and nothing else. Different profile = different person
  to the app, by design.
- **Payments are XMR, non-custodial.** No Stars, no platform cut:
  bridge `requestPayment(invoice)` opens the native wallet confirm
  sheet; the mini app never sees keys, seed, or balance.
- **Distribution without a store.** Bot profile declares its mini-app
  URL (custom profile preference); discovery via directory listings,
  QR, and contact links. Stock SimpleX users still talk to the bot
  with text commands — the mini app is an enhanced UI, not a gate.
- **Tor services are a hard requirement** (Justin, 2026-12-25): mini
  apps must be hostable as Tor onion services, and the client must
  load `.onion` mini apps natively. Design:
  - The WebView routes through the same SOCKS proxy the chat core
    already uses (appPrefs networkUseSocksProxy, default
    localhost:9050 — Orbot on Android, Tor daemon on desktop), via
    AndroidX WebKit ProxyController on Android. One Tor setting
    governs chat and mini apps; no second proxy config.
  - `.onion` mini apps fail closed: if no SOCKS proxy/Tor is
    available, refuse to load with a clear message — never fall back
    to clearnet DNS, which would leak the lookup and fail anyway.
  - Clearnet HTTPS mini apps still work, but the launch sheet warns
    the operator sees the user's IP unless Tor routing is on; a
    per-app "Tor only" toggle forces onion/proxy routing.
  - Bot profile declares its mini-app URL, which may be an onion
    address; directory listings carry onion URLs the same way.
    Justin's gate bots already run behind onion services, so the
    storefront dogfood is onion-first.
  - Subresource discipline: an onion mini app may only load
    subresources from its own onion (CSP), so a page can't phone
    home to clearnet trackers and deanonymize the session.
  - iOS is the constraint: WKWebView proxy support is limited, so
    onion mini apps may be Android/desktop-first there.

Bridge surface (v1, deliberately small): theme, close, `sendData`
(back into the bot chat as a message), `requestPayment`, haptics.
Permission-prompted extras later: camera/QR, location, file pick.
Sandbox: isolated WebView profile per mini app, no shared cookies,
no access to chat DB or wallet internals, CSP, external-link warnings.

First-party mini apps (dogfood + revenue):
- Gate-bot storefront: browse products, pay XMR, receive entitlement —
  the existing sales/directory/XFTP bots with a real UI instead of
  `/buy` commands. This is the subscription gate-bot roadmap, productized.
- Directory browser, relay/XFTP status, booked consultations.
- Later: third-party bot hosting/listing fees (flat, never % of sales,
  consistent with the non-custodial rule).

Risks: remote-code app-store policy (Apple 4.7 / Play), WebView
fingerprinting/tracking by app operators, phishing UIs imitating the
wallet sheet (native sheet must be visually unmistakable), malicious
mini apps — directory curation + hash-pinned manifests as later steps.

## Phase 4 — Bluetooth mesh (Bitchat-style, additive transport)

- BLE mesh module: every phone is central + peripheral, controlled
  flood with TTL (~7 hops), dedupe, fragmentation, store-and-forward
  couriers for out-of-range recipients — the Bitchat recipe.
- Identity binding: mesh key exchanged through the existing SimpleX
  contact/profile, so mesh DMs map to known contacts; no global ID,
  no phone number. Nearby public rooms as a v1 extra.
- Encryption: Noise sessions between known contacts; relays/couriers
  carry opaque ciphertext only.
- Dedupe across transports: same message ID via mesh and via SMP relay
  collapses to one chat item. Relays unchanged — mesh is client-to-client.
- Later option: a mesh node with internet bridges queued messages to
  SMP relays (powerful, but spam/metadata design needed first).
- Text-only v1. Battery/background BLE limits on Android+iOS are the
  main engineering risk.

## Dropped — Full SMS/RCS (decided 2026-12-25, replaced by SMS invite)

- Signal removed SMS in 2023: plaintext confusion, carrier metadata,
  billing surprises. Same traps apply here, plus: Android-only (iOS
  forbids third-party SMS), requires default-SMS-app role, Play Store
  SMS-permission policy (default handler only, declaration + review).
- **RCS is not available to third-party apps at all.** There is no
  public Android RCS API; in the US all major carriers run RCS on
  Google's Jibe backend, usable only by Google Messages (Samsung
  Messages shut down July 2026). Google confirmed Jibe is not part of
  Android's core platform in DMA issue 408010447 (closed May 2025,
  won't fix). E2EE RCS (Universal Profile 3.0 / MLS) shipped May 2026
  between Google Messages and iOS 26.5 — still only their apps.
  Building our own GSMA RCS client + hub gets no interop with the
  carrier/Jibe network, which is the entire point. Revisit only if
  Google ships a public RCS API.
- So the realistic ceiling is SMS/MMS on Android as default handler:
  plaintext, phone-number identity (the opposite of SimpleX's model),
  carrier metadata, possible per-message cost, MMS/group-text mess.
- Decision 2026-12-25: don't build it. SMS invite (Phase 1) covers
  reaching non-users without plaintext conversations or Play policy
  risk. Revisit only if Justin reopens it; if ever built, separate
  labeled inbox, never merged into encrypted threads, sideload flavor.

## Risks

- Fork maintenance: upstream moves fast (channels just landed); every
  core patch is a recurring merge tax. Modules over patches.
- Wallet UX: first sync/restore time, node trust, seed loss = funds loss.
- App-store policy: crypto wallet + SMS + mesh background BLE each draw
  review scrutiny; combined, more.
- Broadcast/zap spam abuse if discovery is ever added — don't add it.
- Name/trademark: "Ratchet" and "Pawl" and "Ghostwire" and "Umbra"
  already exist as messengers; avoid.

## Open decisions for Justin

1. Name (below).
2. Android-first with iOS later, or both from the start?
3. ~~SMS~~ — decided 2026-12-25: SMS invite ships, full SMS/RCS dropped.
4. Wallet: one wallet with per-profile accounts (recommended) vs
   separate wallet per profile?
5. Mesh v1 scope: known-contact DMs only, or nearby public rooms too?
6. Feed: contacts only (decided) — fold in subscribed channels later?

## Name candidates (checked 2026-12-25, no messenger found)

- **Ringrelay** — Monero ring signatures + SimpleX relays + mesh relaying.
  Says exactly what it is; unique in search.
- **Switchback** — messages hopping relay-to-relay, phone-to-phone;
  reroutes when a path dies. Clean, no messenger using it.
- **Zapmesh** — zaps + mesh, fun and short; undersells wallet/chat.
- **Ratchat** — ratchet + chat; closest to current repo name, but
  easily confused with the existing RChat messenger.
- Runners-up: Clickpawl, Cogwire, Torque, Tinstring.

Taken, avoid: Ratchet (Play Store mesh messenger), Pawl (pawl.live
messenger), Ghostwire, Umbra/Umbera, Chatix (Justin's suggestion
2026-12-25 — already a Play Store messenger, a Chatix AI app, an
18+ stranger-chat site at chatix.chat, and a Shopify WhatsApp tool
at chatix.app; also reads generic/AI-chatbot).
